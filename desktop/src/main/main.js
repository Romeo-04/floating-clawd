// Floating Clawd — app entry. Wires sync, windows, tray, shortcut, mood and timers.
import { app, ipcMain, Tray, Menu, nativeImage, globalShortcut, screen, safeStorage, powerMonitor, dialog } from 'electron';
import { createClient } from '@supabase/supabase-js';
import { readFileSync, existsSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createSettings } from './settings.js';
import { TaskSync } from './sync.js';
import { OrcaWatcher } from './orca.js';
import { noticeFor } from '../core/orca.js';
import { pickMood, FIDGETS } from '../core/mood.js';
import { clampSize, SIZE_PRESETS, SIZE_DEFAULT } from '../core/placement.js';
import { clawdIconPNG } from '../core/png.js';
import { PALETTES } from '../core/sprite.js';
import { createClawdWindow, createPanelWindow, createBubbleWindow, placePanel, placeBubble, resizeClawdWindow, shapeClawdWindow, onScreenPosition, clawdWindowSize } from './windows.js';

const appRoot = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const SHORTCUT = 'Control+Alt+Space';

if (!app.requestSingleInstanceLock()) app.quit();
app.setAppUserModelId('com.floatingclawd.desktop');

let settings, sync, tray, clawdWin, panelWin, bubbleWin, orca;
let panelOpen = false;
let lastState = { view: { open: [], done: [], total: 0, doneCount: 0 }, status: 'signed-out' };
let justCompletedUntil = 0;
let dragTimer = null;
let shapedAs = '';
let fidget = null; // random idle pose, see scheduleFidget
let blurClosedAt = 0; // clicking Clawd or the tray blurs the panel first; don't let that click reopen it

function loadConfig() {
  const candidates = [
    join(app.getPath('userData'), 'config.local.json'),
    app.isPackaged ? join(process.resourcesPath, 'config.local.json') : join(appRoot, 'config.local.json'),
  ];
  for (const file of candidates) {
    if (!existsSync(file)) continue;
    try {
      const c = JSON.parse(readFileSync(file, 'utf8'));
      if (c.supabaseUrl && c.supabaseAnonKey && !c.supabaseUrl.includes('YOUR-PROJECT')) return c;
    } catch { /* fall through */ }
  }
  return null;
}

function makeClient({ supabaseUrl, supabaseAnonKey }) {
  return createClient(supabaseUrl, supabaseAnonKey, {
    auth: {
      storage: {
        getItem: k => settings.getSecret(`sb:${k}`),
        setItem: (k, v) => settings.setSecret(`sb:${k}`, v),
        removeItem: k => settings.setSecret(`sb:${k}`, null),
      },
      persistSession: true, autoRefreshToken: true, detectSessionInUrl: false,
    },
  });
}

const send = (channel, value) => {
  for (const w of [clawdWin, panelWin, bubbleWin]) if (w && !w.isDestroyed()) w.webContents.send(channel, value);
};

function broadcastState(state) {
  lastState = state;
  send('state', state);
  updateMood();
  refreshTray();
}

function updateMood() {
  const { view, status } = lastState;
  const mood = pickMood({
    open: view.open.length, done: view.doneCount, hour: new Date().getHours(), panelOpen,
    offline: status !== 'synced' && status !== 'syncing',
    idleMinutes: powerMonitor.getSystemIdleTime() / 60,
    justCompleted: Date.now() < justCompletedUntil, fidget, notifying: !!bubble.notice,
  });
  send('mood', mood);
  reshapeClawd(mood);
}

function reshapeClawd(mood) {
  const key = `${mood}@${currentSize()}`;
  if (key === shapedAs || !clawdWin || clawdWin.isDestroyed()) return;
  shapedAs = key;
  shapeClawdWindow(clawdWin, mood, currentSize());
}

// ---------- panel ----------
function setPanel(open) {
  if (!panelWin || panelWin.isDestroyed()) return;
  panelOpen = open;
  if (open) {
    placePanel(panelWin, clawdWin);
    panelWin.show();
    panelWin.focus();
  } else {
    panelWin.hide();
  }
  send('panel', open);
  updateMood();
}
const togglePanel = () => {
  if (!panelOpen && Date.now() - blurClosedAt < 300) return;
  setPanel(!panelOpen);
};

// ---------- colour ----------
const currentColor = () => (PALETTES[settings.get('clawdColor')] ? settings.get('clawdColor') : 'orange');
const trayIcon = () => nativeImage.createFromBuffer(clawdIconPNG(32, 'idle', currentColor()));

function setClawdColor(color) {
  settings.set('clawdColor', color);
  send('color', color);
  tray?.setImage(trayIcon());
  refreshTray();
}

// ---------- size + position ----------
const currentSize = () => clampSize(settings.get('clawdSize') ?? SIZE_DEFAULT);

function setClawdSize(px) {
  const size = clampSize(px);
  settings.set('clawdSize', size);
  const pos = resizeClawdWindow(clawdWin, size);
  settings.set('clawdPos', pos);
  send('size', size);
  updateMood();
  if (panelOpen) placePanel(panelWin, clawdWin);
  placeBubbleNow();
  refreshTray();
}

