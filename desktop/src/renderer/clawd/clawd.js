// Floating Clawd: draws the sprite, animates moods, and handles drag, click and Ctrl+wheel.
// Click-through on transparent areas is done by the window's shape (see shapeClawdWindow).
import { spriteSVG, isOpaque } from '../../core/sprite.js';

const api = window.clawd;
const bob = document.getElementById('bob');
const hop = document.getElementById('hop');
const sprite = document.getElementById('sprite');

const RESIZE_STEP = 8;
const CLICK_SLOP = 4;
const BLINK_MOODS = new Set(['idle', 'typing', 'look-left', 'look-right', 'look-up']);

let mood = 'idle';
let size = 104;
let color = 'orange';
let blinking = false;
let drag = null; // { x, y, moved }
let dim = false; // twinkle frame

function render() {
  sprite.innerHTML = spriteSVG(mood, size, { blink: blinking, color });
  sprite.className = dim ? `${mood} dim` : mood;
}

function setMood(next) {
  if (next === mood) return;
  mood = next;
  if (mood === 'happy') startHop(false);
  else if (mood === 'celebrate') startHop(true);
  else stopHop();
  startTwinkle();
  render();
}

// ---- motion: timers change a transform or class only when the frame changes ----
const still = matchMedia('(prefers-reduced-motion: reduce)');
const HOP_PX = [-8, -3, 0];
const TWINKLE_MS = { celebrate: 300, music: 400, heart: 500 };
let bobUp = false, hopTimer = null, twinkleTimer = null;

setInterval(() => { // bob: two frames, 0.6 s each
  bobUp = !bobUp && !drag && !still.matches;
  bob.style.transform = bobUp ? 'translateY(-3px)' : '';
}, 600);

function stopHop() {
  clearInterval(hopTimer);
  hopTimer = null;
  hop.style.transform = '';
}

function startHop(loop) {
  stopHop();
  if (still.matches) return;
  let i = 0;
  const frame = () => {
    if (i === HOP_PX.length) { if (!loop) return stopHop(); i = 0; }
    hop.style.transform = drag ? '' : `translateY(${HOP_PX[i++]}px)`;
  };
  frame();
  hopTimer = setInterval(frame, 300);
}

function startTwinkle() {
  clearInterval(twinkleTimer);
  twinkleTimer = null;
  dim = false;
  const ms = TWINKLE_MS[mood];
  if (!ms || still.matches) return;
  twinkleTimer = setInterval(() => { dim = !dim; sprite.classList.toggle('dim', dim); }, ms);
}

// ---- blink: every 3–6 s for 140 ms ----
function scheduleBlink() {
  setTimeout(() => {
    if (BLINK_MOODS.has(mood) && !drag) {
      blinking = true; render();
      setTimeout(() => { blinking = false; render(); }, 140);
    }
    scheduleBlink();
  }, 3000 + Math.random() * 3000);
}

// ---- pointer ----
function overClawd(e) {
  const r = sprite.getBoundingClientRect();
  return isOpaque(mood, e.clientX - r.left, e.clientY - r.top, size);
}

function endDrag(e) {
  if (!drag) return;
  const moved = drag.moved || Math.hypot(e.screenX - drag.x, e.screenY - drag.y) >= CLICK_SLOP;
  drag = null;
  api.dragEnd();
  if (!moved) api.clawdClick();
}

window.addEventListener('mousemove', e => {
  if (!drag) return;
  if (e.buttons === 0) return endDrag(e); // mouseup was lost outside the window
  if (Math.hypot(e.screenX - drag.x, e.screenY - drag.y) >= CLICK_SLOP) drag.moved = true;
});

window.addEventListener('mousedown', e => {
  if (e.button !== 0 || !overClawd(e)) return;
  drag = { x: e.screenX, y: e.screenY, moved: false };
  api.dragStart();
});

window.addEventListener('mouseup', e => { if (e.button === 0) endDrag(e); });

window.addEventListener('wheel', e => {
  if (!e.ctrlKey || !overClawd(e)) return;
  e.preventDefault();
  api.resizeBy(e.deltaY < 0 ? RESIZE_STEP : -RESIZE_STEP);
}, { passive: false });

// ---- state from main ----
api.onMood(setMood);
api.onSize(px => { size = px; render(); });
api.onColor(c => { color = c; render(); });

render();
scheduleBlink();
api.ready();
