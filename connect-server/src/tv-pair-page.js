export const approvalPage = `<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Sign in to Auralis TV</title>
<style>
  :root { color-scheme: dark; font: 16px system-ui, sans-serif; background: #121419; color: #f7f7fb; }
  body { margin: 0; padding: 24px; min-height: calc(100vh - 48px); display: grid; place-items: center; }
  main { box-sizing: border-box; width: min(100%, 440px); padding: 28px; background: #20232c; border-radius: 20px; }
  h1 { font-size: 1.7rem; margin: 0 0 12px; }
  p, label { color: #d2d6e0; }
  label, input, button, .button { display: block; }
  input, button, .button { box-sizing: border-box; width: 100%; font: inherit; border: 1px solid #6c7387;
    border-radius: 10px; padding: 12px; margin: 6px 0 12px; }
  input { background: #151821; color: #fff; }
  button, .button { cursor: pointer; text-align: center; background: #303645; color: #fff; text-decoration: none; }
  button.primary { background: #c9ddff; color: #121925; border-color: transparent; font-weight: 650; }
  input:focus-visible, button:focus-visible, a:focus-visible { outline: 2px solid #c9ddff; outline-offset: 3px; }
  [hidden] { display: none !important; }
</style>
<main>
  <h1>Sign in to Auralis TV</h1>
  <section id="flow" hidden>
    <p>Check that this code matches the one on your TV.</p>
    <label for="code">TV pairing code</label>
    <input id="code" maxlength="9" autocomplete="off" autocapitalize="characters" spellcheck="false" placeholder="ABCD-EFGH">
    <a id="open-app" class="button" hidden>Open Auralis to approve</a>
    <div id="signin">
      <button id="google" type="button">Sign in with Google</button>
      <form id="email-form">
        <label for="email">Email</label>
        <input id="email" type="email" autocomplete="username" required>
        <label for="password">Password</label>
        <input id="password" type="password" autocomplete="current-password" required>
        <button type="submit">Sign in with email</button>
      </form>
    </div>
    <div id="confirm" hidden>
      <p id="account"></p>
      <button id="approve" type="button" class="primary">Approve TV</button>
      <button id="switch-account" type="button">Use a different account</button>
    </div>
  </section>
  <p id="status" role="status">Loading sign-in…</p>
</main>
<script type="module" src="/tv/approve.js"></script>
</html>`;

export const approvalScript = `
import { initializeApp } from 'https://www.gstatic.com/firebasejs/12.7.0/firebase-app.js';
import {
  browserSessionPersistence, connectAuthEmulator, getAuth, GoogleAuthProvider, onAuthStateChanged,
  setPersistence, signInWithEmailAndPassword, signInWithPopup, signOut,
} from 'https://www.gstatic.com/firebasejs/12.7.0/firebase-auth.js';

const el = (id) => document.getElementById(id);
const code = el('code');
const status = el('status');
const showStatus = (message) => { status.textContent = message; };
const normalizedCode = () => code.value.toUpperCase().replace(/[ -]/g, '');
const validCode = () => /^[A-HJ-NP-Z2-9]{8}$/.test(normalizedCode());
const fromQr = location.hash.slice(1).toUpperCase();
if (/^[A-HJ-NP-Z2-9]{8}$/.test(fromQr)) code.value = fromQr.slice(0, 4) + '-' + fromQr.slice(4);
window.addEventListener('hashchange', () => location.reload());

function updateAppLink() {
  const link = el('open-app');
  link.hidden = !/Android/i.test(navigator.userAgent) || !validCode();
  if (!link.hidden) link.href = 'auralis-tv-pair://approve/' + normalizedCode();
}
code.addEventListener('input', updateAppLink);
updateAppLink();

try {
  const response = await fetch('/tv/config');
  if (!response.ok) throw new Error('Pairing unavailable');
  const { apiKey, projectId, emulator } = await response.json();
  const auth = getAuth(initializeApp({ apiKey, projectId, authDomain: projectId + '.firebaseapp.com' }));
  if (emulator) connectAuthEmulator(auth, emulator, { disableWarnings: true });
  await setPersistence(auth, browserSessionPersistence);
  onAuthStateChanged(auth, (user) => {
    el('signin').hidden = Boolean(user);
    el('confirm').hidden = !user;
    el('account').textContent = user ? 'Approve this TV as ' + (user.email || user.displayName || 'your Auralis account') + '.' : '';
  });
  el('google').addEventListener('click', async () => {
    showStatus('');
    try { await signInWithPopup(auth, new GoogleAuthProvider()); }
    catch { showStatus('Google sign-in could not finish. Try again or sign in with email.'); }
  });
  el('email-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    showStatus('');
    try {
      await signInWithEmailAndPassword(auth, el('email').value.trim(), el('password').value);
      el('password').value = '';
    } catch { showStatus('Sign-in failed. Check your email and password.'); }
  });
  el('switch-account').addEventListener('click', () => {
    showStatus('');
    signOut(auth).catch(() => showStatus('Could not switch accounts. Try again.'));
  });
  el('approve').addEventListener('click', async () => {
    if (!validCode()) { showStatus('Enter the eight-character code on your TV.'); code.focus(); return; }
    if (!auth.currentUser) return;
    el('approve').disabled = true;
    try {
      const token = await auth.currentUser.getIdToken();
      const approval = await fetch('/v1/tv-pair/approve', {
        method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
        body: JSON.stringify({ code: normalizedCode() }),
      });
      if (approval.ok) {
        el('flow').hidden = true;
        showStatus('TV approved. You can return to Auralis on your TV.');
      } else if ([409, 410].includes(approval.status)) {
        showStatus('This code is no longer available. Get a new code on your TV.');
      } else if (approval.status === 401) {
        showStatus('Sign in again to approve this TV.');
      } else {
        showStatus('Could not approve the TV. Try again shortly.');
      }
    } catch { showStatus('Could not reach Auralis. Check your connection and try again.'); }
    finally { el('approve').disabled = false; }
  });
  el('flow').hidden = false;
  showStatus('');
} catch {
  showStatus('Phone sign-in is unavailable right now. You can sign in directly on your TV.');
}
`;
