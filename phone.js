/* Shared by phone-a.html and phone-b.html. Runs after the phone's own script and uses its names
   (ph, web, now, cur, openPage, bk, from, song, I, SRC). Talks to the page around it by postMessage. */
(() => {
  const inFrame = parent !== window;
  const tell = m => { if (inFrame) parent.postMessage(m, '*'); };

  /* Every made-up song the demo can play, in queue order: [cover, title, artist] */
  const Q = [
    ['a1', 'Paper Lighthouse', 'Pale Cartographer'], ['a2', 'Lantern Street', 'Tallow Kings'],
    ['a3', 'Red Weather', 'Cinder Atlas'], ['a4', 'Signal Fade', 'Marlowe Static'],
    ['a5', 'Long Dry Summer', 'Dune Telegraph'], ['a6', 'Cold Swim', 'Saltglass'],
    ['a7', 'Counting Rooms', 'Velvet Abacus'], ['g1', 'Glass Weather', 'Kestrel Bloom'],
    ['g2', 'Kiln Season', 'Sunday Foundry'], ['g3', 'Porchlight', 'Moth Parade'],
    ['g4', 'Moss Telephone', 'Fernhouse'], ['g5', 'Quiet Engine Room', 'Lowfield Choir'],
    ['g6', 'Clockwork Noon', 'Brass Meridian']
  ];

  /* Next and previous move through the queue */
  const step = d => {
    if (web.on()) web.stop();
    const i = Math.max(0, Q.findIndex(x => x[0] === cur[0]));
    now(...Q[(i + d + Q.length) % Q.length]);
  };
  document.querySelectorAll('#bar [aria-label=Next], #full [aria-label=Next]').forEach(b =>
    b.addEventListener('click', e => { e.stopPropagation(); step(1); }));
  document.querySelectorAll('#full [aria-label=Previous]').forEach(b =>
    b.addEventListener('click', e => { e.stopPropagation(); step(-1); }));

  /* Shuffle, like and repeat under the player switch on and off */
  const row = document.querySelector('#full .ct[style*="space-around"]');
  if (row) {
    const use = n => `<svg aria-hidden=true style="width:25px;height:25px;fill:#fff"><use href="#${n}"/></svg>`;
    row.innerHTML = `<button class="tg sq" aria-pressed=false aria-label=Shuffle>${use('shuf')}</button>` +
      `<button class="tg lk sq" aria-pressed=false aria-label="Like this song">${use('heart')}</button>` +
      `<button class="tg sq" aria-pressed=false aria-label=Repeat>${use('rep')}</button>`;
    row.style.opacity = 1;
    row.onclick = e => { const b = e.target.closest('.tg'); if (b) b.setAttribute('aria-pressed', b.getAttribute('aria-pressed') !== 'true'); };
  }

  /* Liked music opens a list of songs */
  ph.addEventListener('click', e => {
    if (!e.target.closest('.liked,.heartb,.pill:not([data-saved])')) return;
    openPage('#8a3048', `${bk(from())}<div class=pgh><div><b>Liked music</b><span>${Q.length} songs</span></div></div>` +
      Q.map(([a, t, u]) => song(a, t, u)).join(''));
  });

  /* Only one sound at a time across the page: say when a sample or song starts */
  const resume = AudioContext.prototype.resume;
  AudioContext.prototype.resume = function () { tell({ t: 'sound' }); return resume.call(this); };

  /* The page sets choices by name, the same way a tap on the old side panel did */
  addEventListener('message', e => {
    if (e.source !== parent) return;
    const m = e.data || {};
    if (m.t === 'set') {
      const b = document.querySelector(`#${m.k} [data-v="${m.v}"]`);
      if (b) b.click();
    } else if (m.t === 'stop') {
      if (web.on()) web.stop();
    } else if (m.t === 'play') {
      /* The page's play button opens the player on that song */
      if (web.on()) web.stop();
      now(m.a, m.title, m.sub);
      open(true);
    }
  });

  /* Tell the page which cover leads, so it can take its colour */
  let last = '';
  const send = () => {
    const c = ph.style.getPropertyValue('--c').trim();
    if (c && c !== last) { last = c; tell({ t: 'c', c }); }
  };
  new MutationObserver(send).observe(ph, { attributes: true, attributeFilter: ['style'] });
  send();
  tell({ t: 'ready' });
})();
