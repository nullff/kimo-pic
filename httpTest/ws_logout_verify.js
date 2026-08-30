// 验证：用户退出登录后，已建立的 WebSocket 协同编辑连接应被服务端主动断开
// 用法: node ws_logout_verify.js [pictureId]
// 场景A: 登录 -> 连接WS -> 调用退出登录接口 -> 断言连接被服务端关闭(code=4001)
// 场景B: 登录 -> 连接WS -> 删除Redis中Sa-Token登录记录(模拟会话失效)
//        -> 发送消息触发登录态校验 -> 断言连接被服务端关闭(code=4001)
const BASE = 'http://localhost:8123/api';
let pictureId = process.argv[2] || '';

async function login(account, password) {
    const res = await fetch(`${BASE}/user/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ userAccount: account, userPassword: password }),
    });
    const body = await res.json();
    if (body.code !== 0) {
        throw new Error(`登录失败 ${account}: ${JSON.stringify(body)}`);
    }
    // 提取 Set-Cookie 中第一个（JSESSIONID 或 satoken）
    const setCookie = res.headers.getSetCookie();
    const cookies = setCookie.map(c => c.split(';')[0]);
    return { user: body.data, cookie: cookies.join('; ') };
}

async function apiPost(path, body, cookie) {
    const res = await fetch(`${BASE}${path}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...(cookie ? { Cookie: cookie } : {}) },
        body: JSON.stringify(body),
    });
    return res.json();
}

async function ensureTestAccount(admin, account, userName) {
    try {
        await login(account, '12345678');
        console.log(`[准备] 测试账号已存在: ${account}`);
        return;
    } catch (e) {
        // 账号不存在，继续创建
    }
    const res = await apiPost('/user/add', { userAccount: account, userName: userName, userRole: 'user' }, admin.cookie);
    if (res.code !== 0) {
        throw new Error(`创建测试账号 ${account} 失败: ${JSON.stringify(res)}`);
    }
    console.log(`[准备] 测试账号创建成功: ${account}`);
}

/**
 * 幂等准备环境：创建测试账号 -> 创建团队空间 -> 添加 editor 成员 -> 上传 URL 图片，返回图片 ID
 */
async function prepare(commonUser) {
    const admin = await login('kimoju', '12345678');
    console.log(`[准备] 管理员登录成功: ${admin.user.userName}`);
    await ensureTestAccount(admin, 'kimo_editor_20260827', '团队协作者');
    await ensureTestAccount(admin, 'kimo_viewer_20260827', '团队只读者');
    // 创建团队空间（已存在时接口报错，忽略）
    await apiPost('/space/add', { spaceName: 'ws_verify团队空间', spaceLevel: 0, spaceType: 1 }, commonUser.cookie);
    // 查询我的团队空间列表，取第一个
    const mySpaces = await apiPost('/spaceUser/list/my', {}, commonUser.cookie);
    if (mySpaces.code !== 0 || !mySpaces.data?.length) {
        throw new Error(`未找到团队空间: ${JSON.stringify(mySpaces)}`);
    }
    const teamSpaceId = mySpaces.data[0].spaceId;
    console.log(`[准备] 团队空间: ${teamSpaceId}`);
    // 添加 editor 成员（已存在时接口报错，忽略）
    const editor = await login('kimo_editor_20260827', '12345678');
    await apiPost('/spaceUser/add', { spaceId: teamSpaceId, userId: editor.user.id, spaceRole: 'editor' }, commonUser.cookie);
    // 上传 URL 图片到团队空间
    const up = await apiPost('/picture/upload/url', {
        fileUrl: 'https://kimoju-test-1305860849.cos.ap-nanjing.myqcloud.com/public/2086868532612157441/2026-08-19_PN66xAnNvl03Rzho.webp',
        picName: 'ws_logout_verify_pic_' + Date.now(),
        spaceId: teamSpaceId,
    }, commonUser.cookie);
    if (up.code !== 0) {
        throw new Error(`上传团队空间图片失败: ${JSON.stringify(up)}`);
    }
    console.log(`[准备] 团队空间图片: ${up.data.id}`);
    return up.data.id;
}

function connectWs(cookie) {
    return new Promise((resolve, reject) => {
        const ws = new WebSocket(`ws://localhost:8123/api/ws/picture/edit?pictureId=${pictureId}`, {
            headers: { Cookie: cookie },
        });
        const messages = [];
        ws.onopen = () => resolve({ ws, messages });
        ws.onerror = (e) => reject(new Error('WebSocket 连接失败: ' + e.message));
        ws.onmessage = (e) => {
            try {
                messages.push(JSON.parse(e.data));
            } catch {
                messages.push({ raw: e.data });
            }
        };
    });
}

/**
 * 等待连接关闭，返回 { code, reason, timedOut }
 */
function waitClose(ws, timeoutMs = 5000) {
    return new Promise((resolve) => {
        const timer = setTimeout(() => resolve({ code: 0, reason: '', timedOut: true }), timeoutMs);
        ws.onclose = (e) => {
            clearTimeout(timer);
            resolve({ code: e.code, reason: e.reason || '', timedOut: false });
        };
    });
}

/**
 * RESP 协议直连 Redis（无需 redis-cli），用于模拟会话失效
 */
