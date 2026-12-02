// Clawd's speech bubble: shows one notice at a time from main, reports its height so main
// can size and place the window, and dismisses on click.
const api = window.clawd;
const bubble = document.getElementById('bubble');
const where = document.getElementById('where');
const title = document.getElementById('title');
const snippet = document.getElementById('snippet');

api.onColor(c => { document.documentElement.dataset.color = c; });

api.onBubble(async notice => {
  where.textContent = notice.where;
  title.textContent = notice.title;
  snippet.textContent = notice.snippet;
  snippet.hidden = !notice.snippet;
  bubble.title = `${notice.title}\nClick to dismiss`;
  bubble.hidden = false;
  bubble.classList.remove('pop');
  void bubble.offsetWidth; // restart the pop animation
  bubble.classList.add('pop');
  await document.fonts.ready;
  api.bubbleSize(Math.ceil(document.body.getBoundingClientRect().height));
});

api.onBubblePlace(({ below, tailX }) => {
  document.body.classList.toggle('below', below);
  document.documentElement.style.setProperty('--tail', `${tailX}px`);
});

bubble.addEventListener('click', () => api.bubbleDismiss());

api.ready();
