const keys = document.querySelector('#keys');
const preedit = document.querySelector('#preedit');
const committed = document.querySelector('#committed');
const drawer = document.querySelector('#drawer');
const expand = document.querySelector('#expand');
let timer;
let composing = 'nihao';
function setDrawer(open) {
  drawer.classList.toggle('open', open);
  drawer.inert = !open;
  expand.setAttribute('aria-expanded', String(open));
  expand.setAttribute('aria-label', open ? '收起更多候选' : '展开更多候选');
}
function update() { preedit.textContent = composing || '拼音'; }
function commit(word) {
  clearTimeout(timer);
  committed.textContent = word;
  composing = '';
  update();
  setDrawer(false);
  expand.focus({preventScroll:true});
}
function press(value, button) {
  clearTimeout(timer);
  button.classList.add('pressed');
  setTimeout(() => button.classList.remove('pressed'), 140);
  if (value === '⌫') composing = composing.slice(0, -1);
  else if (value === '空格' || value === '确认') { if (composing) commit(composing === 'nihao' ? '你好' : composing); }
  else if (/^[a-z]$/.test(value)) composing = (composing + value).slice(-20);
  update();
}
const rows = [
  ['q','w','e','r','t','y','u','i','o','p'],
  ['a','s','d','f','g','h','j','k','l'],
  ['⇧','z','x','c','v','b','n','m','⌫'],
  ['符','中 / 英','，','空格','。','确认']
];
rows.forEach((row,index) => {
  const el = document.createElement('div');
  el.className = 'key-row' + (index === 1 ? ' indent' : '');
  row.forEach(value => {
    const button = document.createElement('button');
    const supported = /^[a-z]$/.test(value) || ['⌫','空格','确认'].includes(value);
    button.type = 'button';
    button.className = 'key' + (value === '空格' ? ' space' : value === '确认' ? ' enter' : /^[a-z，。]$/.test(value) ? '' : ' special');
    button.textContent = value;
    if (!supported) { button.disabled = true; button.title = '示意按键，未实现'; }
    button.setAttribute('aria-label', value === '⌫' ? '删除拼音' : value);
    button.addEventListener('click', () => press(value,button));
    el.append(button);
  });
  keys.append(el);
});
document.querySelectorAll('[data-word]').forEach(button => button.addEventListener('click', () => commit(button.dataset.word)));
expand.addEventListener('click', () => setDrawer(!drawer.classList.contains('open')));
document.querySelector('#close-drawer').addEventListener('click', () => {setDrawer(false);expand.focus({preventScroll:true});});
document.addEventListener('keydown', event => {if (event.key === 'Escape') setDrawer(false);});
function replay() {
  clearTimeout(timer);
  setDrawer(false);
  committed.textContent = '让表达，自然发生。';
  composing = '';
  update();
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (reduced) { composing = 'nihao'; update(); return; }
  let i = 0;
  function tick() {
    composing = 'nihao'.slice(0, ++i);
    update();
    const button = Array.from(keys.querySelectorAll('button')).find(b => b.textContent === 'nihao'[i-1]);
    if (button) {button.classList.add('pressed');setTimeout(() => button.classList.remove('pressed'),160);}
    if (i < 5) timer = setTimeout(tick, 210);
  }
  timer = setTimeout(tick, 250);
}
document.querySelector('#replay').addEventListener('click', replay);
const schemeButtons = document.querySelectorAll('[data-scheme]');
schemeButtons.forEach(button => button.addEventListener('click', () => {
  schemeButtons.forEach(item => item.setAttribute('aria-pressed', String(item === button)));
  document.querySelector('#scheme-code').textContent = button.dataset.scheme === 'xiaohe' ? 'nihc' : 'nihao';
}));
