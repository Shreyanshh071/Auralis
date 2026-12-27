import { DurableObject } from 'cloudflare:workers';
import { googleKeys, verifyToken } from './auth.js';
import { approvalPage, approvalScript } from './tv-pair-page.js';

const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const CODE = /^[A-HJ-NP-Z2-9]{8}$/;
const SECRET = /^[A-Za-z0-9_-]{43}$/;
const LIFETIME_MS = 5 * 60_000;
const CACHE_HEADERS = { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' };
const audience = 'https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit';
const encoder = new TextEncoder();

const b64 = (bytes) => btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
const part = (value) => b64(encoder.encode(JSON.stringify(value)));
const hash = async (value) => b64(new Uint8Array(await crypto.subtle.digest('SHA-256', encoder.encode(value))));
const json = (body, status = 200, headers = {}) => Response.json(body, {
  status, headers: { ...CACHE_HEADERS, ...headers },
});

async function readRequest(request) {
  const reader = request.body?.getReader();
  if (!reader) throw new Error('Missing request body');
  const buffer = new Uint8Array(512);
  let size = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (size + value.length > buffer.length) throw new Error('Request body too large');
      buffer.set(value, size);
      size += value.length;
    }
  } finally {
    await reader.cancel();
  }
  return JSON.parse(new TextDecoder().decode(buffer.subarray(0, size)));
}

function authEmulator(env, url) {
  return env.DEV_AUTH === 'local-tests-only' && ['127.0.0.1', 'localhost'].includes(url.hostname)
    && /^http:\/\/127\.0\.0\.1:\d+$/.test(env.TV_PAIR_AUTH_EMULATOR ?? '') ? env.TV_PAIR_AUTH_EMULATOR : null;
}

async function mintToken(uid, env, emulator) {
  const account = emulator
    ? { client_email: 'tv-pairing@example.test' }
    : JSON.parse(env.TV_PAIR_SIGNER);
  const now = Math.floor(Date.now() / 1000);
  const payload = { iss: account.client_email, sub: account.client_email, aud: audience, uid, iat: now, exp: now + 300 };
  if (emulator) return `${part({ alg: 'none', typ: 'JWT' })}.${part(payload)}.`;
  if (account.project_id !== env.FIREBASE_PROJECT_ID) throw new Error('Wrong TV pairing signer project');
  const pkcs8 = account.private_key.replace(/-----[^-]+-----|\s/g, '');
  const algorithm = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' };
  const key = await crypto.subtle.importKey('pkcs8', Uint8Array.from(atob(pkcs8), (c) => c.charCodeAt(0)),
    algorithm, false, ['sign']);
  const unsigned = `${part({ alg: 'RS256', typ: 'JWT' })}.${part(payload)}`;
  const signature = await crypto.subtle.sign(algorithm, key, encoder.encode(unsigned));
  return `${unsigned}.${b64(new Uint8Array(signature))}`;
}

async function approvingUid(request, env, emulator) {
  const token = /^Bearer (\S{1,8192})$/.exec(request.headers.get('Authorization') ?? '')?.[1];
  if (!token) return null;
  const verified = emulator ? null : await verifyToken(token, env.FIREBASE_PROJECT_ID, await googleKeys());
  if (!emulator && !verified) return null;
  // Confirm that Firebase still accepts the session and that the account has a sign-in provider.
  const origin = emulator ? `${emulator}/identitytoolkit.googleapis.com` : 'https://identitytoolkit.googleapis.com';
  const lookup = await fetch(`${origin}/v1/accounts:lookup?key=${encodeURIComponent(env.TV_PAIR_WEB_API_KEY)}`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ idToken: token }),
  });
  if (!lookup.ok) return null;
  const user = (await lookup.json()).users?.[0];
  return user?.providerUserInfo?.length && !user.disabled && (emulator || user.localId === verified.uid)
    ? user.localId : null;
}

