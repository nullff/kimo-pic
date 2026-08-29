// 检查协同编辑 Redis 持久化数据（RESP 协议直连，无需 redis-cli）
// 用法: node redis_check.js
const net = require('net');

function createClient() {
    const sock = net.createConnection({ host: '127.0.0.1', port: 6379 });
    let buf = Buffer.alloc(0);
    let queue = [];

    // 递归解析 RESP 响应，返回 { value, rest }
    function parse(b) {
        if (b.length < 1) return null;
        const first = b[0];
        const nl = b.indexOf('\r\n');
        if (nl < 0) return null;
        const line = b.subarray(1, nl).toString();
        const rest = b.subarray(nl + 2);
        if (first === 43) return { value: line, rest };            // +simple
        if (first === 45) return { value: new Error(line), rest };  // -error
        if (first === 58) return { value: parseInt(line, 10), rest }; // :integer
        if (first === 36) {                                          // $bulk
            const len = parseInt(line, 10);
            if (len === -1) return { value: null, rest };
            if (rest.length < len + 2) return null;
            return { value: rest.subarray(0, len).toString(), rest: rest.subarray(len + 2) };
        }
        if (first === 42) {                                          // *array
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

(async () => {
    const c = createClient();
    await new Promise(r => c.cmd('PING').then(r));
    const keys = await c.cmd('KEYS', 'kimo:ws:picture:edit:*');
    console.log('匹配的 key:', keys || []);
    for (const key of (keys || [])) {
        const ttl = await c.cmd('TTL', key);
        if (key.includes(':action:')) {
            const len = await c.cmd('LLEN', key);
            const sample = await c.cmd('LINDEX', key, '0');
            console.log(`\n[${key}] type=List LLEN=${len} TTL=${ttl}s`);
            console.log('首条记录:', sample);
        } else {
            const val = await c.cmd('GET', key);
            console.log(`\n[${key}] type=String value=${val} TTL=${ttl}s`);
        }
    }
    c.close();
    process.exit(0);
})().catch(e => { console.error(e); process.exit(1); });
