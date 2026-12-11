'use strict';
(() => {
  const $ = s => document.querySelector(s);
  const $$ = s => [...document.querySelectorAll(s)];
  const output = $('#demo-output'), pinyin = $('#pinyin');
  let mode = 'full', filter = 'all', orientation = 'portrait', clips = [];
  const heights = { portrait: 34, landscape: 49 };
  const samples = {
    ni: [{text:'你',syllable:'ni'},{text:'呢',syllable:'ni'},{text:'泥',syllable:'ni'}],
    hao: [{text:'好',syllable:'hao'},{text:'号',syllable:'hao'},{text:'浩',syllable:'hao'}],
    nihao: [{text:'你好',syllable:'ni hao'},{text:'你',syllable:'ni'},{text:'好',syllable:'hao'}]
  };
  function say(text) { $('#status').textContent = text; }
  function decoded() {
    const raw = pinyin.value.toLowerCase();
    return mode === 'xiaohe' ? ({nihc:'nihao',hc:'hao',ni:'ni'}[raw] || raw) : raw;
  }
  function candidates() { return samples[decoded()] || []; }
  function insert(text) {
    const start = output.selectionStart, end = output.selectionEnd;
    output.setRangeText(text, start, end, 'end');
    say(`已插入「${text}」· 仅网页模拟`);
  }
  function commit(text) { insert(text); pinyin.value = ''; filter = 'all'; renderCandidates(); }
  function renderCandidates() {
    const all = candidates();
    $('#preedit').textContent = pinyin.value ? (decoded() === 'nihao' ? 'ni hao' : decoded()) : '等待输入';
    ['#candidates','#expanded-candidates'].forEach(selector => {
      const container = $(selector); container.replaceChildren();
      const list = selector === '#candidates' ? all : all.filter(c => filter === 'all' || (filter === 'single' ? [...c.text].length === 1 : c.syllable.split(' ').includes(filter)));
      list.forEach(c => { const b = document.createElement('button'); b.textContent = c.text; b.setAttribute('aria-label',`选择候选 ${c.text}`); b.addEventListener('click',() => commit(c.text)); container.append(b); });
      if (!list.length && selector === '#candidates') { const note = document.createElement('span'); note.className='panel-caption'; note.style.margin='0'; note.textContent = pinyin.value ? '此编码无固定样例' : '候选将在这里出现'; container.append(note); }
    });
    $$('[data-filter]').forEach(b => b.setAttribute('aria-pressed',String(b.dataset.filter === filter)));
  }
  function keyPress(key) {
    if (key === '⌫') { if(pinyin.value) pinyin.value=pinyin.value.slice(0,-1); else { const chars=[...output.value]; chars.pop(); output.value=chars.join(''); } }
    else if (key === '空格 / 选首项') { if(candidates().length) return commit(candidates()[0].text); if(pinyin.value) return commit(decoded() === 'nihao' ? 'ni hao' : decoded()); insert(' '); }
    else if (key === '↵') { if(pinyin.value) return commit(decoded() === 'nihao' ? 'ni hao' : decoded()); insert('\n'); }
    else if (key === '清空') { pinyin.value=''; }
    else pinyin.value = (pinyin.value + key).slice(0,20);
    renderCandidates();
  }
  ['qwertyuiop','asdfghjkl','zxcvbnm'].forEach((letters,index) => {
    const row = document.createElement('div'); row.className='key-row';
    [...letters].forEach((letter,i) => { const b=document.createElement('button'); b.className='key'; b.textContent=letter; b.setAttribute('aria-label',`输入 ${letter}`); if(index===0){const s=document.createElement('small');s.textContent=(i+1)%10;b.append(s);} b.addEventListener('click',()=>keyPress(letter));row.append(b); });
    if(index===2){const back=document.createElement('button');back.className='key wide';back.textContent='⌫';back.setAttribute('aria-label','退格');back.addEventListener('click',()=>keyPress('⌫'));row.append(back);}
    $('#keyboard').append(row);
  });
  const bottom=document.createElement('div');bottom.className='key-row';
  ['清空','空格 / 选首项','↵'].forEach(key=>{const b=document.createElement('button');b.textContent=key;b.className='key '+(key.includes('空格')?'space':'wide');b.setAttribute('aria-label',key==='↵'?'提交拼音或换行':key);b.addEventListener('click',()=>keyPress(key));bottom.append(b);});$('#keyboard').append(bottom);
  pinyin.addEventListener('input',()=>{pinyin.value=pinyin.value.replace(/[^a-z]/gi,'').toLowerCase();filter='all';renderCandidates();});
  pinyin.addEventListener('keydown',e=>{if(e.key===' '||e.key==='Enter'){e.preventDefault();keyPress(e.key===' '?'空格 / 选首项':'↵');}if(e.key==='Escape'){pinyin.value='';renderCandidates();}});
  $$('[data-mode]').forEach(b=>b.addEventListener('click',()=>{mode=b.dataset.mode;pinyin.value='';filter='all';$$('[data-mode]').forEach(x=>x.setAttribute('aria-pressed',String(x===b)));const code=mode==='full'?'nihao':'nihc';pinyin.placeholder=code;$('#example').textContent=`填入示例 ${code}`;renderCandidates();say(`已切换${mode==='full'?'全拼':'小鹤双拼'}固定样例`);}));
  $('#example').addEventListener('click',()=>{pinyin.value=mode==='full'?'nihao':'nihc';filter='all';renderCandidates();say('点击候选「你好」，或在编码框按空格。');});
  $('#expand').addEventListener('click',()=>{const expanded=$('#expand').getAttribute('aria-expanded')!=='true';$('#expand').setAttribute('aria-expanded',String(expanded));$('#expand').setAttribute('aria-label',expanded?'收起候选筛选':'展开候选筛选');$('#candidate-drawer').hidden=!expanded;$('#expand').textContent=expanded?'⌃':'⌄';});
  $$('[data-filter]').forEach(b=>b.addEventListener('click',()=>{filter=b.dataset.filter;renderCandidates();say(`固定候选筛选：${b.textContent}，未提交文本。`);}));
  const tabs=$$('[data-tab]');
  function activateTab(button,focus=false){tabs.forEach(b=>{const active=b===button;b.setAttribute('aria-selected',String(active));b.tabIndex=active?0:-1;$(`#panel-${b.dataset.tab}`).hidden=!active;});if(focus)button.focus();}
  tabs.forEach((b,i)=>{b.addEventListener('click',()=>activateTab(b));b.addEventListener('keydown',e=>{let next;if(e.key==='ArrowRight')next=(i+1)%tabs.length;if(e.key==='ArrowLeft')next=(i+tabs.length-1)%tabs.length;if(e.key==='Home')next=0;if(e.key==='End')next=tabs.length-1;if(next!==undefined){e.preventDefault();activateTab(tabs[next],true);}});});
  $$('[data-tool]').forEach(b=>b.addEventListener('click',()=>{$$('[data-tool]').forEach(x=>x.setAttribute('aria-pressed',String(x===b)));$('#emoji-tool').hidden=b.dataset.tool!=='emoji';$('#clipboard-tool').hidden=b.dataset.tool!=='clipboard';}));
  function finishComposition(){if(pinyin.value){insert(candidates()[0]?.text || (decoded()==='nihao'?'ni hao':decoded()));pinyin.value='';renderCandidates();}}
  $$('.emoji-list button').forEach(b=>b.addEventListener('click',()=>{finishComposition();insert(b.textContent);}));
  function renderClips(){const disabled=$('#password-demo').checked;$('#save-clip').disabled=disabled;$('#clear-clips').disabled=disabled;const list=$('#clips');list.replaceChildren();if(!clips.length||disabled){list.textContent=disabled?'模拟密码字段：剪贴板已禁用。':'还没有记录。先在上方演示文本区写一点内容。';return;}clips.forEach(text=>{const b=document.createElement('button');b.textContent=text;b.setAttribute('aria-label',`插入会话文本：${text}`);b.addEventListener('click',()=>{if($('#password-demo').checked)return;finishComposition();insert(text);});list.append(b);});}
  $('#password-demo').addEventListener('change',renderClips);
  $('#save-clip').addEventListener('click',()=>{if($('#password-demo').checked)return;const text=output.value.trim();if(!text){say('先在演示文本区写一点内容。');return;}clips=[text,...clips.filter(c=>c!==text)].slice(0,5);renderClips();say('已存入此页面内存，最多五条；刷新即清除。');});
  $('#clear-clips').addEventListener('click',()=>{if($('#password-demo').checked)return;clips=[];renderClips();say('会话记录已清空。');});
  function renderLayout(){const value=heights[orientation];$('#height').value=value;$('#height-value').textContent=`${value}%`;$('#orientation-note').textContent=`${orientation==='portrait'?'竖屏':'横屏'} · ${value}% · 独立配置`;const grid=$('#layout-keys');grid.style.height=`${60+(value-20)*2}px`;grid.replaceChildren();[...'qwertyuiopasdfghjklzxcvbnm'].forEach((c,i)=>{const key=document.createElement('span');key.className='mini-key';key.textContent=i===0?($('#key-text').value||'q'):c;if(i===0){const hint=document.createElement('small');hint.textContent=$('#key-hint').value;key.append(hint);}grid.append(key);});}
  $$('[data-orientation]').forEach(b=>b.addEventListener('click',()=>{orientation=b.dataset.orientation;$$('[data-orientation]').forEach(x=>x.setAttribute('aria-pressed',String(x===b)));renderLayout();}));
  $('#height').addEventListener('input',()=>{heights[orientation]=Number($('#height').value);renderLayout();});
  ['#key-text','#key-hint'].forEach(s=>$(s).addEventListener('input',renderLayout));
  $('#key-text').addEventListener('change',()=>{if(!$('#key-text').value.trim()){ $('#key-text').value='q';renderLayout();say('主文字不能为空，已恢复 q。'); }});
  $('#reset').addEventListener('click',()=>{output.value='';pinyin.value='';filter='all';clips=[];$('#password-demo').checked=false;heights.portrait=34;heights.landscape=49;orientation='portrait';$('#key-text').value='q';$('#key-hint').value='1';$$('[data-orientation]').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.orientation==='portrait')));$$('[data-mode]')[0].click();$$('[data-tool]')[0].click();if($('#expand').getAttribute('aria-expanded')==='true')$('#expand').click();activateTab(tabs[0]);renderLayout();renderClips();say('演示已重置，页面会话记录已清空。');});
  renderCandidates();renderClips();renderLayout();
})();
