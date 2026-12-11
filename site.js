/* MetroLoop preview page. Plain script, no libraries. */
(() => {
  const $ = (s, e = document) => e.querySelector(s);
  const $$ = (s, e = document) => [...e.querySelectorAll(s)];
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');

  /* Every made-up artist, with the main colour of their cover */
  const N = {
    a1: 'Pale Cartographer', a2: 'Tallow Kings', a3: 'Cinder Atlas', a4: 'Marlowe Static', a5: 'Dune Telegraph',
    a6: 'Saltglass', a7: 'Velvet Abacus', g1: 'Kestrel Bloom', g2: 'Sunday Foundry', g3: 'Moth Parade',
    g4: 'Fernhouse', g5: 'Lowfield Choir', g6: 'Brass Meridian'
  };
  const cover = k => `covers/${k}.svg`;

  /* Style A's cover shapes: a wavy cookie and a six-petal flower */
  const blob = (n, d) => {
    let p = '';
    for (let i = 0; i <= 120; i++) {
      const a = i / 120 * 2 * Math.PI, r = .5 - d + d * Math.cos(n * a);
      p += (i ? 'L' : 'M') + (.5 + r * Math.cos(a)).toFixed(4) + ' ' + (.5 + r * Math.sin(a)).toFixed(4);
    }
    return p + 'Z';
  };
  $('#fl').setAttribute('d', blob(6, .045));
  $('#ck').setAttribute('d', blob(11, .018));

  /* ------------------------------------------------------------ the phone */
  const phone = $('#phone');
  const frames = { a: $('#fa'), b: $('#fb') };
  const lastC = { a: '#5e6a7f', b: '#5e6a7f' };
  const sysDark = matchMedia('(prefers-color-scheme: dark)').matches;
  const state = { style: 'a', theme: sysDark ? 'dark' : 'light', mat: { a: 'frost', b: 'acr' }, shp: 'float', mst: 'names', csd: 'acr' };
  const THEME = { a: { light: 'soft', dark: 'dark', cover: 'cover' }, b: { light: 'light', dark: 'dark', cover: 'cover' } };
  const HELP = {
    a: 'Very large type, full-size pictures and shaped covers. The names of both styles are still open.',
    b: 'Grey walls, square panels with real shadows, one big fact on each. The names of both styles are still open.'
  };

  const post = (k, m) => { const w = frames[k].contentWindow; if (w && frames[k].dataset.ready) w.postMessage(m, '*'); };
  const set = (k, key, v) => post(k, { t: 'set', k: key, v });
  const sendAll = k => {
    set(k, k === 'a' ? 'th' : 'lgt', THEME[k][state.theme]);
    set(k, 'mat', state.mat[k]);
    set(k, 'shp', state.shp);
    if (k === 'b') { set(k, 'mst', state.mst); set(k, 'csd', state.csd); }
  };

  /* Fit the phone to the screen: whole on a desktop, with room around it on a phone so the page still scrolls */
  const size = () => {
    const narrow = innerWidth < 900;
    const hs = getComputedStyle($('.hero'));
    const w = narrow ? $('.hero').clientWidth - parseFloat(hs.paddingLeft) - parseFloat(hs.paddingRight) : 410;
    const h = narrow ? innerHeight * .8 : innerHeight - 64;
    const s = Math.max(.5, Math.min(1, w / 410, h / 838));
    phone.style.setProperty('--s', s);
    phone.style.width = 410 * s + 'px';
    phone.style.height = 838 * s + 'px';
    phone.style.borderRadius = 53 * s + 'px';
  };
  addEventListener('resize', size);
  size();

  const paintTheme = () => {
    document.documentElement.dataset.theme = state.theme;
    const meta = $('meta[name=theme-color]');
    meta.content = state.theme === 'light' ? '#c9cacb' : state.theme === 'dark' ? '#3a3b3f' : lastC[state.style];
  };
  const setC = c => document.documentElement.style.setProperty('--c', c);

  addEventListener('message', e => {
    const k = Object.keys(frames).find(x => frames[x].contentWindow === e.source);
    if (!k) return;
    const m = e.data || {};
    if (m.t === 'ready') { frames[k].dataset.ready = 1; sendAll(k); }
    else if (m.t === 'c') { lastC[k] = m.c; if (k === state.style) { setC(m.c); paintTheme(); } }
    else if (m.t === 'sound') { for (const o of Object.keys(frames)) if (o !== k) post(o, { t: 'stop' }); }
  });

  /* A sound never plays on in a phone you can't see */
  new IntersectionObserver(x => { if (!x[0].isIntersecting) for (const k in frames) post(k, { t: 'stop' }); }).observe(phone);

  const press = (group, v) => { for (const b of group.children) b.setAttribute('aria-pressed', b.dataset.v === v); };
  const pressKey = (key, v) => $$(`.seg[data-k=${key}]`).forEach(g => press(g, v));
  const mats = $('#mats');

  /* Changing the style changes the page's height. Keep the part the reader is looking at where it is. */
  const keepPlace = fn => {
    const y = innerHeight * .3;
    const spots = $$('.hero, #more .part, .credit');
    const el = spots.find(e => { const r = e.getBoundingClientRect(); return r.top <= y && r.bottom > y; });
    let frac = 0;
    if (el) { const r = el.getBoundingClientRect(); frac = (y - r.top) / Math.max(1, r.height); }
    fn();
    if (!el) return;
    const r = el.getBoundingClientRect();
    scrollBy({ top: r.top + frac * r.height - y, behavior: 'instant' });
  };

  const show = () => {
    const k = state.style;
    document.documentElement.dataset.style = k;
    for (const o in frames) {
      if (o !== k) { post(o, { t: 'stop' }); frames[o].hidden = true; }
    }
    const f = frames[k];
    if (!f.getAttribute('src')) f.src = f.dataset.src;
    f.hidden = false;
    $$('.only-a').forEach(e => e.hidden = k !== 'a');
    $$('.only-b').forEach(e => e.hidden = k !== 'b');
    $('#style-help').textContent = HELP[k];
    pressKey('mat', state.mat[k]);
    pressKey('style', k);
    mats.dataset.shape = state.shp;
    setC(lastC[k]);
    paintTheme();
  };


  document.addEventListener('click', e => {
    const b = e.target.closest('.seg[data-k] button');
    if (!b) return;
    const g = b.parentElement, key = g.dataset.k, v = b.dataset.v;
    pressKey(key, v);
    if (key === 'style') { if (v !== state.style) { state.style = v; keepPlace(() => { show(); mixAll(); }); } return; }
    if (key === 'theme') { state.theme = v; paintTheme(); for (const k in frames) set(k, k === 'a' ? 'th' : 'lgt', THEME[k][v]); return; }
    if (key === 'mat') { state.mat[state.style] = v; set(state.style, 'mat', v); return; }
    if (key === 'shp') { state.shp = v; mats.dataset.shape = v; for (const k in frames) set(k, 'shp', v); return; }
    state[key] = v; set('b', key, v);
  });
  pressKey('theme', state.theme);
  show();

  /* The floating style switch shows once the main one has scrolled out of sight above, and only then */
  const dock = $('#dock');
  const setDock = on => { dock.classList.toggle('on', on); dock.inert = !on; dock.setAttribute('aria-hidden', String(!on)); };
  /* Checked on scroll, not by an observer: a jump from far above to far below changes no visibility but still changes the answer */
  const mainStyle = $('.controls .seg[data-k=style]');
  let tick = 0;
  const checkDock = () => { tick = 0; setDock(mainStyle.getBoundingClientRect().bottom < 0); };
  const queueDock = () => { if (!tick) tick = requestAnimationFrame(checkDock); };
  addEventListener('scroll', queueDock, { passive: true });
  addEventListener('resize', queueDock);
  checkDock();

  /* ------------------------------------------------------------ Your Mix */
  const K = ['a1', 'a5', 'a6', 'a2', 'a4', 'a7', 'a3'];
  const SLOT = [[78, 18, 236], [12, 54, 92], [286, 0, 92], [12, 206, 102], [284, 206, 96]];
  const CLIP = ['url(#cookie)', 'circle(50%)', 'url(#flower)', 'url(#flower)', 'circle(50%)'];
  const BSLOT = [[0, 0, 236], [176, 26, 168], [250, 4, 138], [300, 58, 92]];
  let ord = K.slice(0, 5), ordB = [...K];
  const cl = $('#cluster'), box = $('#mixbox'), nlist = $('#nlist');
  cl.innerHTML = ord.map(a => `<button type="button" data-a="${a}"><img src="${cover(a)}" alt="" width="236" height="236"></button>`).join('');
  box.insertAdjacentHTML('afterbegin', K.map(a => `<button type="button" class="bc" data-a="${a}"><img src="${cover(a)}" alt="" width="236" height="236"></button>`).join(''));
  nlist.innerHTML = K.map(a => `<li><button type="button" data-n="${a}">${N[a]}</button></li>`).join('');
  const text = o => {
    $('#led').textContent = `Led by ${N[o[0]]}`;
    $('#ledsub').textContent = `One mix, with ${N[o[1]]}, ${N[o[2]]} and songs you haven't heard.`;
  };
  const mixA = () => {
    ord.forEach((a, i) => {
      const b = $(`[data-a=${a}]`, cl), [x, y, w] = SLOT[i];
      b.style.left = x / 392 * 100 + '%';
      b.style.top = y / 322 * 100 + '%';
      b.style.width = w / 392 * 100 + '%';
      b.style.zIndex = i ? 2 : 1;
      $('img', b).style.clipPath = CLIP[i];
      b.setAttribute('aria-label', i ? `Let ${N[a]} lead the mix` : `${N[a]} leads the mix. Tap to pass the lead on.`);
    });
  };
  const mixB = () => {
    const lead = ordB[0];
    for (const b of $$('.bc', box)) {
      const i = ordB.indexOf(b.dataset.a), s = BSLOT[Math.min(i, 3)];
      b.classList.toggle('off', i > 3);
      b.classList.toggle('deep', i === 3);
      b.classList.toggle('back', i === 2);
      b.style.left = s[0] / 392 * 100 + '%';
      b.style.top = s[1] / 300 * 100 + '%';
      b.style.width = s[2] / 392 * 100 + '%';
      b.style.zIndex = 4 - Math.min(i, 3);
      b.tabIndex = i > 3 ? -1 : 0;
      b.setAttribute('aria-label', i ? `Let ${N[b.dataset.a]} lead the mix` : `${N[lead]} leads the mix`);
      if (i > 3) b.setAttribute('aria-hidden', 'true'); else b.removeAttribute('aria-hidden');
    }
    nlist.style.setProperty('--i', K.indexOf(lead));
    $$('button', nlist).forEach(b => b.setAttribute('aria-current', String(b.dataset.n === lead)));
  };
  const mixAll = () => { text(state.style === 'a' ? ord : ordB); mixA(); mixB(); };
  cl.addEventListener('click', e => {
    const b = e.target.closest('button');
    if (!b) return;
    const a = b.dataset.a;
    ord = a === ord[0] ? [...ord.slice(1), a] : [a, ...ord.filter(x => x !== a)];
    mixAll();
  });
  const takeB = a => { if (a === ordB[0]) return; ordB = [a, ...ordB.filter(x => x !== a)]; mixAll(); };
  box.addEventListener('click', e => { const b = e.target.closest('.bc'); if (b) takeB(b.dataset.a); });
  nlist.addEventListener('click', e => { const b = e.target.closest('[data-n]'); if (b) takeB(b.dataset.n); });

  /* The play buttons open the player in the phone, on this song */
  const playIn = (a, title, sub) => {
    const f = state.style;
    if (!frames[f].dataset.ready) return;
    frames[f].contentWindow.postMessage({ t: 'play', a, title, sub }, '*');
    phone.scrollIntoView({ behavior: reduce.matches ? 'auto' : 'smooth', block: 'center' });
  };
  $('#plA').addEventListener('click', () => playIn(ord[0], 'Your Mix', `Led by ${N[ord[0]]}`));
  $('#plB').addEventListener('click', () => playIn(ordB[0], 'Your Mix', `Led by ${N[ordB[0]]}`));
  mixAll();

  /* ------------------------------------------------------------ Go somewhere new (silent) */
  const G = {
    a5: ['g3', 'a3', 'g5', 'a4', 'a1'], g3: ['g1', 'g6', 'a3', 'g4', 'a5'], g1: ['g4', 'g2', 'g5', 'a4', 'g3'],
    a3: ['g5', 'g3', 'g2', 'g6', 'a5'], g5: ['a7', 'g1', 'g4', 'a3', 'a5'], a4: ['g6', 'g1', 'g2', 'a6', 'a5'],
    a1: ['a6', 'a2', 'a7', 'g2', 'a5'], a6: ['a7', 'a2', 'g6', 'a4', 'a1'], a2: ['g2', 'a7', 'a6', 'g5', 'a1'],
    a7: ['a6', 'g5', 'a2', 'g4', 'a1'], g2: ['g6', 'g4', 'a2', 'g1', 'a3'], g4: ['g1', 'g2', 'a7', 'g5', 'g3'],
    g6: ['a4', 'g3', 'g2', 'a6', 'g4']
  };
  const MID = [196, 184], RING = [[196, 42], [328, 140], [290, 318], [102, 318], [64, 140]];
  const web = $('#web'), lines = $('.lines', web);
  lines.innerHTML = RING.map(p => `<line x1="${MID[0]}" y1="${MID[1]}" x2="${p[0]}" y2="${p[1]}"/>`).join('');
  let mid = 'a5';
  const pos = (e, [x, y]) => { e.style.left = x / 392 * 100 + '%'; e.style.top = y / 404 * 100 + '%'; };
  const drawWeb = () => {
    const want = { [mid]: MID };
    G[mid].forEach((n, i) => want[n] = RING[i]);
    for (const e of $$('.nd', web)) if (!want[e.dataset.n]) {
      e.style.opacity = 0; e.disabled = true; e.dataset.n = '';
      setTimeout(() => e.remove(), reduce.matches ? 0 : 320);
    }
    for (const n in want) {
      let e = $(`.nd[data-n="${n}"]`, web);
      if (!e) {
        e = document.createElement('button');
        e.type = 'button'; e.className = 'nd'; e.dataset.n = n;
        e.innerHTML = `<img src="${cover(n)}" alt="" width="124" height="124"><span>${N[n]}</span>`;
        pos(e, MID); e.style.opacity = 0; web.append(e); e.offsetWidth;
      }
      e.style.opacity = 1; pos(e, want[n]);
      e.classList.toggle('mid', n === mid);
      e.setAttribute('aria-label', n === mid ? `${N[n]}, in the middle` : `Move ${N[n]} to the middle`);
    }
    $('#webcap').textContent = `In the middle: ${N[mid]}`;
  };
  web.addEventListener('click', e => {
    const b = e.target.closest('.nd');
    if (!b || !b.dataset.n || b.dataset.n === mid) return;
    mid = b.dataset.n;
    drawWeb();
    $(`.nd[data-n="${mid}"]`, web).focus({ preventScroll: true });
  });
  drawWeb();

  /* ------------------------------------------------------------ How long have you got? */
  const FIT = {
    15: { a: 'g6', show: 'How Clocks Work', t: 'Clocks with one hand', left: 9, p: 78, fk: '#9a6f26' },
    30: { a: 'g5', show: 'The Late Shift', t: 'The long way round', left: 21, p: 62, fk: '#45468f' },
    60: { a: 'g5', show: 'The Late Shift', t: 'Two left turns', len: 84, fk: '#45468f' }
  };
  let fitNow = 30;
  const fit = m => {
    fitNow = m;
    const x = FIT[m];
    for (const b of $$('.mins button')) b.setAttribute('aria-pressed', b.dataset.m === String(m));
    $('.fit').style.setProperty('--fk', x.fk);
    $('#ep').innerHTML = `<div class="et"><span class="show">${x.show}</span><b>${x.t}</b>` +
      (x.left ? `<div class="bar"><i style="width:${x.p}%"></i></div><span class="left">${x.left} minutes left</span>`
              : `<span class="left">${x.len} minutes, not started</span>`) +
      `</div><img src="${cover(x.a)}" alt="" width="112" height="112">` +
      `<button type="button" class="plb" aria-label="Play ${x.t}"><svg aria-hidden="true"><use href="#i-play"/></svg></button>`;
  };
  $('.mins').addEventListener('click', e => { const b = e.target.closest('button'); if (b) fit(+b.dataset.m); });
  $('#ep').addEventListener('click', e => { if (e.target.closest('.plb')) { const x = FIT[fitNow]; playIn(x.a, x.t, x.show); } });
  fit(30);

  /* ------------------------------------------------------------ Where it stands: the four bar materials */
  const MATS = [['frost', 'Frosted'], ['acr', 'Acrylic'], ['wsh', 'Mica'], ['solid', 'Solid']];
  const ico = n => `<svg class="ic${n === 'ff' ? ' ff' : ''}" aria-hidden="true"><use href="#i-${n}"/></svg>`;
  mats.insertAdjacentHTML('beforeend', MATS.map(([c, n]) =>
    `<div class="mbar ${c}">${c === 'wsh' ? `<span class="wash"><img src="${cover('a1')}" alt="" width="40" height="40"></span>` : ''}` +
    `<span class="mname">${n}</span><div class="mini"><img src="${cover('a1')}" alt="" width="44" height="44">` +
    `<span class="mt"><b>Paper Lighthouse</b><small>Pale Cartographer</small></span>${ico('pause')}${ico('ff')}</div>` +
    `<div class="tabs"><span class="on">${ico('home')}</span><span>${ico('srch')}</span><span>${ico('lib')}</span><span>${ico('podc')}</span></div></div>`).join(''));
})();
