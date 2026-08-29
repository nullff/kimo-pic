// 图片协同编辑 Redis 持久化与回放功能验证脚本
// 用法: node ws_verify.js [pictureId]
// 流程: 幂等准备环境（团队空间+成员+图片）-> editor 连接并进入编辑 -> 执行 2 个编辑操作
//       -> commonUser（团队空间创建人）后连接 -> 断言收到历史回放与编辑者提示
//       -> editor 退出 -> commonUser 重连验证状态清理
// 说明: 协同编辑会话仅对具备 PICTURE_EDIT 权限的成员开放（viewer 角色会被握手拦截）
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

/**
 * 确保测试账号存在：先尝试登录（成功即已存在），否则管理员创建
 */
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
    // 0. 管理员创建测试账号 editor / viewer（已存在时忽略）
    const admin = await login('kimoju', '12345678');
    console.log(`[准备] 管理员登录成功: ${admin.user.userName}`);
    await ensureTestAccount(admin, 'kimo_editor_20260827', '团队协作者');
    await ensureTestAccount(admin, 'kimo_viewer_20260827', '团队只读者');
    // 1. 创建团队空间（已存在时接口报错，忽略）
    await apiPost('/space/add', { spaceName: 'ws_verify团队空间', spaceLevel: 0, spaceType: 1 }, commonUser.cookie);
    // 2. 查询我的团队空间列表，取第一个
    const mySpaces = await apiPost('/spaceUser/list/my', {}, commonUser.cookie);
    if (mySpaces.code !== 0 || !mySpaces.data?.length) {
        throw new Error(`未找到团队空间: ${JSON.stringify(mySpaces)}`);
    }
    const teamSpaceId = mySpaces.data[0].spaceId;
    console.log(`[准备] 团队空间: ${teamSpaceId}`);
    // 3. 添加 editor 成员（已存在时接口报错，忽略）；commonUser 为创建人自动是 admin 成员
    const editor = await login('kimo_editor_20260827', '12345678');
    await apiPost('/spaceUser/add', { spaceId: teamSpaceId, userId: editor.user.id, spaceRole: 'editor' }, commonUser.cookie);
    // 4. 上传 URL 图片到团队空间（使用库中已验证可用的 COS 图片地址）
    const up = await apiPost('/picture/upload/url', {
        fileUrl: 'https://kimoju-test-1305860849.cos.ap-nanjing.myqcloud.com/public/2086868532612157441/2026-08-19_PN66xAnNvl03Rzho.webp',
        picName: 'ws_verify_team_pic_' + Date.now(),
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

const sleep = (ms) => new Promise(r => setTimeout(r, ms));

(async () => {
    // 0. 幂等准备环境（未传 pictureId 时自动创建团队空间与图片）
    const commonUser = await login('kimo_test_20260811', '12345678');
    console.log(`[0] commonUser 登录成功: ${commonUser.user.userName}`);
    if (!pictureId) {
        pictureId = await prepare(commonUser);
    }
    console.log(`[0] 使用图片: ${pictureId}`);

    // 1. 登录 editor 与 commonUser（创建人，具备编辑权限）
    const editor = await login('kimo_editor_20260827', '12345678');
    console.log(`[1] editor 登录成功: ${editor.user.userName} (id=${editor.user.id})`);
    const viewer = commonUser;
    console.log(`[1] commonUser 登录成功: ${viewer.user.userName} (id=${viewer.user.id})`);

    // 2. editor 先连接，进入编辑并执行操作
    const editorConn = await connectWs(editor.cookie);
    console.log('[2] editor 连接成功');
    await sleep(300);
    editorConn.ws.send(JSON.stringify({ type: 'ENTER_EDIT' }));
    console.log('[2] editor 发送 ENTER_EDIT');
    await sleep(500);
    editorConn.ws.send(JSON.stringify({ type: 'EDIT_ACTION', editAction: 'ZOOM_IN' }));
    await sleep(300);
    editorConn.ws.send(JSON.stringify({ type: 'EDIT_ACTION', editAction: 'ROTATE_RIGHT' }));
    console.log('[2] editor 发送 EDIT_ACTION: ZOOM_IN, ROTATE_RIGHT');
    await sleep(500);

    // 3. viewer 后连接，收集收到的消息
    const viewerConn = await connectWs(viewer.cookie);
    console.log('[3] viewer 连接成功，等待接收消息...');
    await sleep(1500);

    // 4. 断言
    const msgs = viewerConn.messages;
    console.log('\n===== viewer 收到的消息（按序）=====');
    msgs.forEach((m, i) => console.log(`[${i}] type=${m.type} | action=${m.editAction || '-'} | message=${m.message} | user=${m.user?.userName}`));

    const replayActions = msgs.filter(m => m.type === 'EDIT_ACTION');
    const editHint = msgs.filter(m => m.type === 'INFO' && m.message.includes('正在编辑'));
    const enterHints = msgs.filter(m => m.type === 'INFO' && m.message.includes('加入编辑'));

    let pass = true;
    const actions = replayActions.map(m => m.editAction);
    if (actions.join(',') !== 'ZOOM_IN,ROTATE_RIGHT') {
        console.error(`[FAIL] 历史操作回放缺失或不完整，期望 [ZOOM_IN,ROTATE_RIGHT] 实际 [${actions}]`);
        pass = false;
    } else {
        console.log(`[PASS] 历史操作回放完整: ${actions.join(' -> ')}`);
    }
    if (editHint.length === 0) {
        console.error('[FAIL] 未收到"editor正在编辑图片"提示');
        pass = false;
    } else {
        console.log(`[PASS] 编辑者提示: ${editHint[0].message}`);
    }
    if (enterHints.length === 0) {
        console.error('[FAIL] 未收到加入编辑通知');
        pass = false;
    } else {
        console.log(`[PASS] 加入通知: ${enterHints.map(m => m.message).join('; ')}`);
    }

    // 5. editor 退出编辑，viewer 重连验证编辑者状态已清理
    editorConn.ws.send(JSON.stringify({ type: 'EXIT_EDIT' }));
    console.log('\n[5] editor 发送 EXIT_EDIT，viewer 断开重连验证...');
    viewerConn.ws.close();
    await sleep(500);
    const viewerConn2 = await connectWs(viewer.cookie);
    await sleep(1200);
    const msgs2 = viewerConn2.messages;
    console.log('===== viewer 重连后收到的消息（按序）=====');
    msgs2.forEach((m, i) => console.log(`[${i}] type=${m.type} | action=${m.editAction || '-'} | message=${m.message} | user=${m.user?.userName}`));
    const editHint2 = msgs2.filter(m => m.type === 'INFO' && m.message.includes('正在编辑'));
    if (editHint2.length > 0) {
        console.error('[FAIL] 编辑者已退出，但重连后仍收到"正在编辑"提示');
        pass = false;
    } else {
        console.log('[PASS] editor 退出后，viewer 重连不再收到"正在编辑"提示');
    }
    // 重连后仍应回放历史操作（记录保留）
    const replayActions2 = msgs2.filter(m => m.type === 'EDIT_ACTION');
    if (replayActions2.length !== 2) {
        console.error(`[FAIL] 重连后历史操作回放缺失，期望 2 条实际 ${replayActions2.length} 条`);
        pass = false;
    } else {
        console.log('[PASS] 重连后历史操作回放正常（2 条）');
    }

    editorConn.ws.close();
    viewerConn2.ws.close();
    console.log(`\n========== 验证结果: ${pass ? '全部通过 PASS' : '存在失败 FAIL'} ==========`);
    process.exit(pass ? 0 : 1);
})().catch(e => {
    console.error('脚本执行出错:', e.message);
    process.exit(1);
});