const net = require('net');
function createRedisClient() {
    const sock = net.createConnection({ host: '127.0.0.1', port: 6379 });
    let buf = Buffer.alloc(0);
    let queue = [];
    function parse(b) {
        if (b.length < 1) return null;
        const first = b[0];
        const nl = b.indexOf('\r\n');
        if (nl < 0) return null;
        const line = b.subarray(1, nl).toString();
        const rest = b.subarray(nl + 2);
        if (first === 43) return { value: line, rest };
        if (first === 45) return { value: new Error(line), rest };
        if (first === 58) return { value: parseInt(line, 10), rest };
        if (first === 36) {
            const len = parseInt(line, 10);
            if (len === -1) return { value: null, rest };
            if (rest.length < len + 2) return null;
            return { value: rest.subarray(0, len).toString(), rest: rest.subarray(len + 2) };
        }
        if (first === 42) {
            const count = parseInt(line, 10);
            if (count === -1) return { value: null, rest };
            const items = [];
            let cur = rest;
            for (let i = 0; i < count; i++) {
                const r = parse(cur);
                if (!r) return null;
                items.push(r.value);
                cur = r.rest;
            }
            return { value: items, rest: cur };
        }
        return null;
    }
    sock.on('data', (d) => {
        buf = Buffer.concat([buf, d]);
        while (queue.length) {
            const r = parse(buf);
            if (!r) break;
            buf = r.rest;
            queue.shift()(r.value);
        }
    });
    return {
        cmd(...args) {
            return new Promise((resolve) => {
                queue.push(resolve);
                const parts = [`*${args.length}\r\n`];
                for (const a of args) parts.push(`$${Buffer.byteLength(String(a))}\r\n${a}\r\n`);
                sock.write(parts.join(''));
            });
        },
        close: () => sock.end(),
    };
}

const sleep = (ms) => new Promise(r => setTimeout(r, ms));

(async () => {
    let pass = true;

    // 0. 幂等准备环境（未传 pictureId 时自动创建团队空间与图片）
    const commonUser = await login('kimo_test_20260811', '12345678');
    console.log(`[0] commonUser 登录成功: ${commonUser.user.userName} (id=${commonUser.user.id})`);
    if (!pictureId) {
        pictureId = await prepare(commonUser);
    }
    console.log(`[0] 使用图片: ${pictureId}`);

    // ========== 场景A: 退出登录接口应主动断开已建立的连接 ==========
    console.log('\n===== 场景A: 调用退出登录接口 =====');
    const connA = await connectWs(commonUser.cookie);
    console.log('[A] WebSocket 连接成功');
    const closePromiseA = waitClose(connA.ws);
    await sleep(500);
    const logoutRes = await apiPost('/user/logout', {}, commonUser.cookie);
    console.log(`[A] logout 接口返回: code=${logoutRes.code} data=${logoutRes.data}`);
    if (logoutRes.code !== 0) {
        console.error('[A][FAIL] 退出登录接口调用失败');
        pass = false;
    }
    const closeA = await closePromiseA;
    if (closeA.timedOut) {
        console.error('[A][FAIL] 退出登录后连接未被服务端关闭（超时未收到 close）');
        pass = false;
    } else if (closeA.code === 4001) {
        console.log(`[A][PASS] 退出登录后连接被服务端主动关闭: code=${closeA.code} reason=${closeA.reason}`);
    } else {
        console.error(`[A][FAIL] 连接被关闭但关闭码非预期: code=${closeA.code} reason=${closeA.reason}`);
        pass = false;
    }
    connA.ws.close();

    // ========== 场景B: 会话失效后发送消息应触发校验并断开 ==========
    console.log('\n===== 场景B: 删除 Sa-Token 登录记录（模拟会话失效）后发送消息 =====');
    const commonUser2 = await login('kimo_test_20260811', '12345678');
    console.log(`[B] commonUser 重新登录成功 (id=${commonUser2.user.id})`);
    const connB = await connectWs(commonUser2.cookie);
    console.log('[B] WebSocket 连接成功');
    const closePromiseB = waitClose(connB.ws);
    await sleep(500);
    // 删除该用户 Sa-Token 登录记录，模拟会话被外部清除（未走 logout 接口）
    const redis = createRedisClient();
    await new Promise(r => redis.cmd('PING').then(r));
    await redis.cmd('DEL', `satoken:space:login:token:${commonUser2.user.id}`);
    await redis.cmd('DEL', `satoken:space:session:${commonUser2.user.id}`);
    redis.close();
    console.log(`[B] 已删除 userId=${commonUser2.user.id} 的 Sa-Token 登录记录`);
    // 发送消息触发服务端登录态校验
    connB.ws.send(JSON.stringify({ type: 'ENTER_EDIT' }));
    console.log('[B] 已发送 ENTER_EDIT 消息');
    const closeB = await closePromiseB;
    if (closeB.timedOut) {
        console.error('[B][FAIL] 会话失效后发送消息，连接未被服务端关闭（超时未收到 close）');
        pass = false;
    } else if (closeB.code === 4001) {
        console.log(`[B][PASS] 会话失效后发送消息，连接被服务端主动关闭: code=${closeB.code} reason=${closeB.reason}`);
    } else {
        console.error(`[B][FAIL] 连接被关闭但关闭码非预期: code=${closeB.code} reason=${closeB.reason}`);
        pass = false;
    }
    connB.ws.close();

    console.log(`\n========== 验证结果: ${pass ? '全部通过 PASS' : '存在失败 FAIL'} ==========`);
    process.exit(pass ? 0 : 1);
})().catch(e => {
    console.error('脚本执行出错:', e.message);
    process.exit(1);
});
