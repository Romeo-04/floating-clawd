// A stand-in for Supabase with made-up people, for trying the Android app without touching a real account.
//   node android/dev/fake-supabase.mjs
//   cd android && ./gradlew installDebug -PsupabaseUrl=http://10.0.2.2:8787 -PsupabaseAnonKey=test
// Sign in as ana@example.com or ben@example.com, password "clawd-test".
// GET /_rows shows what arrived. POST /_laptop {id,...} plays an edit from the laptop. POST /_end ends every session.
import { createServer } from 'node:http';
import { randomUUID } from 'node:crypto';

const port = Number(process.argv[2] ?? 8787);
const day = n => new Date(Date.now() + n * 86400000).toLocaleDateString('en-CA');
const at = m => new Date(Date.now() - m * 60000).toISOString();
const row = (user_id, position, title, more = {}) => ({
  id: randomUUID(), user_id, title, done: false, done_at: null, for_date: day(0), position, created_at: at(600), updated_at: at(600), deleted: false, ...more,
});
const people = { 'ana@example.com': 'ana', 'ben@example.com': 'ben' };
const rows = new Map([
  row('ana', 1, 'Finish thesis chapter 3', { for_date: day(-4) }),
  row('ana', 2, 'Reply to group chat'),
  row('ana', 3, 'Book the dentist and ask about Saturday'),
  row('ana', 4, 'Morning run', { done: true, done_at: at(60) }),
  row('ana', 5, 'Submit lab report', { done: true, done_at: at(120) }),
  row('ben', 1, "Ben's only task"),
].map(r => [r.id, r]));
let access = new Map(), refresh = new Map();

const signIn = user => {
  const a = randomUUID(), r = randomUUID();
  access.set(a, user); refresh.set(r, user);
  const email = Object.keys(people).find(e => people[e] === user);
  return { access_token: a, refresh_token: r, token_type: 'bearer', expires_in: 3600, user: { id: user, email } };
};
// The same rule as the tasks_reject_stale trigger.
const upsert = r => { const old = rows.get(r.id); if (!old || Date.parse(r.updated_at) >= Date.parse(old.updated_at)) rows.set(r.id, { ...old, ...r }); };

createServer((req, res) => {
  let body = '';
  req.on('data', d => { body += d; });
  req.on('end', () => {
    const url = new URL(req.url, 'http://x'), json = body ? JSON.parse(body) : null;
    const send = (status, data) => {
      res.writeHead(status, { 'content-type': 'application/json' }).end(data === undefined ? '' : JSON.stringify(data));
      if (!url.pathname.startsWith('/_')) console.log(new Date().toISOString(), req.method, url.pathname + (url.searchParams.get('grant_type') ?? ''), status);
    };
    if (url.pathname === '/_rows') return send(200, [...rows.values()]);
    if (url.pathname === '/_laptop') { upsert({ ...rows.get(json.id), ...json, updated_at: new Date().toISOString() }); return send(200, rows.get(json.id)); }
    if (url.pathname === '/_end') { access = new Map(); refresh = new Map(); return send(200, {}); }
    if (url.pathname === '/auth/v1/token') {
      if (url.searchParams.get('grant_type') === 'password') {
        const user = json.password === 'clawd-test' && people[json.email];
        return user ? send(200, signIn(user)) : send(400, { code: 400, error_code: 'invalid_credentials', msg: 'Invalid login credentials' });
      }
      const user = refresh.get(json.refresh_token);
      refresh.delete(json.refresh_token);
      return user ? send(200, signIn(user)) : send(400, { code: 400, error_code: 'refresh_token_not_found', msg: 'Invalid Refresh Token' });
    }
    const token = (req.headers.authorization ?? '').replace('Bearer ', ''), user = access.get(token);
    if (!user) return send(401, { code: 'PGRST301', message: 'JWT expired' });
    if (url.pathname === '/auth/v1/logout') { access.delete(token); return send(204); }
    if (url.pathname === '/rest/v1/tasks' && req.method === 'GET') return send(200, [...rows.values()].filter(r => r.user_id === user));
    if (url.pathname === '/rest/v1/tasks' && req.method === 'POST') {
      if (json.some(r => (rows.get(r.id)?.user_id ?? user) !== user)) return send(403, { message: 'new row violates row-level security policy' });
      json.forEach(r => upsert({ ...r, user_id: user }));
      return send(201);
    }
    send(404, { message: 'not found' });
  });
}).listen(port, '127.0.0.1', () => console.log(`fake Supabase on http://127.0.0.1:${port}`));
