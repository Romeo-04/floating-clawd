// The only bridge between the windows and the app. Renderers never touch Node or Supabase.
const { contextBridge, ipcRenderer } = require('electron');

const on = channel => cb => {
  const handler = (_e, value) => cb(value);
  ipcRenderer.on(channel, handler);
  return () => ipcRenderer.removeListener(channel, handler);
};

contextBridge.exposeInMainWorld('clawd', {
  onState: on('state'),
  onMood: on('mood'),
  onSize: on('size'),
  onColor: on('color'),
  onPanel: on('panel'),
  onBubble: on('bubble:show'),
  onBubblePlace: on('bubble:place'),
  ready: () => ipcRenderer.send('renderer:ready'),

  add: title => ipcRenderer.invoke('tasks:add', title),
  toggle: id => ipcRenderer.invoke('tasks:toggle', id),
  rename: (id, title) => ipcRenderer.invoke('tasks:rename', id, title),
  remove: id => ipcRenderer.invoke('tasks:remove', id),
  reorder: ids => ipcRenderer.invoke('tasks:reorder', ids),
  signIn: (email, password) => ipcRenderer.invoke('auth:sign-in', email, password),
  signOut: () => ipcRenderer.invoke('auth:sign-out'),

  resizeBy: delta => ipcRenderer.send('clawd:resize-by', delta),
  dragStart: () => ipcRenderer.send('clawd:drag-start'),
  dragEnd: () => ipcRenderer.send('clawd:drag-end'),
  clawdClick: () => ipcRenderer.send('clawd:click'),
  setColor: color => ipcRenderer.send('clawd:set-color', color),
  closePanel: () => ipcRenderer.send('panel:close'),
  bubbleSize: height => ipcRenderer.send('bubble:size', height),
  bubbleDismiss: () => ipcRenderer.send('bubble:dismiss'),
  quit: () => ipcRenderer.send('app:quit'),
});
