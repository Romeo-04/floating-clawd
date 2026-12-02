// Random idle poses, one every few minutes (see scheduleFidget in main.js).
export const FIDGETS = ['happy', 'wave', 'look-left', 'look-right', 'look-up', 'wink', 'stretch', 'music', 'heart'];

// Which pose Clawd shows. 'blink' is an animation frame, not a mood.
// `fidget` is a random idle animation; it only shows when nothing more meaningful applies.
// `notifying` is true while Clawd's speech bubble is up: he waves to get your attention.
export function pickMood({ open, done, hour, panelOpen, offline, idleMinutes, justCompleted, fidget = null, notifying = false }) {
  if (notifying) return 'wave';
  if (offline) return 'offline';
  if (justCompleted) return 'happy';
  if (open + done > 0 && open === 0) return 'celebrate';
  if (panelOpen) return 'typing';
  if (hour >= 23 || hour < 5 || idleMinutes >= 30) return 'sleepy';
  if (hour >= 5 && hour < 12 && done === 0 && open > 0) return 'coffee';
  return fidget ?? 'idle';
}