// Move with an explicit size: setPosition alone grows the window a few px per call at 125%/150% scaling.
const moveClawd = (x, y) => clawdWin.setBounds({ x, y, ...clawdWindowSize(currentSize()) });

function keepClawdOnScreen() {
  const { x, y } = clawdWin.getBounds();
  const pos = onScreenPosition({ x, y }, currentSize());
  moveClawd(pos.x, pos.y);
  settings.set('clawdPos', pos);
}

// ---------- Orca: speech bubble when an agent finishes ----------
const BUBBLE_MS = 8000;
const bubble = { queue: [], notice: null, height: 0, timer: null };
const orcaAlertsOn = () => settings.get('orcaAlerts') !== false;

function queueNotice(notice) {
  if (!clawdWin.isVisible()) return; // Clawd is hidden: don't pop a bubble out of nowhere
  bubble.queue.push(notice);
  if (!bubble.notice) nextNotice();
}

// Show the next queued notice, or hide the bubble when there are none left.
function nextNotice() {
  clearTimeout(bubble.timer);
  bubble.notice = bubble.queue.shift() ?? null;
  bubble.height = 0;
  if (bubble.notice) {
    bubbleWin.webContents.send('bubble:show', bubble.notice); // the renderer answers with bubble:size
    bubble.timer = setTimeout(nextNotice, BUBBLE_MS);
  } else {
    bubbleWin.hide();
  }
  updateMood();
}

function clearNotices() {
  bubble.queue.length = 0;
  nextNotice();
}

function placeBubbleNow() {
  if (!bubble.notice || !bubble.height) return;
  bubbleWin.webContents.send('bubble:place', placeBubble(bubbleWin, clawdWin, bubble.height));
}

function setOrcaAlerts(on) {
  settings.set('orcaAlerts', on);
  if (on) orca.start(); else { orca.stop(); clearNotices(); }
  refreshTray();
}

// ---------- tray ----------
function refreshTray() {
  if (!tray) return;
  const size = currentSize();
  const signedIn = lastState.status !== 'signed-out' && lastState.status !== 'not-configured';
  const autostart = app.getLoginItemSettings().openAtLogin;
  tray.setToolTip(`Floating Clawd · ${lastState.view.doneCount}/${lastState.view.total} done`);
  tray.setContextMenu(Menu.buildFromTemplate([
    { label: 'Open list', accelerator: SHORTCUT, click: () => setPanel(true) },
    { label: clawdWin.isVisible() ? 'Hide Clawd' : 'Show Clawd', click: () => {
      if (clawdWin.isVisible()) { setPanel(false); clearNotices(); clawdWin.hide(); } else clawdWin.showInactive();
      refreshTray();
    } },
    { label: 'Colour', submenu: Object.keys(PALETTES).map(c => ({
      label: c[0].toUpperCase() + c.slice(1), type: 'radio', checked: currentColor() === c, click: () => setClawdColor(c),
    })) },
    { label: 'Size', submenu: Object.entries(SIZE_PRESETS).map(([label, px]) => ({
      label, type: 'radio', checked: size === px, click: () => setClawdSize(px),
    })) },
    { label: 'Orca alerts', type: 'checkbox', checked: orcaAlertsOn(), click: item => setOrcaAlerts(item.checked) },
    { type: 'separator' },
    { label: 'Start with Windows', type: 'checkbox', checked: autostart, enabled: app.isPackaged,
      click: item => { app.setLoginItemSettings({ openAtLogin: item.checked }); settings.set('autostart', item.checked); } },
    { label: 'Sign out', enabled: signedIn && !!sync, click: () => signOut() },
    { type: 'separator' },
    { label: 'Turn off', click: () => app.quit() },
  ]));
}

// Signing out wipes the local cache, so warn first if some edits haven't reached Supabase.
async function signOut() {
  const unsent = sync.pendingCount();
  if (unsent > 0) {
    const { response } = await dialog.showMessageBox({
      type: 'warning', buttons: ['Sign out anyway', 'Cancel'], defaultId: 1, cancelId: 1,
      title: 'Floating Clawd', message: `${unsent} change${unsent === 1 ? " hasn't" : "s haven't"} synced yet.`,
      detail: 'Signing out now will lose them. Connect to the internet first to keep them.',
    });
    if (response !== 0) return { ok: false, error: 'Sign-out cancelled' };
  }
  await sync.signOut();
  return { ok: true };
}