export async function tvPairRoute(request, env, url) {
  const emulator = authEmulator(env, url);
  if (!env.TV_PAIRING || !env.TV_PAIR_WEB_API_KEY || (!env.TV_PAIR_SIGNER && !emulator)) {
    return json({ error: 'unavailable' }, 503);
  }
  if (request.method === 'GET' && url.pathname === '/tv') {
    return new Response(approvalPage, {
      headers: {
        ...CACHE_HEADERS, 'Content-Type': 'text/html; charset=utf-8', 'Referrer-Policy': 'no-referrer',
        'Content-Security-Policy': "default-src 'none'; script-src 'self' https://www.gstatic.com https://apis.google.com; "
          + "style-src 'unsafe-inline'; connect-src 'self' https://*.googleapis.com"
          + (emulator ? ` ${emulator}` : '') + `; frame-src https://${env.FIREBASE_PROJECT_ID}.firebaseapp.com`
          + (emulator ? ` ${emulator}` : '') + "; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
      },
    });
  }
  if (request.method === 'GET' && url.pathname === '/tv/approve.js') {
    return new Response(approvalScript, { headers: { ...CACHE_HEADERS, 'Content-Type': 'text/javascript; charset=utf-8' } });
  }
  if (request.method === 'GET' && url.pathname === '/tv/config') {
    return json({ apiKey: env.TV_PAIR_WEB_API_KEY, projectId: env.FIREBASE_PROJECT_ID, emulator });
  }
  const action = /^\/v1\/tv-pair\/(start|approve|poll|cancel)$/.exec(url.pathname)?.[1];
  if (request.method !== 'POST' || !action) return json({ error: 'not_found' }, 404);
  if (request.headers.get('Origin') && request.headers.get('Origin') !== url.origin) {
    return json({ error: 'forbidden' }, 403);
  }
  const ip = request.headers.get('CF-Connecting-IP') ?? 'local';
  if (!(await env.TV_PAIR_REQUESTS.limit({ key: `${action}:${ip}` })).success) {
    return json({ error: 'rate_limited' }, 429, { 'Retry-After': '60' });
  }
  let body;
  try { body = await readRequest(request); } catch { return json({ error: 'invalid_request' }, 400); }
  if (!body || typeof body !== 'object') return json({ error: 'invalid_request' }, 400);
  const call = (code, payload) => env.TV_PAIRING.get(env.TV_PAIRING.idFromName(code)).fetch('https://pairing/' + action, {
    method: 'POST', body: JSON.stringify(payload),
  });
  if (action === 'start') {
    const secret = b64(crypto.getRandomValues(new Uint8Array(32)));
    const secretHash = await hash(secret);
    for (let attempt = 0; attempt < 3; attempt++) {
      const code = Array.from(crypto.getRandomValues(new Uint8Array(8)), (byte) => ALPHABET[byte & 31]).join('');
      const started = await call(code, { secretHash });
      if (started.ok) return json({ code, secret, expiresIn: LIFETIME_MS / 1000, interval: 4 }, 201);
    }
    return json({ error: 'unavailable' }, 503);
  }
  const code = typeof body.code === 'string' ? body.code.toUpperCase().replace(/[ -]/g, '') : '';
  if (!CODE.test(code)) return json({ error: 'invalid_code' }, 400);
  if (action === 'approve') {
    const uid = await approvingUid(request, env, emulator);
    if (!uid) return json({ error: 'unauthorized' }, 401);
    return call(code, { uid });
  }
  if (typeof body.secret !== 'string' || !SECRET.test(body.secret)) return json({ error: 'invalid_request' }, 400);
  // The caller cannot choose the signer or the UID that gets signed.
  return call(code, { secretHash: await hash(body.secret), emulator });
}

export class TvPairing extends DurableObject {
  async alarm() {
    await this.ctx.storage.deleteAll();
  }

  async fetch(request) {
    const action = new URL(request.url).pathname.slice(1);
    const { secretHash, uid, emulator } = await request.json();
    const storage = this.ctx.storage;
    const result = await storage.transaction(async (tx) => {
      const session = await tx.get('session');
      if (action === 'start') {
        if (session) return { status: 409 };
        const expiresAt = Date.now() + LIFETIME_MS;
        await tx.put('session', { secretHash, expiresAt });
        await tx.setAlarm(expiresAt);
        return { status: 201 };
      }
      if (!session || Date.now() >= session.expiresAt || session.closed) return { status: 410 };
      if (action === 'approve') {
        if (session.uid) return { status: session.uid === uid ? 200 : 409 };
        await tx.put('session', { ...session, uid });
        return { status: 200 };
      }
      if (session.secretHash !== secretHash) return { status: 410 };
      if (action === 'cancel') {
        await tx.put('session', { closed: true, expiresAt: session.expiresAt });
        return { status: 200 };
      }
      return { status: 200, uid: session.uid };
    });
    if (result.status === 410) return json({ error: 'expired' }, 410);
    if (result.status === 409) return json({ error: 'already_approved' }, 409);
    if (!result.uid) return json({ status: action === 'poll' ? 'pending' : 'ok' }, result.status);
    const token = await mintToken(result.uid, this.env, emulator);
    const claimed = await storage.transaction(async (tx) => {
      const session = await tx.get('session');
      if (!session || Date.now() >= session.expiresAt || session.closed || session.secretHash !== secretHash) return false;
      await tx.put('session', { closed: true, expiresAt: session.expiresAt });
      return true;
    });
    return claimed ? json({ status: 'approved', token }) : json({ error: 'expired' }, 410);
  }
}
