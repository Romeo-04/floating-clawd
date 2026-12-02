// The two windows: floating Clawd and the glass panel.
import { BrowserWindow, screen } from 'electron';
import { fileURLToPath } from 'node:url';
import { join, dirname } from 'node:path';
import { spriteHeight, spriteRects } from '../core/sprite.js';
import { clampToWorkArea, panelPlacement, bubblePlacement } from '../core/placement.js';

const here = dirname(fileURLToPath(import.meta.url));
const preload = join(here, '..', 'preload', 'preload.cjs');
const page = name => join(here, '..', 'renderer', name, 'index.html');

export const PANEL_SIZE = { width: 340, height: 560 };
const PAD_X = 8, PAD_TOP = 18, PAD_BOTTOM = 8; // room for the hop and drop shadow
const LIFT = 11; // bob (3px) + hop (8px) in clawd.css

export const clawdWindowSize = size => ({ width: size + PAD_X * 2, height: spriteHeight(size) + PAD_TOP + PAD_BOTTOM });

const workAreas = () => {
  const primary = screen.getPrimaryDisplay();
  const others = screen.getAllDisplays().filter(d => d.id !== primary.id);
  return [primary, ...others].map(d => d.workArea);
};

export function onScreenPosition(pos, size) {
  const { width, height } = clawdWindowSize(size);
  const start = pos ?? { x: Number.MAX_SAFE_INTEGER, y: 0 }; // no saved position → primary bottom-right
  return clampToWorkArea({ ...start, width, height }, workAreas());
}

const common = {
  frame: false, resizable: false, maximizable: false, minimizable: false, fullscreenable: false,
  skipTaskbar: true, alwaysOnTop: true, show: false,
  webPreferences: { preload, contextIsolation: true, sandbox: true, nodeIntegration: false, backgroundThrottling: false },
};

// Both windows only ever show local pages: block navigation and new windows.
function lockDown(win) {
  win.webContents.on('will-navigate', e => e.preventDefault());
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
}

export function createClawdWindow({ size, pos }) {
  const { width, height } = clawdWindowSize(size);
  const { x, y } = onScreenPosition(pos, size);
  const win = new BrowserWindow({
    ...common, x, y, width, height, transparent: true, hasShadow: false, focusable: false,
    backgroundColor: '#00000000', title: 'Clawd',
  });
  win.setAlwaysOnTop(true, 'screen-saver');
  win.setVisibleOnAllWorkspaces(true);
  lockDown(win);
  win.loadFile(page('clawd'));
  win.once('ready-to-show', () => win.showInactive());
  return win;
}

// Only Clawd's own pixels (with room to bob and hop, plus his shadow) belong to the window,
// so Windows sends clicks anywhere else straight to whatever is underneath. This replaces
// setIgnoreMouseEvents({ forward: true }), whose system-wide mouse hook froze the laptop.
export function shapeClawdWindow(win, mood, size) {
  const rects = spriteRects(mood, size).map(r => ({
    x: r.x + PAD_X, y: r.y + PAD_TOP - LIFT, width: r.width, height: r.height + LIFT,
  }));
  const inset = Math.round(size * 0.12);
  rects.push({ x: PAD_X + inset - 2, y: PAD_TOP + spriteHeight(size) - 3, width: size - 2 * inset + 4, height: PAD_BOTTOM + 3 });
  win.setShape(rects);
}

export function resizeClawdWindow(win, size) {
  const old = win.getBounds();
  const { width, height } = clawdWindowSize(size);
  const pos = clampToWorkArea(
    { x: old.x + old.width - width, y: old.y + old.height - height, width, height }, workAreas());
  win.setBounds({ ...pos, width, height });
  return pos;
}

export function createPanelWindow() {
  const win = new BrowserWindow({
    ...common, ...PANEL_SIZE, title: 'Floating Clawd',
    backgroundColor: '#00000000', backgroundMaterial: 'acrylic', roundedCorners: true,
  });
  win.setAlwaysOnTop(true, 'floating');
  lockDown(win);
  win.loadFile(page('panel'));
  return win;
}

export function placePanel(panel, clawdWin) {
  const c = clawdWin.getBounds();
  const area = screen.getDisplayMatching(c).workArea;
  const { x, y, side } = panelPlacement(c, PANEL_SIZE, area);
  panel.setBounds({ x, y, ...PANEL_SIZE });
  return side;
}

// Clawd's speech bubble. Not focusable, so it never steals focus from what you're doing.
export const BUBBLE_WIDTH = 260;

export function createBubbleWindow() {
  const win = new BrowserWindow({
    ...common, width: BUBBLE_WIDTH, height: 100, transparent: true, hasShadow: false, focusable: false,
    backgroundColor: '#00000000', title: 'Clawd says',
  });
  win.setAlwaysOnTop(true, 'screen-saver');
  win.setVisibleOnAllWorkspaces(true);
  lockDown(win);
  win.loadFile(page('bubble'));
  return win;
}

export function placeBubble(bubble, clawdWin, height) {
  const c = clawdWin.getBounds();
  const area = screen.getDisplayMatching(c).workArea;
  const { x, y, below, tailX } = bubblePlacement(c, { width: BUBBLE_WIDTH, height }, area);
  bubble.setBounds({ x, y, width: BUBBLE_WIDTH, height });
  return { below, tailX };
}