// ---------- IPC ----------
function wireIPC() {
  const needSync = fn => async (...args) => (sync ? fn(...args) : { ok: false, error: 'Supabase is not set up yet' });
  ipcMain.handle('tasks:add', needSync((_e, t) => sync.add(t)));
  ipcMain.handle('tasks:toggle', needSync(async (_e, id) => {
    const r = await sync.toggle(id);
    if (r.done) { justCompletedUntil = Date.now() + 1200; updateMood(); setTimeout(updateMood, 1300); }
    return r;
  }));
  ipcMain.handle('tasks:rename', needSync((_e, id, t) => sync.rename(id, t)));
  ipcMain.handle('tasks:remove', needSync((_e, id) => sync.remove(id)));
  ipcMain.handle('tasks:reorder', needSync((_e, ids) => sync.reorder(ids)));
  ipcMain.handle('auth:sign-in', needSync((_e, email, pw) => sync.signIn(email, pw)));
  ipcMain.handle('auth:sign-out', needSync(() => signOut()));

  ipcMain.on('renderer:ready', e => {
    e.sender.send('state', lastState);
    e.sender.send('size', currentSize());
    e.sender.send('color', currentColor());
    e.sender.send('panel', panelOpen);
    updateMood();
  });
  ipcMain.on('clawd:resize-by', (_e, delta) => setClawdSize(currentSize() + Number(delta || 0)));
  ipcMain.on('clawd:click', togglePanel);
  ipcMain.on('clawd:set-color', (_e, color) => { if (Object.hasOwn(PALETTES, color)) setClawdColor(color); });
  ipcMain.on('panel:close', () => setPanel(false));
  ipcMain.on('bubble:size', (e, height) => {
    if (!bubble.notice || e.sender !== bubbleWin.webContents) return;
    bubble.height = Math.max(40, Math.min(240, Math.ceil(Number(height) || 0)));
    placeBubbleNow();
    bubbleWin.showInactive();
  });
  ipcMain.on('bubble:dismiss', nextNotice);
  ipcMain.on('app:quit', () => app.quit());

  ipcMain.on('clawd:drag-start', () => {
    const start = screen.getCursorScreenPoint();
    const origin = clawdWin.getBounds();
    clearInterval(dragTimer);
    dragTimer = setInterval(() => {
      const p = screen.getCursorScreenPoint();
      moveClawd(origin.x + p.x - start.x, origin.y + p.y - start.y);
      if (panelOpen) placePanel(panelWin, clawdWin);
      placeBubbleNow();
    }, 16);
  });
  ipcMain.on('clawd:drag-end', () => {
    clearInterval(dragTimer);
    dragTimer = null;
    keepClawdOnScreen();
    if (panelOpen) placePanel(panelWin, clawdWin);
    placeBubbleNow();
  });
}

// ---------- timers ----------
// Every 1.5–4 min Clawd briefly does something random, so he doesn't sit frozen all day.
function scheduleFidget() {
  setTimeout(() => {
    fidget = FIDGETS[Math.floor(Math.random() * FIDGETS.length)];
    updateMood();
    setTimeout(() => { fidget = null; updateMood(); }, 6000);
    scheduleFidget();
  }, (90 + Math.random() * 150) * 1000);
}

function scheduleMidnight() {
  const now = new Date();
  const next = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1, 0, 0, 5);
  setTimeout(() => {
    if (sync) sync.emitState(); // view is rebuilt with the new "today"
    scheduleMidnight();
  }, next - now);
}

// ---------- start ----------
app.whenReady().then(async () => {
  settings = createSettings({ dir: app.getPath('userData'), crypto: safeStorage });

  if (app.isPackaged && settings.get('autostart') === undefined) {
    app.setLoginItemSettings({ openAtLogin: true });
    settings.set('autostart', true);
  }

  clawdWin = createClawdWindow({ size: currentSize(), pos: settings.get('clawdPos') });
  panelWin = createPanelWindow();
  panelWin.on('close', e => { if (!app.isQuitting) { e.preventDefault(); setPanel(false); } });
  panelWin.on('blur', () => { if (panelOpen) { blurClosedAt = Date.now(); setPanel(false); } });

  bubbleWin = createBubbleWindow();
  orca = new OrcaWatcher();
  orca.on('finished', agent => queueNotice(noticeFor(agent)));
  if (orcaAlertsOn()) orca.start();

  tray = new Tray(trayIcon());
  tray.on('click', togglePanel);

  wireIPC();
  globalShortcut.register(SHORTCUT, togglePanel);

  screen.on('display-removed', keepClawdOnScreen);
  screen.on('display-metrics-changed', keepClawdOnScreen);
  powerMonitor.on('resume', () => sync?.wake());
  setInterval(updateMood, 60_000);
  scheduleMidnight();
  scheduleFidget();

  const config = loadConfig();
  if (!config) {
    broadcastState({ ...lastState, status: 'not-configured' });
  } else {
    sync = new TaskSync({ client: makeClient(config), settings, clearSession: () => settings.clearSecrets('sb:') });
    sync.on('state', broadcastState);
    broadcastState(sync.snapshot());
    await sync.start();
  }
  refreshTray();
});

app.on('second-instance', () => { clawdWin?.showInactive(); setPanel(true); });
app.on('before-quit', () => { app.isQuitting = true; });
app.on('will-quit', () => globalShortcut.unregisterAll());
app.on('window-all-closed', e => e.preventDefault());
