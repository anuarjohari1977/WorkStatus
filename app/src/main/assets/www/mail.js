/* Status Kerja — Tab EMEL, balasan (taip / suara + Claude), hantar SMTP dengan footer FHSB,
 * arahan suara ("EMAIL", "MEETING", "REPLY EMAIL …", "SEND EMAIL") dan simpanan data emel ke Box.
 * Dimuat SEBELUM app.js: hanya pengisytiharan fungsi & keadaan di sini; guna fungsi app.js semasa dipanggil.
 */
'use strict';

let MAILS = [], MAILS_T = 0, MLIMIT = 150, MAIL_BODY = {}, MGROUP = 'Semua', MQUERY = '', MAIL_OPEN = null, COMPOSER = null, VOICE_TARGET = null, SEND_TIMER = null;
const DEFAULT_MAILBOX = 'https://box.fhsbatwork.com.my/s/HiXY77DpDdANeke';
const MAIL_FILE = 'statuskerja_emel.csv.gz';

/* ---------- data ---------- */
function loadMails(force) {
  // indeks emel boleh mencecah ribuan rekod: muat semula hanya bila perlu
  if (!force && MAILS_T && Date.now() - MAILS_T < 4000) return;
  MAILS_T = Date.now();
  try {
    if (N && N.mailList) MAILS = JSON.parse(N.mailList());
    else MAILS = JSON.parse(localStorage.getItem('sk_mock_mails') || '[]');
  } catch (e) { MAILS = []; }
  MAILS.sort((a, b) => (b.ts || 0) - (a.ts || 0));
  // pangkalan data emel masih dimuat di latar belakang: cuba lagi sebentar lagi
  if (N && N.mailReady && !N.mailReady()) { MAILS_T = 0; clearTimeout(loadMails.t); loadMails.t = setTimeout(() => { if (N.mailReady()) { loadMails(true); if (TAB === 'emel' && !MAIL_OPEN && !COMPOSER) render(); } else loadMails(true); }, 1500); }
}
function mailGroups() {
  try {
    if (N && N.mailGroups) return JSON.parse(N.mailGroups()).map(g => g.name);
  } catch (e) { }
  try { const g = JSON.parse(P.get('mail_groups') || '[]'); if (g.length) return g.map(x => x.name); } catch (e) { }
  return ['KPM', 'JPS-IFOS 2', 'FHSB.COM.MY', 'Bank', 'HP', 'Canon', 'Lain-lain'];
}
function mailFull(id) {
  // kandungan emel berada dalam Box; MAIL_BODY = salinan yang telah diambil (memori sahaja)
  if (N && N.mailGet) { try { const m = JSON.parse(N.mailGet(id)); const b = MAIL_BODY[id]; if (b && !m.html) { m.html = b.html; m.text = b.text; } return m; } catch (e) { return {}; } }
  const m = MAILS.find(x => x.id === id) || {};
  return { ...m, html: localStorage.getItem('sk_mock_html_' + id) || '', text: m.snippet || '' };
}
function mailSet(id, field, value) {
  const m = MAILS.find(x => x.id === id); if (m) m[field] = value;
  if (N && N.mailSet) N.mailSet(id, field, typeof value === 'boolean' ? String(value) : String(value));
  else localStorage.setItem('sk_mock_mails', JSON.stringify(MAILS));
}
const senderName = m => { const n = String(m.fromName || ''); return !n || n.startsWith('<') ? (m.fromEmail || String(m.from || '').replace(/[<>]/g, '')) : n; };
const myEmail = () => (P.get('imap_user') || '').trim().toLowerCase();
function sentList() { try { return JSON.parse(P.get('mail_sent') || '[]'); } catch (e) { return []; } }
function mailWhen(ts) {
  const d = new Date(ts || 0), t = new Date();
  if (d.toDateString() === t.toDateString()) return hm(ts);
  const y = new Date(t); y.setDate(t.getDate() - 1);
  if (d.toDateString() === y.toDateString()) return 'Semalam';
  return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}`;
}
const GROUP_COLORS = ['#00E5FF', '#FFB020', '#FF2E88', '#22E39B', '#9B7BFF', '#5EA8FF', '#FF7A45'];
function groupColor(g) { const i = mailGroups().indexOf(g); return i < 0 ? '#8FA3BF' : GROUP_COLORS[i % GROUP_COLORS.length]; }

/* ---------- paparan tab EMEL ---------- */
function vEmel() {
  loadMails();
  const groups = mailGroups();
  const q = MQUERY.toLowerCase();
  const inQ = m => !q || [m.from, m.subject, m.snippet, m.to, m.folder, (m.att || []).join(' ')].some(x => String(x || '').toLowerCase().includes(q));
  const counts = {}; groups.forEach(g => counts[g] = { n: 0, u: 0 });
  MAILS.forEach(m => { const g = m.group || groups[groups.length - 1]; if (!counts[g]) counts[g] = { n: 0, u: 0 }; counts[g].n++; if (!m.read) counts[g].u++; });
  const list = MAILS.filter(m => (MGROUP === 'Semua' || (m.group || groups[groups.length - 1]) === MGROUP) && inQ(m));
  const unread = MAILS.filter(m => !m.read).length;
  const chip = (g, n, u) => `<button class="chip mchip ${MGROUP === g ? 'on' : ''}" data-mg="${esc(g)}" style="${g !== 'Semua' ? `--gc:${groupColor(g)}` : ''}">${esc(g)} <b>${n}</b>${u ? `<i>${u}</i>` : ''}</button>`;
  const cfgOk = !!P.get('imap_host');
  const days = +P.get('imap_days') || 180;
  const period = days % 30 === 0 && days >= 60 ? (days / 30) + ' bulan' : days + ' hari';
  return `
  <div class="search"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4"><circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5L21 21"/></svg>
    <input id="mq" placeholder="Cari emel, pengirim, subjek…" value="${esc(MQUERY)}"></div>
  <div class="chips">${chip('Semua', MAILS.length, unread)}${groups.map(g => chip(g, (counts[g] || {}).n || 0, (counts[g] || {}).u || 0)).join('')}</div>
  <div class="mailbar"><button class="btn" id="mScan">⟳ Imbas emel</button><button class="btn ghost" id="mNew">✉ Tulis baru</button>
    <button class="btn ghost" id="mRegroup">🏷 Kelaskan semula</button><span class="mprog" id="mProg">${N && N.getPref('scan_prog') ? 'Mengimbas ' + esc(N.getPref('scan_prog')) + '…' : ''}</span><span class="sp"></span><button class="btn ghost micbtn" id="mVoice">🎤 Arahan suara</button></div>
  <div class="mdays">Semua emel masuk dalam ${period} lepas · ${MAILS.length} emel · pangkalan data CSV dalam Box${+P.get('imap_last_scan') ? ' · imbasan terakhir ' + mailWhen(+P.get('imap_last_scan')) : ''}</div>
  ${!cfgOk ? `<div class="note warn">Tetapan emel (IMAP) belum diisi. Buka ⚙ Tetapan → EMEL (IMAP).</div>` : ''}
  <div class="mlist">${list.length ? list.slice(0, MLIMIT).map(m => `
    <div class="mrow ${m.read ? '' : 'unread'}" data-mail="${esc(m.id)}">
      <i class="mdot"></i>
      <div class="mb">
        <div class="mt1"><span class="mfrom">${esc(senderName(m))}</span><span class="mdate">${mailWhen(m.ts)}</span></div>
        <div class="msub">${m.replied ? '<span class="mrep">↩</span>' : ''}${m.ics ? '<span class="mics">📅</span>' : ''}${(m.att || []).length ? `<span class="matt">📎${m.att.length}</span>` : ''}${esc(m.subject || '(tiada subjek)')}</div>
        <div class="msnip">${esc(m.snippet || '')}</div>
      </div>
      <span class="mgrp" style="--gc:${groupColor(m.group)}">${esc(m.group || '…')}</span>
    </div>`).join('') + (list.length > MLIMIT ? `<button class="btn ghost mmore" id="mMore">Tunjuk lagi (${list.length - MLIMIT} emel lagi)</button>` : '') : `<div class="empty">${MAILS.length ? 'Tiada emel dalam kumpulan ini.' : 'Belum ada emel. Tekan ⟳ Imbas emel.'}</div>`}</div>
  ${sentList().length ? `<div class="subhead" style="margin-top:20px">DIHANTAR DARI APP [${sentList().length}]</div>
    <div class="mlist">${sentList().slice(0, 15).map(s => `<div class="mrow read sentrow"><i class="mdot"></i><div class="mb"><div class="mt1"><span class="mfrom">Kepada: ${esc(s.to)}</span><span class="mdate">${mailWhen(s.ts)}</span></div><div class="msub">${esc(s.subject)}</div><div class="msnip">${esc((s.body || '').slice(0, 160))}</div></div></div>`).join('')}</div>` : ''}`;
}
function bindEmel() {
  const v = $('#view');
  v.querySelectorAll('[data-mg]').forEach(b => b.onclick = () => { MGROUP = b.dataset.mg; MLIMIT = 150; render(); });
  const more = $('#mMore'); if (more) more.onclick = () => { MLIMIT += 300; render(); };
  v.querySelectorAll('[data-mail]').forEach(r => r.onclick = () => openMail(r.dataset.mail));
  const q = $('#mq'); if (q) q.oninput = () => { MQUERY = q.value; const pos = q.selectionStart; render(); const nq = $('#mq'); nq.focus(); nq.setSelectionRange(pos, pos); };
  const s = $('#mScan'); if (s) s.onclick = async () => { s.disabled = true; s.textContent = 'Mengimbas…'; await scanEmail(true); loadMails(true); render(); syncMailBox(); };
  const n = $('#mNew'); if (n) n.onclick = () => openComposer(null, 'new');
  const g = $('#mRegroup'); if (g) g.onclick = async () => { toast('Claude sedang mengelaskan semua emel…'); const r = await nAsync('mailClassify', true); toast(r.ok ? `${r.count} emel dikelaskan` : 'Gagal mengelaskan'); loadMails(true); render(); syncMailBox(); };
  const mv = $('#mVoice'); if (mv) mv.onclick = () => startVoice(null);
}

/* ---------- baca emel + balas ---------- */
function openMail(id, mode) {
  const m = mailFull(id); if (!m.id) return;
  MAIL_OPEN = id;
  if (!m.read) { mailSet(id, 'read', true); }
  const groups = mailGroups();
  openSheet('EMEL', `<div class="mgrid">
    <div class="mleft">
      <div class="mhead"><div class="msj">${esc(m.subject || '(tiada subjek)')}</div>
        <div class="mmeta"><b>${esc(senderName(m))}</b> &lt;${esc(m.fromEmail || '')}&gt;<br>Kepada: ${esc(m.to || '')}${m.cc ? '<br>Sk: ' + esc(m.cc) : ''}<br>${esc(m.date || '')}${m.folder && m.folder !== 'INBOX' ? ` · 📁 ${esc(m.folder.replace(/^INBOX[./]/, ''))}` : ''}</div>
        ${(m.att || []).length ? `<div class="matts">${m.att.map((a, i) => { const [n, t, sz] = String(a).split('|'); const kb = Math.max(1, Math.round((+sz || 0) / 1024)); const saved = attSaved(m)[i]; return `<button type="button" class="attchip" data-att="${i}" title="Buka lampiran">📎 ${esc(n)} <small>${kb >= 1024 ? (kb / 1024).toFixed(1) + ' MB' : kb + ' KB'}</small>${saved ? '<b class="attok">✓ Box</b>' : ''}</button>`; }).join('')}</div>` : ''}
        <div class="mtools"><select id="mo_grp">${groups.map(g => `<option ${g === m.group ? 'selected' : ''}>${esc(g)}</option>`).join('')}</select>
          <button type="button" class="btn danger" id="mo_scam" title="Padam kekal emel ini dari pelayan">🛡 Scam — padam kekal</button>
</div></div>
      <div class="epbody mframe" id="mo_body"></div>
    </div>
    <div class="eprev" id="mo_comp"></div>
  </div>`, (sh, close) => {
    const body = sh.querySelector('#mo_body');
    const show = html => {
      body.innerHTML = '';
      const fr = document.createElement('iframe');
      fr.setAttribute('sandbox', 'allow-same-origin allow-popups allow-popups-to-escape-sandbox');
      fr.className = 'pvframe'; fr.srcdoc = html;
      fr.onload = () => { try { fr.style.height = Math.max(400, fr.contentDocument.documentElement.scrollHeight + 4) + 'px'; } catch (e) { } };
      body.appendChild(fr);
    };
    if (m.html) show(m.html);
    else if (N && N.mailFetch) {
      body.innerHTML = `<div class="mload">☁ Memuat emel dari Box…</div><pre class="mplain">${esc(m.snippet || '')}</pre>`;
      nAsync('mailFetch', m.id).then(r => {
        if (r.ok && r.html) { MAIL_BODY = { [m.id]: { html: r.html, text: r.text } }; m.html = r.html; m.text = r.text; if (document.body.contains(body)) show(r.html); }
        else if (document.body.contains(body)) body.querySelector('.mload').textContent = '⚠ Tidak dapat memuat emel dari Box' + (r.err ? ' (' + r.err + ')' : '') + ' — semak sambungan internet.';
      });
    } else body.innerHTML = `<pre class="mplain">${esc(m.text || m.snippet || '')}</pre>`;
    sh.querySelector('#mo_scam').onclick = () => confirmScamDelete(m, () => { const bg = sh.closest('.sheetbg'); if (bg) bg.remove(); });
    sh.querySelector('#mo_grp').onchange = e => { mailSet(m.id, 'group', e.target.value); mailSet(m.id, 'manualGroup', true); toast('Dipindah ke ' + e.target.value); render(); syncMailBox(); };
    const comp = sh.querySelector('#mo_comp');
    mountComposer(comp, m, mode || 'reply');
    sh.querySelectorAll('[data-att]').forEach(b => b.onclick = () => openAttachment(comp, m, +b.dataset.att, sh));
    const obs = new MutationObserver(() => { if (!document.body.contains(sh)) { MAIL_OPEN = null; COMPOSER = null; obs.disconnect(); render(); } });
    obs.observe(document.getElementById('sheets'), { childList: true });
  }, 'wide');
}
/* ---------- lampiran: buka & lihat sahaja; pilih Simpan di Box atau Padam ---------- */
function toggleAttZoom(el) {
  if (!el || el.querySelector('.mload:only-child')) return;
  const scroller = el.closest('.sheet') || document.scrollingElement;
  if (!el.classList.contains('zoom')) {
    // ingat kedudukan asal (skrol helaian + skrol dalam lampiran relatif)
    el._back = { sheet: scroller ? scroller.scrollTop : 0, pane: el.getBoundingClientRect().top };
    const ph = document.createElement('div'); ph.className = 'avph'; ph.style.height = el.offsetHeight + 'px';
    el.parentNode.insertBefore(ph, el); el._ph = ph;
    el.classList.add('zoom'); document.body.appendChild(el);
    el.insertAdjacentHTML('afterbegin', '<div class="avzhint">⤡ Ketik untuk kembali ke saiz asal</div>');
    // tunjuk bahagian yang sedang dilihat
    const off = Math.max(0, -el._back.pane);
    el.scrollTop = off * (el.scrollHeight / Math.max(1, el._ph.offsetHeight));
  } else {
    el.classList.remove('zoom');
    const h = el.querySelector('.avzhint'); if (h) h.remove();
    if (el._ph && el._ph.parentNode) { el._ph.parentNode.insertBefore(el, el._ph); el._ph.remove(); }
    el.scrollTop = 0;
    if (scroller && el._back) scroller.scrollTop = el._back.sheet;
  }
}
/* tutup paparan penuh (cth. emel ditutup ketika lampiran sedang dibesarkan) */
function closeAttZoom() { document.querySelectorAll('body > .avbody.zoom').forEach(el => { if (el._ph && el._ph.isConnected) toggleAttZoom(el); else el.remove(); }); }
/* Muatkan dokumen (Word/Excel/PowerPoint/HTML) ke lebar penuh panel atau skrin: tiada bahagian terpotong */
function fitAttFrame(fr) {
  try {
    const d = fr.contentDocument; if (!d || !d.body) return;
    d.body.style.zoom = 1;
    d.body.style.margin = fr.closest('.zoom') ? '18px 22px' : '14px';
    const cw = fr.clientWidth || fr.parentNode.clientWidth, sw = d.documentElement.scrollWidth;
    const z = sw > cw + 2 ? Math.max(0.35, cw / sw) : 1;
    d.body.style.zoom = z;
    fr.style.height = Math.max(fr.closest('.zoom') ? window.innerHeight - 80 : 500, Math.ceil(d.documentElement.scrollHeight) + 12) + 'px';
  } catch (e) { }
}
function attSaved(m) { try { return JSON.parse(m.attBox || '{}') || {}; } catch (e) { return {}; } }
function openAttachment(comp, m, idx, sheet) {
  const [name, type, sz] = String((m.att || [])[idx] || '').split('|');
  // ingat draf balasan supaya tidak hilang
  const back = COMPOSER ? { mode: COMPOSER.mode, ins: COMPOSER.$c('#c_ins').value, body: COMPOSER.$c('#c_body').value } : { mode: 'reply' };
  COMPOSER = null;
  sheet.querySelectorAll('[data-att]').forEach(b => b.classList.toggle('on', +b.dataset.att === idx));
  const kb = Math.max(1, Math.round((+sz || 0) / 1024));
  comp.innerHTML = `<div class="attview">
    <div class="ephead"><span class="updtab on">📎 LAMPIRAN</span><span class="sp"></span><button type="button" class="btn ghost" id="av_back">↩ Kembali ke balasan</button></div>
    <div class="avhead"><div class="avname">${esc(name || 'lampiran')}</div><div class="avmeta">${esc(type || '')} · ${kb >= 1024 ? (kb / 1024).toFixed(1) + ' MB' : kb + ' KB'}${attSaved(m)[idx] ? ' · <b class="attok">✓ telah disimpan di Box</b>' : ''}</div>
      <div class="avnote">Lampiran hanya dibuka untuk dilihat — <b>tidak disimpan</b> dalam tablet atau Box melainkan anda pilih Simpan.</div>
      <div class="avbtns"><button type="button" class="btn" id="av_save">☁ Simpan di Box</button><button type="button" class="btn danger" id="av_del">🗑 Padam</button></div>
      <div class="status-err" id="av_err"></div></div>
    <div class="avbody" id="av_body"><div class="mload">⏳ Membuka lampiran dari pelayan emel…</div></div></div>`;
  const $a = s => comp.querySelector(s);
  const close = msg => {
    closeAttZoom();
    if (N && N.attDiscard) N.attDiscard();
    sheet.querySelectorAll('[data-att]').forEach(b => b.classList.remove('on'));
    if (document.body.contains(comp)) mountComposer(comp, m, back.mode || 'reply', back);
    if (msg) toast(msg);
  };
  $a('#av_back').onclick = () => close();
  $a('#av_del').onclick = () => close('🗑 Lampiran dipadam dari paparan — tiada apa disimpan');
  $a('#av_save').onclick = async () => {
    const b = $a('#av_save'); b.disabled = true; b.textContent = 'Menyimpan…';
    const r = await nAsync('attSave');
    b.disabled = false; b.textContent = '☁ Simpan di Box';
    if (!r.ok) { $a('#av_err').textContent = 'Gagal simpan: ' + (r.error || ''); return; }
    const sv = attSaved(m); sv[idx] = r.file; m.attBox = JSON.stringify(sv); MAILS_T = 0;
    const chip = sheet.querySelector(`[data-att="${idx}"]`); if (chip && !chip.querySelector('.attok')) chip.insertAdjacentHTML('beforeend', '<b class="attok">✓ Box</b>');
    $a('.avmeta').insertAdjacentHTML('beforeend', ' · <b class="attok">✓ telah disimpan di Box</b>');
    toast('☁ Disimpan di Box: ' + r.file, 4000); syncMailBox();
  };
  // ketik paparan lampiran = skrin penuh; ketik sekali lagi = kembali ke kedudukan & saiz asal
  $a('#av_body').addEventListener('click', ev => { if (!ev.target.closest('a,button')) toggleAttZoom(ev.currentTarget); });
  if (!N || !N.attOpen) { $a('#av_body').innerHTML = '<div class="empty">Paparan lampiran hanya dalam app Android.</div>'; return; }
  nAsync('attOpen', m.id, idx).then(async r => {
    const body = $a('#av_body'); if (!body) return;
    if (!r.ok) { body.innerHTML = `<div class="empty">⚠ Tidak dapat membuka lampiran: ${esc(r.error || '')}</div>`; return; }
    if (r.kind === 'image') body.innerHTML = `<img class="avimg" src="${r.data}" alt="${esc(r.name)}">`;
    else if (r.kind === 'text') body.innerHTML = `<pre class="avtext">${esc(r.text)}</pre>`;
    else if (r.kind === 'html' || r.kind === 'htmldoc') {
      const fr = document.createElement('iframe');
      fr.setAttribute('sandbox', 'allow-same-origin'); fr.className = 'pvframe avframe';
      fr.srcdoc = r.kind === 'htmldoc' ? r.html : `<!DOCTYPE html><html><head><meta charset="utf-8"><style>body{font-family:Roboto,Arial,sans-serif;font-size:14px;color:#202124;margin:14px;line-height:1.5}table{border-collapse:collapse;margin:8px 0;max-width:none}td{border:1px solid #d0d5dd;padding:4px 8px;vertical-align:top;white-space:pre-wrap;overflow-wrap:break-word;min-width:60px;max-width:420px}.tw{overflow:visible}h3{margin:16px 0 6px;font-size:15px}.slide{border:1px solid #d0d5dd;border-radius:8px;padding:10px 14px;margin:0 0 12px}.sn{font-size:12px;color:#667085;margin-bottom:4px}</style></head><body>${r.html}</body></html>`;
      fr.onload = () => {
        fitAttFrame(fr);
        // ketikan di dalam dokumen juga membesar / mengecilkan paparan
        try { fr.contentDocument.addEventListener('click', ev => { if (!ev.target.closest('a')) toggleAttZoom(body); }); } catch (e) { }
      };
      body.innerHTML = ''; body.appendChild(fr);
    } else if (r.kind === 'pdf') {
      body.innerHTML = `<div class="avpages"></div><div class="mload" id="av_pl">Halaman 0 / ${r.pages}</div>`;
      const wrap = body.querySelector('.avpages'), w = Math.round(Math.min(1600, (body.clientWidth || 700) * (window.devicePixelRatio || 1.5)));
      for (let p = 0; p < r.pages; p++) {
        if (!document.body.contains(body)) return; // ditutup
        const pg = await nAsync('attPage', p, w);
        if (!document.body.contains(body) || !pg.data) break;
        wrap.insertAdjacentHTML('beforeend', `<img class="avpage" src="${pg.data}" alt="Halaman ${p + 1}">`);
        const pl = body.querySelector('#av_pl'); if (pl) pl.textContent = p + 1 < r.pages ? `Halaman ${p + 1} / ${r.pages}…` : `${r.pages} halaman`;
      }
    } else body.innerHTML = `<div class="empty">Pratonton tidak tersedia untuk jenis fail ini (${esc(r.type || r.name)}).<br>Anda boleh <b>Simpan di Box</b> untuk dibuka di komputer, atau <b>Padam</b>.</div>`;
  });
  // tutup emel = lampiran dibuang dari memori
  const obs = new MutationObserver(() => { if (!document.body.contains(sheet)) { closeAttZoom(); if (N && N.attDiscard) N.attDiscard(); obs.disconnect(); } });
  obs.observe(document.getElementById('sheets'), { childList: true });
}
function openComposer(m, mode) {
  openSheet(mode === 'new' ? 'EMEL BARU' : 'BALAS EMEL', `<div class="eprev solo" id="nc_comp"></div>`, (sh) => {
    mountComposer(sh.querySelector('#nc_comp'), m, mode);
    const obs = new MutationObserver(() => { if (!document.body.contains(sh)) { COMPOSER = null; obs.disconnect(); } });
    obs.observe(document.getElementById('sheets'), { childList: true });
  });
}
function addrList(s) { return String(s || '').split(/[,;]/).map(x => x.trim()).filter(Boolean); }
/* Alamat emel sahaja (selamat walaupun nama mengandungi koma), huruf kecil, tanpa ulangan */
function emailsIn(s) { return [...new Set((String(s || '').match(/[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g) || []).map(x => x.toLowerCase()))]; }
/* Penerima mengikut mod:
 *   reply = Kepada: pengirim sahaja
 *   all   = Kepada: pengirim · Sk: semua penerima lain (Kepada + Sk asal, kecuali anda)
 *   fwd   = Kepada: kosong (anda isi penerima baru) */
function replyAddrs(m, mode) {
  const me = myEmail();
  if (!m || mode === 'fwd' || mode === 'new') return { to: '', cc: '' };
  let sender = emailsIn(m.replyTo)[0] || emailsIn(m.fromEmail || m.from)[0] || '';
  const orig = emailsIn(m.to).concat(emailsIn(m.cc));
  let to = [sender];
  // emel yang anda sendiri hantar: balas kepada penerima asalnya
  if (me && sender === me) to = emailsIn(m.to).filter(a => a !== me).slice(0, mode === 'all' ? 99 : 1);
  if (!to.length || !to[0]) to = emailsIn(m.to).filter(a => a !== me).slice(0, 1);
  const cc = mode === 'all' ? orig.filter(a => a !== me && !to.includes(a) && a !== sender) : [];
  return { to: to.filter(Boolean).join(', '), cc: cc.join(', ') };
}
function mountComposer(box, m, mode, keep) {
  let subject = '';
  const { to, cc } = replyAddrs(m, mode);
  if (m && mode !== 'new') {
    const sub = m.subject || '';
    if (mode === 'fwd') subject = /^fwd?:/i.test(sub) ? sub : 'Fwd: ' + sub;
    else subject = /^re:/i.test(sub) ? sub : 'Re: ' + sub;
  }
  const tab = (k, label) => `<button type="button" class="updtab ${mode === k ? 'on' : ''}" data-cmode="${k}">${label}</button>`;
  const head = m && mode !== 'new'
    ? `<div class="ctabs">${tab('reply', '↩ BALAS')}${tab('all', '↩↩ BALAS SEMUA')}${tab('fwd', '↪ MAJUKAN')}</div>`
    : `<span class="updtab on">✉ EMEL BARU</span>`;
  const modeNote = mode === 'reply' ? 'Balas kepada pengirim sahaja'
    : mode === 'all' ? `Kepada pengirim · Sk kepada ${emailsIn(cc).length} penerima lain`
    : mode === 'fwd' ? 'Majukan kepada penerima baru — isi alamat emel di Kepada' : '';
  box.innerHTML = `
    <div class="ephead">${head}<span class="sp"></span><button type="button" class="btn ghost micbtn" id="c_voicecmd" title="Arahan suara">🎤</button></div>
    ${modeNote ? `<div class="cmodenote">${esc(modeNote)}</div>` : ''}
    <div class="cpane">
      <div class="fld"><label>Kepada</label><input id="c_to" value="${esc(to)}" placeholder="nama@contoh.com, …"></div>
      <div class="fld"><label>Sk (CC)</label><input id="c_cc" value="${esc(cc)}"></div>
      <div class="fld"><label>Subjek</label><input id="c_sub" value="${esc(subject)}"></div>
      <div class="aibox">
        <label>✨ Arahan untuk Claude <small>(taip atau tekan 🎤 dan sebut)</small></label>
        <div class="airow"><textarea id="c_ins" placeholder="cth: Balas sahkan kehadiran pada 7 Disember, minta senarai peserta dihantar sebelum Jumaat"></textarea>
          <button type="button" class="micround" id="c_insmic" title="Sebut arahan">🎤</button></div>
        <button type="button" class="btn aiwrite" id="c_gen">✨ Claude tulis ${mode === 'new' ? 'emel' : 'balasan'}</button>
      </div>
      <div class="fld"><label>Kandungan emel <small>(boleh diedit)</small></label>
        <div class="airow"><textarea id="c_body" class="cbody" placeholder="Tulis sendiri di sini, atau guna Claude di atas…"></textarea>
          <button type="button" class="micround" id="c_bodymic" title="Dikte terus ke kandungan">🎤</button></div></div>
      <div class="sigprev">${sigHtml()}</div>
      <label class="toggle"><input type="checkbox" id="c_footer" ${P.get('mail_footer') === '0' ? '' : 'checked'}> Sertakan banner FHSB di footer</label>
      <img class="footprev" id="c_footimg" src="footer_fhsb.jpg" alt="Footer FHSB">
      <div class="discprev">${DISC_HTML}</div>
      <div class="status-err" id="c_err"></div>
      <div class="sendrow"><span class="hint">Hantar hanya bila anda tekan butang atau sebut <b>"SEND EMAIL"</b>.</span><button type="button" class="btn sendbtn" id="c_send">📤 SEND EMAIL</button></div>
    </div>`;
  const $c = s => box.querySelector(s);
  $c('#c_footimg').style.display = $c('#c_footer').checked ? '' : 'none';
  $c('#c_footer').onchange = e => { P.set('mail_footer', e.target.checked ? '1' : '0'); $c('#c_footimg').style.display = e.target.checked ? '' : 'none'; };
  $c('#c_insmic').onclick = () => startVoice($c('#c_ins'), () => generate());
  $c('#c_bodymic').onclick = () => startVoice($c('#c_body'));
  $c('#c_voicecmd').onclick = () => startVoice(null);
  const generate = async () => {
    const ins = $c('#c_ins').value.trim();
    if (!ins && mode === 'new') { $c('#c_err').textContent = 'Tulis atau sebut arahan untuk Claude dahulu.'; return; }
    $c('#c_err').textContent = '';
    const btn = $c('#c_gen'); btn.disabled = true; btn.textContent = '✨ Claude sedang menulis…';
    const r = await nAsync('claude', composerSystem(), composerPrompt(m, mode, ins, $c('#c_to').value), 1400);
    btn.disabled = false; btn.textContent = `✨ Claude tulis ${mode === 'new' ? 'emel' : 'balasan'}`;
    if (!r.ok) { $c('#c_err').textContent = 'Claude: ' + r.error; return; }
    let txt = r.text.trim();
    const sm = /^SUBJEK:\s*(.+)\n+/i.exec(txt);
    if (sm) { if (!$c('#c_sub').value.trim() || mode === 'new') $c('#c_sub').value = sm[1].trim(); txt = txt.slice(sm[0].length); }
    $c('#c_body').value = txt.trim();
    toast('Draf siap — semak & edit, kemudian SEND EMAIL');
  };
  $c('#c_gen').onclick = generate;
  $c('#c_send').onclick = () => confirmSend();
  COMPOSER = { box, m, mode, generate, $c };
  // tukar mod tanpa hilang arahan / kandungan yang telah ditaip
  box.querySelectorAll('[data-cmode]').forEach(b => b.onclick = () => {
    if (b.dataset.cmode === mode) return;
    mountComposer(box, m, b.dataset.cmode, { ins: $c('#c_ins').value, body: $c('#c_body').value });
  });
  if (keep) { $c('#c_ins').value = keep.ins || ''; $c('#c_body').value = keep.body || ''; }
  if (mode === 'fwd' && keep) setTimeout(() => $c('#c_to').focus(), 50);
}
function composerSystem() {
  const name = P.get('mail_name') || '', title = P.get('mail_title') || '';
  return `Anda menulis emel kerja bagi pihak ${name || 'pengguna'}${title ? ' (' + title + ')' : ''} di Faradisse High Sdn Bhd (FHSB). ` +
    'Tulis dalam bahasa yang sama dengan emel asal (Bahasa Melayu formal atau English profesional) kecuali diarah lain. ' +
    'Balas HANYA kandungan emel (teks biasa, tanpa markdown, tanpa subjek kecuali diminta), mula dengan sapaan sesuai, ' +
    'akhiri dengan ayat penutup sahaja (cth. "Sekian, terima kasih." / "Thank you."). JANGAN tulis nama, jawatan, syarikat atau telefon — ' +
    'tandatangan penuh dan banner syarikat ditambah secara automatik. Jangan reka fakta, tarikh atau komitmen yang tidak diberi dalam arahan.';
}
function composerPrompt(m, mode, ins, to) {
  if (mode === 'new') return `Tulis EMEL BARU kepada: ${to || '(penerima)'}.\nBaris pertama: "SUBJEK: <subjek ringkas>", kemudian baris kosong, kemudian kandungan.\nARAHAN: ${ins}`;
  const full = mailFull(m.id);
  const txt = String(full.text || m.snippet || '').slice(0, 9000);
  return `${mode === 'fwd' ? 'Tulis nota ringkas untuk MAJUKAN emel ini' : 'Tulis BALASAN kepada emel di bawah'}.\n` +
    `ARAHAN SAYA: ${ins || '(tiada arahan khusus — balas dengan sopan dan sesuai berdasarkan kandungan)'}\n\n` +
    `--- EMEL ASAL ---\nDaripada: ${m.from}\nKepada: ${m.to}\nTarikh: ${m.date}\nSubjek: ${m.subject}\n\n${txt}`;
}
function confirmSend(viaVoice) {
  if (!COMPOSER) { toast('Tiada emel untuk dihantar'); return; }
  const { $c } = COMPOSER;
  const to = $c('#c_to').value.trim(), body = $c('#c_body').value.trim(), sub = $c('#c_sub').value.trim();
  if (!to) { $c('#c_err').textContent = 'Isi penerima (Kepada).'; return; }
  if (!body) { $c('#c_err').textContent = 'Kandungan emel kosong.'; return; }
  const el = document.createElement('div'); el.className = 'popbg';
  el.innerHTML = `<div class="popcard sendc"><div class="bellic">📤</div><h3>Hantar emel?</h3>
    <div class="mt">${esc(sub || '(tiada subjek)')}</div><p>Kepada: ${esc(to)}${$c('#c_cc').value.trim() ? '<br>Sk: ' + esc($c('#c_cc').value.trim()) : ''}</p>
    ${viaVoice ? '<div class="cd">Dihantar dalam <b id="cdn">5</b> saat…</div>' : ''}
    <button class="go">Hantar sekarang</button><div class="sub2"><button data-a="no">Batal</button></div></div>`;
  $('#popups').appendChild(el);
  const go = () => { clearInterval(SEND_TIMER); el.remove(); doSend(); };
  el.querySelector('.go').onclick = go;
  el.querySelector('[data-a=no]').onclick = () => { clearInterval(SEND_TIMER); el.remove(); toast('Penghantaran dibatalkan'); };
  if (viaVoice) { let n = 5; SEND_TIMER = setInterval(() => { n--; const c = el.querySelector('#cdn'); if (c) c.textContent = n; if (n <= 0) go(); }, 1000); }
}
async function doSend() {
  const { $c, m, mode } = COMPOSER;
  const btn = $c('#c_send'); btn.disabled = true; btn.textContent = 'Menghantar…';
  const full = m ? mailFull(m.id) : {};
  const payload = {
    to: $c('#c_to').value, cc: $c('#c_cc').value, subject: $c('#c_sub').value, body: $c('#c_body').value,
    inReplyTo: m && mode !== 'fwd' && mode !== 'new' ? (m.msgid || '') : '', references: m && mode !== 'new' ? (m.refs || m.msgid || '') : '',
    quote: m && mode !== 'new' ? String(full.text || '').slice(0, 20000) : '',
    quoteHeader: m && mode !== 'new' ? `${mode === 'fwd' ? '---------- Emel dimajukan ----------\nDaripada: ' + m.from + '\nTarikh: ' + m.date + '\nSubjek: ' + m.subject : 'Pada ' + (m.date || '') + ', ' + senderName(m) + ' menulis:'}` : '',
  };
  const r = await nAsync('sendEmail', JSON.stringify(payload));
  btn.disabled = false; btn.textContent = '📤 SEND EMAIL';
  if (!r.ok) { $c('#c_err').textContent = 'Gagal hantar: ' + r.error; toast('Gagal hantar emel', 4000); return; }
  const rec = { id: newId(), ts: Date.now(), to: payload.to, cc: payload.cc, subject: payload.subject, body: payload.body, replyTo: m ? m.id : '', mode };
  P.set('mail_sent', JSON.stringify([rec, ...sentList()].slice(0, 300)));
  if (m && mode !== 'new' && mode !== 'fwd') mailSet(m.id, 'replied', Date.now());
  toast(`✅ Emel dihantar${r.savedTo ? ' · disimpan dalam ' + r.savedTo : ''}`, 4000);
  const sheets = document.querySelectorAll('#sheets .sheetbg'); if (sheets.length) sheets[sheets.length - 1].remove();
  COMPOSER = null; render(); syncMailBox();
}

/* ---------- suara ---------- */
let VOICE_DONE = null;
function voiceOverlay(show, text) {
  let el = document.getElementById('voiceov');
  if (!show) { if (el) el.remove(); return; }
  if (!el) {
    el = document.createElement('div'); el.id = 'voiceov'; el.className = 'voiceov';
    el.innerHTML = `<div class="vcard"><div class="vmic"><span></span>🎤</div><div class="vtxt" id="vtxt">Sedang mendengar…</div>
      <div class="vhelp">${VOICE_TARGET ? 'Sebut teks anda' : 'Sebut: <b>EMAIL</b> · <b>MEETING</b> · <b>REPLY EMAIL</b> … · <b>SEND EMAIL</b>'}</div>
      <button class="btn ghost" id="vstop">Berhenti</button></div>`;
    document.body.appendChild(el);
    el.querySelector('#vstop').onclick = () => { if (N) N.voiceStop(); voiceOverlay(false); };
  }
  if (text != null) el.querySelector('#vtxt').textContent = text;
}
function startVoice(target, done) {
  VOICE_TARGET = target || null; VOICE_DONE = done || null;
  if (!N || !N.voiceStart) { toast('Suara hanya pada peranti Android'); return; }
  voiceOverlay(true, 'Sedang mendengar…');
  N.voiceStart(P.get('voice_lang') || 'ms-MY');
}
window.__onMicPerm = () => { if (N.micPermission()) toast('Mikrofon dibenarkan — tekan 🎤 sekali lagi'); };
window.__voice = (evt, data) => {
  const el = document.getElementById('voiceov');
  if (evt === 'rms') { if (el) el.querySelector('.vmic span').style.transform = `scale(${1 + Math.max(0, Math.min(10, +data)) / 8})`; return; }
  if (evt === 'partial') { voiceOverlay(true, data); return; }
  if (evt === 'error') { voiceOverlay(false); toast(data, 3500); return; }
  if (evt === 'result') {
    voiceOverlay(false);
    const t = String(data || '').trim(); if (!t) return;
    if (VOICE_TARGET) {
      const f = VOICE_TARGET; f.value = (f.value ? f.value.replace(/\s*$/, ' ') : '') + t; f.dispatchEvent(new Event('input'));
      VOICE_TARGET = null;
      if (/^send (e-?mail|emel)$/i.test(t) && COMPOSER) { f.value = f.value.replace(/\s*send (e-?mail|emel)\s*$/i, ''); confirmSend(true); return; }
      if (VOICE_DONE) { const d = VOICE_DONE; VOICE_DONE = null; d(); }
      return;
    }
    handleVoiceCommand(t);
  }
};
const vnorm = s => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim();
function handleVoiceCommand(raw) {
  const t = vnorm(raw);
  toast('🎤 ' + raw, 2500);
  let m;
  // REPLY EMAIL …  (balas emel …)
  if ((m = /^(?:reply|replay|balas) (?:e ?mail|emel|e mel)\b ?(.*)$/.exec(t))) {
    const ins = raw.replace(/^\s*(reply|replay|balas)\s+(e-?\s?mail|emel|e mel)\s*/i, '').trim();
    if (!COMPOSER) {
      loadMails();
      const target = (MAIL_OPEN && MAILS.find(x => x.id === MAIL_OPEN)) || MAILS.find(x => !x.read && (MGROUP === 'Semua' || x.group === MGROUP)) || MAILS[0];
      if (!target) { toast('Tiada emel untuk dibalas'); return; }
      TAB = 'emel'; render(); openMail(target.id, 'reply');
    }
    if (COMPOSER) { COMPOSER.$c('#c_ins').value = ins; if (ins) COMPOSER.generate(); else startVoice(COMPOSER.$c('#c_ins'), () => COMPOSER && COMPOSER.generate()); }
    return;
  }
  // SEND EMAIL — satu-satunya arahan suara yang menghantar
  if (/^(?:send|sent|hantar) (?:e ?mail|emel|e mel)$/.test(t)) { if (COMPOSER) confirmSend(true); else toast('Tiada draf emel dibuka'); return; }
  if (/\b(e ?mail|emel|e mel|inbox|peti masuk)\b/.test(t)) {
    const g = mailGroups().find(x => t.includes(vnorm(x)));
    MGROUP = g || 'Semua'; TAB = 'emel'; render(); window.scrollTo(0, 0); return;
  }
  if (/\b(meeting|mesyuarat|projek|project)\b/.test(t)) { TAB = 'projek'; render(); window.scrollTo(0, 0); return; }
  if (/\b(dashboard|papan)\b/.test(t)) { TAB = 'dashboard'; render(); return; }
  if (/\b(kalendar|calendar)\b/.test(t)) { TAB = 'kalendar'; render(); return; }
  if (/\b(siap|selesai|done)\b/.test(t)) { TAB = 'siap'; render(); return; }
  toast('Arahan tidak dikenali: "' + raw + '". Cuba: EMAIL, MEETING, REPLY EMAIL, SEND EMAIL', 4500);
}
function consumePendingVoice() {
  if (!N || !N.consumeVoice) return;
  const v = N.consumeVoice(); if (!v) return;
  if (v === '@listen') setTimeout(() => startVoice(null), 400);
  else setTimeout(() => handleVoiceCommand(v), 300);
}

/* ---------- emel scam: kesan & padam kekal ---------- */
function confirmScamDelete(m, done) {
  const el = document.createElement('div'); el.className = 'popbg';
  el.innerHTML = `<div class="popcard sendc"><div class="bellic">🛡</div><h3>Padam kekal sebagai scam?</h3>
    <div class="mt">${esc(m.subject || '(tiada subjek)')}</div><p>${esc(m.from || '')}<br>Emel akan dipadam dari pelayan emel dan tidak boleh dipulihkan.</p>
    <button class="go">🗑 Padam kekal</button><div class="sub2"><button data-a="no">Batal</button></div></div>`;
  $('#popups').appendChild(el);
  el.querySelector('[data-a=no]').onclick = () => el.remove();
  el.querySelector('.go').onclick = async () => {
    el.querySelector('.go').disabled = true; el.querySelector('.go').textContent = 'Memadam…';
    const r = await nAsync('scamDelete', m.id);
    el.remove();
    if (r.ok) { toast('🛡 Emel scam dipadam kekal', 4000); MAILS_T = 0; if (done) done(); loadMails(true); render(); syncMailBox(); }
    else toast('Gagal padam: ' + (r.error || 'pelayan emel tidak dapat dicapai'), 5000);
  };
}
let scamRunning = false;
async function runScamScan(manual) {
  if (!N || !N.scamScan || scamRunning) return null;
  scamRunning = true;
  try {
    const r = await nAsync('scamScan');
    if (r.deleted > 0) {
      toast(`🛡 ${r.deleted} emel scam / mencurigakan dipadam kekal`, 5000);
      loadMails(true); if (TAB === 'emel' && !MAIL_OPEN && !COMPOSER) render(); syncMailBox();
    } else if (manual) toast(`🛡 ${r.checked || 0} emel disemak · ${r.candidates || 0} calon · tiada dipadam${r.error ? ' — ' + r.error : ''}`, 6000);
    return r;
  } finally { scamRunning = false; }
}

/* ---------- simpan data emel ke Box (Nextcloud) ---------- */
const mailboxCfg = () => ({ url: P.get('mailbox_url') || DEFAULT_MAILBOX, pass: P.get('mailbox_pass'), file: MAIL_FILE });
let mailSyncing = false, mailSyncTimer = null;
function syncMailBox() { clearTimeout(mailSyncTimer); mailSyncTimer = setTimeout(doSyncMailBox, 1500); }
async function doSyncMailBox() {
  // Pangkalan data emel utama = satu fail CSV termampat dalam Box (statuskerja_emel.csv.gz).
  // App segerak dua hala (gabung kumpulan / status balasan / emel dihantar dari peranti lain).
  if (!N || mailSyncing || !N.mailBoxSync) return; mailSyncing = true;
  try {
    const r = await nAsync('mailBoxSync');
    if (!r.ok) throw new Error(r.error || 'Gagal segerak');
    loadMails(true); if (TAB === 'emel' && !MAIL_OPEN && !COMPOSER) render();
  } catch (e) {
    P.set('mailbox_err', e.message);
  } finally { mailSyncing = false; }
}

/* ---------- Tetapan: emel keluar, kumpulan, Box, suara ---------- */
function mailSettingsHtml() {
  const v = k => esc(P.get(k));
  let groups = []; try { groups = N && N.mailGroups ? JSON.parse(N.mailGroups()) : JSON.parse(P.get('mail_groups') || '[]'); } catch (e) { }
  const gtxt = groups.map(g => `${g.name}: ${g.rules || ''}${g.hint ? ' | ' + g.hint : ''}`).join('\n');
  const mic = !N || N.micPermission(), ov = !N || N.canOverlay();
  return `
    <h3>EMEL KELUAR (SMTP) & TANDATANGAN</h3>
    <div class="g2"><div class="fld"><label>Nama penghantar</label><input id="s_mname" value="${v('mail_name')}" placeholder="Khairul Anuar Bin Md Johri"></div>
      <div class="fld"><label>Jawatan (tandatangan)</label><input id="s_mtitle" value="${v('mail_title')}" placeholder="Project Manager"></div></div>
    <div class="g3"><div class="fld"><label>Server SMTP</label><input id="s_shost" value="${v('smtp_host')}" placeholder="(sama seperti IMAP)"></div>
      <div class="fld"><label>Port</label><select id="s_sport">${['465', '587'].map(p => `<option ${(P.get('smtp_port') || '465') === p ? 'selected' : ''}>${p}</option>`).join('')}</select></div>
      <div class="fld"><label>Kata laluan SMTP</label><input id="s_spass" type="password" value="${v('smtp_pass')}" placeholder="(sama seperti IMAP)"></div></div>
    <div class="fld"><label>Tandatangan di footer (di atas banner) <small>— baris 1–2 tebal · baris 3–4 tebal &amp; kecil 5% · baris 5+ biasa</small></label>
      <textarea id="s_msig" rows="6">${esc(mailSig())}</textarea></div>
    <div class="sigprev" id="s_msigprev">${sigHtml()}</div>
    <label class="toggle"><input type="checkbox" id="s_mfoot" ${P.get('mail_footer') === '0' ? '' : 'checked'}> Letak banner FHSB di footer setiap emel yang dihantar</label>
    <img class="footprev" src="footer_fhsb.jpg" alt="Footer FHSB">
    <div class="discprev">${DISC_HTML}</div>
    <div class="note">Emel dihantar dari akaun IMAP di atas (${esc(P.get('imap_user') || '—')}) dan salinan disimpan dalam folder <b>Sent</b>. Emel hanya dihantar apabila anda tekan <b>SEND EMAIL</b> atau sebut "SEND EMAIL" (dengan kiraan 5 saat untuk batal).</div>

    <h3>KUMPULAN EMEL (CLAUDE)</h3>
    <div class="note">Format setiap baris: <b>Nama: kata kunci, kata kunci, @domain | petunjuk untuk Claude</b><br>
      • kata kunci dicari dalam <b>subjek</b> (paling kuat) & kandungan · <b>@domain</b> = domain pengirim, penerima (Kepada/Sk) atau dalam rantaian emel (cth. @water.gov.my, @moe.gov.my)<br>
      • Emel dalam <b>folder</b> yang sama nama dengan kumpulan (cth. folder HP) terus masuk kumpulan itu · domain akaun sendiri (@${esc((myEmail().split('@')[1]) || 'fhsb.com.my')}) tidak dikira sebagai penerima<br>
      • <b>!@domain</b> = emel daripada domain ini SENTIASA masuk kumpulan itu (cth. Bank, HP, Canon)<br>
      • Peraturan disemak dahulu; Claude hanya mengelaskan emel yang tidak padan mana-mana peraturan · baris terakhir = Lain-lain</div>
    <div class="fld"><label>Kumpulan & peraturan</label>
      <textarea id="s_mgroups" style="min-height:120px;font-family:var(--mono);font-size:13px">${esc(gtxt)}</textarea></div>
    <div class="actions"><button class="btn" id="s_mregroup">Simpan & kelaskan semula semua emel</button></div>

    <h3>🛡 EMEL SCAM / MENCURIGAKAN</h3>
    <label class="toggle"><input type="checkbox" id="s_scam" ${P.get('scam_auto') === '0' ? '' : 'checked'}> Kesan & <b>padam kekal</b> emel scam / phishing secara automatik (tanpa bertanya)</label>
    <div class="note">Disemak: pengesahan SPF/DKIM/DMARC, Reply-To, nama syarikat vs domain, pautan menipu / alamat IP, butang PDF palsu, kata kunci penipuan, pengirim tidak dikenali — kemudian disahkan oleh Claude (dipadam hanya jika Claude ≥ 80% yakin scam).
      <br><b>Tidak sekali-kali dipadam:</b> emel dari domain anda sendiri, domain yang pernah anda emel/balas, domain kumpulan (Bank, HP, Canon, KPM, JPS), emel yang anda balas atau pindah kumpulan.</div>
    <div class="fld"><label>Domain selamat tambahan (tidak akan dipadam)</label><input id="s_scamwl" value="${v('scam_whitelist')}" placeholder="cth. crowley.com, vendor.com.my"></div>
    <div class="actions"><button class="btn" id="s_scamrun">Semak semua emel sekarang</button><span id="s_scamst"></span></div>
    ${(() => { let l = {}; try { l = JSON.parse(P.get('scam_last') || '{}'); } catch (e) { } return l.ts ? `<div class="note">Semakan terakhir ${new Date(l.ts).toLocaleString('ms-MY')}: ${l.checked || 0} disemak · ${l.candidates || 0} calon · <b>${l.deleted || 0} dipadam</b>${l.error ? `<br><span class="status-err">${esc(l.error)}</span>` : ''}</div>` : ''; })()}
    ${(() => { let k = []; try { k = JSON.parse(P.get('scam_kept') || '[]'); } catch (e) { } return k.length ? `<div class="subhead">CALON DIKEKALKAN (Claude: mungkin sah) — padam manual jika scam</div><div class="scamlog">${k.slice(0, 40).map(x => `<div class="scamrow kept"><b>${esc(x.subject || '(tiada subjek)')}</b><span>${esc(x.from || '')} · ${esc(x.verdict || '')} · skor ${x.score || 0}</span><i>${esc(x.reason || '')}</i><button type="button" class="btn danger sm" data-scamdel="${esc(x.id)}">🗑 Padam kekal</button></div>`).join('')}</div>` : ''; })()}
    ${(() => { let log = []; try { log = JSON.parse(P.get('scam_log') || '[]'); } catch (e) { } return log.length ? `<div class="subhead">DIPADAM (${log.length})</div><div class="scamlog">${log.slice(0, 50).map(k => `<div class="scamrow"><b>${esc(k.subject || '(tiada subjek)')}</b><span>${esc(k.from || '')} · ${k.ts ? new Date(k.ts).toLocaleDateString('ms-MY') : ''}</span><i>${esc(k.reason || '')}</i></div>`).join('')}</div>` : '<div class="note">Belum ada emel scam dipadam.</div>'; })()}

    <h3>DATA EMEL · BOX</h3>
    <div class="fld"><label>Link share Box untuk data emel</label><input id="s_mbox" value="${esc(P.get('mailbox_url') || DEFAULT_MAILBOX)}"></div>
    <div class="fld"><label>Kata laluan share (jika ada)</label><input id="s_mboxp" type="password" value="${v('mailbox_pass')}"></div>
    <div class="note">Pangkalan data emel utama: <b>${MAIL_FILE}</b> dalam Box — satu fail CSV termampat (gzip) mengandungi semua emel 6 bulan (maklumat, kumpulan, status balasan, kandungan emel & emel yang dihantar). Saiz semasa: <b>${(+P.get('maildb_bytes') || 0) > 0 ? ((+P.get('maildb_bytes')) / 1048576).toFixed(2) + ' MB' : '—'}</b>${+P.get('box_clean_count') ? ` · ${P.get('box_clean_count')} fail emel lama dipadam dari Box` : ''}${P.get('box_clean_prog') ? ` · membersihkan fail lama ${esc(P.get('box_clean_prog'))}…` : ''}.<br>Fail CSV boleh dibuka terus di Excel selepas dinyahmampat (unzip .gz).</div>
    <div class="actions"><button class="btn" id="s_mboxsync">Sync data emel sekarang</button></div>
    <div id="s_mboxst" class="${P.get('mailbox_err') ? 'status-err' : 'status-ok'}">${P.get('mailbox_err') ? esc(P.get('mailbox_err')) : (+P.get('mailbox_last') ? 'Sync terakhir ' + hm(+P.get('mailbox_last')) : '')}</div>

    <h3>ARAHAN SUARA</h3>
    <div class="note">Arahan: <b>EMAIL</b> (buka emel; "email KPM" buka kumpulan KPM) · <b>MEETING</b> (senarai projek) · <b>REPLY EMAIL</b> + arahan (cth. "reply email sahkan hadir dan minta agenda") · <b>SEND EMAIL</b> (hantar draf yang dibuka).</div>
    <div class="fld"><label>Bahasa pengecaman</label><select id="s_vlang">${[['ms-MY', 'Bahasa Melayu (Malaysia)'], ['en-MY', 'English (Malaysia)'], ['en-US', 'English (US)']].map(([k, l]) => `<option value="${k}" ${(P.get('voice_lang') || 'ms-MY') === k ? 'selected' : ''}>${l}</option>`).join('')}</select></div>
    <div class="kv"><span class="n">Mikrofon</span><b class="${mic ? 'status-ok' : 'status-err'}">${mic ? 'DIBENARKAN' : 'BELUM'}</b>${mic ? '' : '<button class="btn" id="s_mic">Benarkan</button>'}</div>
    <div class="note"><b>Cara buka app dengan suara (seperti Siri):</b><br>
      1. <b>"Hey Google, buka Status Kerja"</b> — terus berfungsi.<br>
      2. <b>Tekan lama butang kuasa / Home</b>: tetapkan Status Kerja sebagai <i>Apl pembantu digital</i> → app terus mendengar arahan. <button class="btn" id="s_assist" style="margin-top:6px">Buka tetapan pembantu</button><br>
      3. <b>Mod dengar (eksperimen)</b>: sebut kata pemicu bila-bila masa, cth. <i>"${esc(P.get('wake_phrase') || 'status kerja')} email"</i>.</div>
    <label class="toggle"><input type="checkbox" id="s_wake" ${P.get('wake_on') === '1' ? 'checked' : ''}> Mod dengar sentiasa (guna bateri lebih; notifikasi kekal dipapar)</label>
    <div class="g2"><div class="fld"><label>Kata pemicu</label><input id="s_wphrase" value="${esc(P.get('wake_phrase') || 'status kerja')}"></div>
      <div class="fld"><label>Buka app dari latar</label>${ov ? '<div class="status-ok" style="padding:12px 0">DIBENARKAN</div>' : '<button class="btn" id="s_overlay">Benarkan "papar atas app lain"</button>'}</div></div>`;
}
function bindMailSettings(sh) {
  const g = id => sh.querySelector(id);
  if (g('#s_msig')) g('#s_msig').oninput = e => { const p = g('#s_msigprev'); if (p) p.innerHTML = sigHtml(e.target.value); };
  const save = () => {
    P.set('mail_name', g('#s_mname').value.trim()); P.set('mail_title', g('#s_mtitle').value.trim());
    P.set('smtp_host', g('#s_shost').value.trim()); P.set('smtp_port', g('#s_sport').value); P.set('smtp_pass', g('#s_spass').value);
    P.set('mail_footer', g('#s_mfoot').checked ? '1' : '0');
    if (g('#s_msig')) P.set('mail_sig', g('#s_msig').value.replace(/\r\n/g, '\n').trim() || ' ');
    P.set('mailbox_url', g('#s_mbox').value.trim()); P.set('mailbox_pass', g('#s_mboxp').value);
    P.set('scam_auto', g('#s_scam').checked ? '1' : '0'); P.set('scam_whitelist', g('#s_scamwl').value.trim());
    P.set('voice_lang', g('#s_vlang').value); P.set('wake_phrase', g('#s_wphrase').value.trim() || 'status kerja');
    const lines = g('#s_mgroups').value.split('\n').map(l => l.trim()).filter(Boolean);
    if (lines.length) P.set('mail_groups', JSON.stringify(lines.map(l => {
      const i = l.indexOf(':'); if (i <= 0) return { name: l, rules: '', hint: '' };
      const rest = l.slice(i + 1), j = rest.indexOf('|');
      return { name: l.slice(0, i).trim(), rules: (j >= 0 ? rest.slice(0, j) : rest).trim(), hint: j >= 0 ? rest.slice(j + 1).trim() : '' };
    })));
  };
  sh.querySelectorAll('[data-scamdel]').forEach(b => b.onclick = () => { const m = MAILS.find(x => x.id === b.dataset.scamdel) || { id: b.dataset.scamdel, subject: b.parentNode.querySelector('b').textContent, from: '' }; confirmScamDelete(m, () => b.parentNode.remove()); });
  g('#s_scamrun').onclick = async () => { save(); const st = g('#s_scamst'); st.textContent = ' Menyemak…'; const r = await runScamScan(true); st.textContent = r && !r.error ? ` ${r.checked || 0} disemak · ${r.deleted || 0} dipadam` : ' Gagal'; };
  g('#s_mregroup').onclick = async () => { save(); toast('Claude sedang mengelaskan semula…'); const r = await nAsync('mailClassify', true); toast(r.ok ? `${r.count} emel dikelaskan semula` : 'Gagal'); syncMailBox(); };
  g('#s_mboxsync').onclick = async () => { save(); const st = g('#s_mboxst'); st.className = ''; st.textContent = 'Menyegerak…'; await doSyncMailBox(); const e = P.get('mailbox_err'); st.className = e ? 'status-err' : 'status-ok'; st.textContent = e || `OK — ${MAILS.length} emel disimpan dalam ${MAIL_FILE} (${((+P.get('maildb_bytes') || 0) / 1048576).toFixed(2)} MB)`; };
  const mic = g('#s_mic'); if (mic) mic.onclick = () => N.requestMic();
  const ov = g('#s_overlay'); if (ov) ov.onclick = () => N.openOverlaySettings();
  g('#s_assist').onclick = () => N && N.openAssistantSettings();
  g('#s_wake').onchange = e => {
    save();
    if (e.target.checked && N && !N.micPermission()) { N.requestMic(); e.target.checked = false; toast('Benarkan mikrofon dahulu, kemudian hidupkan semula'); return; }
    if (N) N.wakeSet(e.target.checked); P.set('wake_on', e.target.checked ? '1' : '0');
    toast(e.target.checked ? `Mod dengar hidup — sebut "${P.get('wake_phrase') || 'status kerja'}"` : 'Mod dengar dimatikan');
  };
  return save;
}

/* ================= WHATSAPP: group dipilih -> mesyuarat ================= */
const WA_DEFAULT_KW = 'ifos, jps, fhsb, faradisse, kpm, moe, pmo, management, projek, project, team, internal, drc, rtu, infra, deployment, mesyuarat, meeting, teknikal, technical, operasi, ops, helpdesk, isd, eco-i, ecoi';

/* WhatsApp automatik: hantar nama projek sebagai kata kunci, popup sambung sekali tekan, makluman group baharu */
function waStatusLine(w) {
  const t = v => v ? new Date(+v).toLocaleString('ms-MY', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }) : '-';
  if (!w.access) return `<div class="actions"><span class="status-err">✗ WhatsApp belum disambung</span><button class="btn" id="s_waacc">Sambung WhatsApp</button></div>
    <div class="note">Tekan butang → pilih <b>Status Kerja</b> → <b>Benarkan</b> → kembali. Jika butang kelabu (Android 13+): ⚙ Maklumat app → ⋮ → <b>Benarkan tetapan terhad</b>.</div><div class="actions"><button class="btn ghost" id="s_wainfo">Maklumat app</button></div>`;
  if (w.connected === false) return `<div class="actions"><span class="status-err" id="s_waconn">⟳ Menyambung semula WhatsApp…</span></div>`;
  return `<div class="actions"><span class="status-ok">✓ WhatsApp disambung · automatik</span><small style="opacity:.7;margin-left:8px">notifikasi WhatsApp terakhir: ${t(w.ping)}</small></div>`;
}
function waPushKnownMeetings() {
  try {
    const from = addDays(todayISO(), -7), to = addDays(todayISO(), 90);
    const k = meetings().filter(m => !m.deleted && m.start_date >= from && m.start_date <= to)
      .sort((a, b) => (a.start_date + (a.meeting_time || '')).localeCompare(b.start_date + (b.meeting_time || '')))
      .slice(0, 60).map(m => ({ id: m.id, date: m.start_date, time: m.meeting_time || '', title: m.title || '', location: m.location || '' }));
    P.set('wa_known', JSON.stringify(k));
  } catch (e) { }
}
/* Pendengar WhatsApp terputus (biasa selepas kemas kini app) -> sambung semula sendiri */
function waEnsureConnected() {
  if (!(N && N.waRebind && N.waAccess && N.waAccess())) return;
  if (N.waRebind()) return;
  setTimeout(() => {
    const ok = N.waRebind();
    const el = document.querySelector('#s_waconn');
    if (el) { el.className = ok ? 'status-ok' : 'status-err'; el.innerHTML = ok ? '✓ WhatsApp disambung · automatik' : '⚠ Tidak dapat sambung semula — buka <a href="#" id="s_waacc2">Akses notifikasi</a>, matikan & hidupkan Status Kerja'; const a = document.querySelector('#s_waacc2'); if (a) a.onclick = e => { e.preventDefault(); N.openWaAccess(); }; }
    if (ok) toast('✓ WhatsApp disambung semula', 2500);
  }, 4000);
}
function waPushProjectKw() {
  waPushKnownMeetings();
  try {
    const names = [...new Set([...tasks().map(t => t.project), ...meetings().map(m => m.project)].filter(x => x && String(x).trim().length >= 3))];
    P.set('wa_proj_kw', JSON.stringify(names));
  } catch (e) { }
}
function waAutoNotice() {
  if (!N) return;
  let a = []; try { a = JSON.parse(P.get('wa_auto_new') || '[]'); } catch (e) { }
  if (!a.length) return;
  P.set('wa_auto_new', '');
  toast(`💬 Group WhatsApp dipilih automatik: ${a.slice(0, 3).join(', ')}${a.length > 3 ? ' +' + (a.length - 3) : ''}`, 6000);
}
function waSetupPopup(force) {
  if (!(N && N.waAccess) || document.querySelector('#popups .wasetup')) return;
  if (N.waAccess()) {
    if (P.get('wa_setup_done') !== '1') {
      P.set('wa_setup_done', '1');
      if (!P.get('wa_auto_mode')) P.set('wa_auto_mode', 'kerja');
      const n = N.waAutoSelect ? N.waAutoSelect() : 0;
      toast(`✓ WhatsApp disambung${n ? ` · ${n} group kerja dipilih` : ''} — mesyuarat dikesan automatik`, 6000);
    }
    return;
  }
  if (!force && (P.get('wa_setup_skip') === '1' || (+P.get('wa_setup_later') || 0) > Date.now())) return;
  const el = document.createElement('div'); el.className = 'popbg wasetup';
  el.innerHTML = `<div class="popcard sendc"><div class="bellic">💬</div><h3>Sambung WhatsApp</h3>
    <p>App akan baca mesej <b>group kerja</b> WhatsApp (IFOS, JPS, FHSB, KPM, nama projek…) dan Claude masukkan mesyuarat ke tab Projek secara <b>automatik</b>. Sembang peribadi tidak dibaca.</p>
    <p style="font-size:13px;opacity:.8">Tekan butang di bawah → pilih <b>Status Kerja</b> → <b>Benarkan</b> → kembali ke app. Selebihnya automatik.</p>
    <button class="go">Sambung sekarang</button>
    <div class="sub2"><button data-a="later">Nanti</button><button data-a="never">Jangan tanya lagi</button></div></div>`;
  $('#popups').appendChild(el);
  el.querySelector('.go').onclick = () => { el.remove(); P.set('wa_setup_done', ''); N.openWaAccess(); };
  el.querySelector('[data-a=later]').onclick = () => { el.remove(); P.set('wa_setup_later', String(Date.now() + 3 * 864e5)); };
  el.querySelector('[data-a=never]').onclick = () => { el.remove(); P.set('wa_setup_skip', '1'); };
}
document.addEventListener('visibilitychange', () => {
  if (document.hidden) return;
  setTimeout(() => { waEnsureConnected(); waSetupPopup(false); waAutoNotice(); absorbPending(); }, 600);
});

/* Tandatangan emel: baris 1–2 tebal, 3–4 tebal & 5% lebih kecil, 5+ biasa (sama seperti emel dihantar) */
const DEFAULT_SIG = 'KHAIRUL ANUAR JOHARI\nTECHNICAL DIRECTOR\nDEVOPS AND IT SECURITY\nFARADISSE HIGH SDN BHD\nPhone: +6.018.374.6912\nvir.card: https://fhsbatwork.com.my/anuarjohari';
function mailSig() { const v = P.get('mail_sig'); return (v === '' || v == null) ? DEFAULT_SIG : v; }
const DISC_HTML = '<p><b>CONFIDENTIAL &amp; PRIVILEGED.</b><br>This e-mail and any attachments are CONFIDENTIAL, may contain legally privileged information, and are intended solely for the named recipient(s). If you are not the intended recipient, any use, copying, disclosure, distribution, forwarding or action taken in reliance on its contents is strictly prohibited and may be unlawful. Please notify the sender immediately and permanently delete this e-mail, including all copies, from your system.</p><p><b>Faradisse High Sdn Bhd</b> (FHSB) accepts no liability for any damage, loss or consequence arising from the receipt or use of this e-mail, including any virus or malicious software. Recipients are responsible for carrying out their own security checks. Any views or opinions expressed are those of the sender and do not necessarily represent FHSB\'s official position unless expressly stated and authorised by the company. This e-mail does not constitute a binding contract or commitment unless confirmed in writing by an authorised representative of FHSB.</p>';
function sigHtml(text) {
  const lines = String(text == null ? mailSig() : text).replace(/\r\n/g, '\n').split('\n').map(s => s.trim()).filter(Boolean);
  return lines.map((ln, i) => {
    const st = i === 0 ? 'font-family:Arial,Helvetica,sans-serif;font-weight:700;font-size:1.1em' : i < 2 ? 'font-weight:700;font-size:1em' : i < 4 ? 'font-weight:700;font-size:.95em' : 'font-weight:400;font-size:1em';
    return `<div style="${st}">${esc(ln).replace(/(https?:\/\/[^\s<]+)/g, '<a href="$1">$1</a>')}</div>`;
  }).join('');
}

function waState() { try { return N && N.waStatus ? JSON.parse(N.waStatus()) : { access: false, seen: {}, groups: [] }; } catch (e) { return { access: false, seen: {}, groups: [] }; } }
function waSettingsHtml() {
  const w = waState();
  const sel = (w.groups || []).map(g => String(g));
  const names = [...new Set(Object.keys(w.seen || {}).concat(sel))].sort((a, b) => ((w.seen || {})[b] || 0) - ((w.seen || {})[a] || 0));
  const isSel = g => sel.some(x => x.trim().toLowerCase() === g.trim().toLowerCase());
  return `
    <h3>💬 WHATSAPP · MESYUARAT DARIPADA GROUP</h3>
    <div class="note">App membaca <b>notifikasi WhatsApp</b> dan hanya menyimpan mesej daripada <b>group yang anda pilih</b> di bawah. Claude mengesan mesyuarat (tarikh, masa, tempat, agenda) dan memaparnya di tab Projek, bahagian <b>💬 DARIPADA WHATSAPP</b>. Sembang peribadi & group lain diabaikan.</div>
    ${waStatusLine(w)}
    <details class="wadv"><summary>⚙ Tetapan lanjutan WhatsApp</summary>
    <div class="fld"><label>⚡ Pilih group secara automatik</label>
      <select id="s_wamode">
        <option value="kerja" ${(P.get('wa_auto_mode') || 'kerja') === 'kerja' ? 'selected' : ''}>Group kerja sahaja (nama padan kata kunci / nama projek)</option>
        <option value="semua" ${P.get('wa_auto_mode') === 'semua' ? 'selected' : ''}>Semua group</option>
        <option value="manual" ${P.get('wa_auto_mode') === 'manual' ? 'selected' : ''}>Manual (saya tanda sendiri)</option>
      </select></div>
    <div class="fld" id="s_wakwf" ${P.get('wa_auto_mode') === 'semua' || P.get('wa_auto_mode') === 'manual' ? 'style="display:none"' : ''}><label>Kata kunci group kerja (dipisah koma) — nama projek dalam app juga digunakan</label>
      <input id="s_wakw" value="${esc(P.get('wa_auto_kw') || WA_DEFAULT_KW)}"></div>
    <div class="note">Group baharu yang muncul dalam notifikasi ditanda <b>sendiri</b> ikut pilihan di atas. Nyahtanda group untuk berhenti membacanya — ia tidak akan ditanda semula.</div>
    <div class="fld"><label>Group yang dibaca (${sel.length} dipilih)</label>
      <div class="wagroups">${names.length ? names.map(g => { const pg = Object.entries(w.per || {}).find(([k]) => k.trim().toLowerCase() === g.trim().toLowerCase()); const st = pg ? ` <small class="wacnt">${pg[1].n} mesej · terkini ${new Date(pg[1].last).toLocaleString('ms-MY', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })}</small>` : (isSel(g) ? ' <small class="wacnt none">belum ada mesej — group dibisukan? Nyahbisu dalam WhatsApp</small>' : ''); return `<label class="toggle"><input type="checkbox" data-wag="${esc(g)}" ${isSel(g) ? 'checked' : ''}> ${esc(g)}${st}</label>`; }).join('') : '<div class="note">Belum ada group dikesan. Selepas akses diberi, nama group akan muncul di sini apabila ada mesej baharu dalam group itu.</div>'}</div></div>
    <div class="fld"><label>Tambah nama group secara manual (tepat seperti dalam WhatsApp)</label><input id="s_waadd" placeholder="cth. IFOS 2.0 PMO"></div>
    <div class="note wahist"><b>📥 Mesej 60 hari lepas</b> — Android tidak membenarkan app lain membaca sejarah WhatsApp; notifikasi hanya memberi mesej <b>baharu</b>. Untuk mesej lama, eksport setiap group:<br>
      1. WhatsApp → buka group → ⋮ → <b>Lagi</b> → <b>Eksport sembang</b> → <b>Tanpa media</b><br>
      2. Pilih <b>Status Kerja</b> dalam senarai kongsi <i>(atau simpan ke Fail/Drive, kemudian tekan butang di bawah)</i><br>
      Mesej 60 hari terakhir diimport & Claude mengesan semua mesyuarat di dalamnya.</div>
    <div class="actions"><label class="btn" for="s_wafile">📥 Import fail eksport sembang (.txt / .zip)</label><input type="file" id="s_wafile" accept=".txt,.zip,text/plain,application/zip" multiple hidden><span id="s_wafst"></span></div>
    <div class="note">⚠ Group yang di-<b>mute</b> tidak menghantar notifikasi — buka group dalam WhatsApp → nama group → Notifikasi → nyahbisu. Mesej yang masih ada dalam bar notifikasi dibaca bila anda tekan <b>Analisis mesej sekarang</b>.</div>
    </details>
    <div class="actions"><button class="btn" id="s_waan">Analisis mesej sekarang</button><span id="s_wast">${w.count ? ` ${w.count} mesej disimpan · ${w.found || 0} mesyuarat dikesan` : ''}${w.err ? ` <span class="status-err">${esc(w.err)}</span>` : ''}</span></div>`;
}
function bindWaSettings(sh) {
  const g = s => sh.querySelector(s);
  const save = () => {
    const sel = [...sh.querySelectorAll('[data-wag]')].filter(x => x.checked).map(x => x.dataset.wag);
    const off = [...sh.querySelectorAll('[data-wag]')].filter(x => !x.checked).map(x => x.dataset.wag);
    let blocked = []; try { blocked = JSON.parse(P.get('wa_blocked') || '[]'); } catch (e) { }
    blocked = blocked.filter(b => !sel.some(x => x.trim().toLowerCase() === String(b).trim().toLowerCase()));
    off.forEach(o => { if (!blocked.some(b => String(b).trim().toLowerCase() === o.trim().toLowerCase())) blocked.push(o); });
    P.set('wa_blocked', JSON.stringify(blocked));
    const add = (g('#s_waadd') || {}).value; if (add && add.trim()) add.split(',').map(x => x.trim()).filter(Boolean).forEach(x => { if (!sel.includes(x)) sel.push(x); });
    P.set('wa_groups', JSON.stringify(sel));
  };
  sh.querySelectorAll('[data-wag]').forEach(x => x.onchange = save);
  const reauto = () => {
    if (!(N && N.waAutoSelect)) return;
    const n = N.waAutoSelect();
    if (n > 0) { toast(`💬 ${n} group WhatsApp dipilih secara automatik`, 3500); document.querySelector('.sheetbg') && document.querySelector('.sheetbg').remove(); openSettings(); }
  };
  if (g('#s_wamode')) g('#s_wamode').onchange = e => {
    P.set('wa_auto_mode', e.target.value);
    const f = g('#s_wakwf'); if (f) f.style.display = e.target.value === 'kerja' ? '' : 'none';
    reauto();
  };
  if (g('#s_wakw')) g('#s_wakw').onchange = e => { P.set('wa_auto_kw', e.target.value.trim()); reauto(); };
  if (g('#s_waadd')) g('#s_waadd').onchange = save;
  if (g('#s_waacc')) g('#s_waacc').onclick = () => N && N.openWaAccess();
  if (g('#s_waconn')) waEnsureConnected();
  if (g('#s_wainfo')) g('#s_wainfo').onclick = () => N && N.openAppInfo();
  if (g('#s_wafile')) g('#s_wafile').onchange = async e => {
    const files = [...e.target.files]; const st = g('#s_wafst'); let tot = 0, found = 0, errs = [];
    for (const [i, f] of files.entries()) {
      st.textContent = ` Mengimport ${i + 1}/${files.length}: ${f.name}…`;
      const b64 = await new Promise(res => { const r = new FileReader(); r.onload = () => res(r.result); r.onerror = () => res(''); r.readAsDataURL(f); });
      const r = await nAsync('waImportFile', f.name, b64);
      if (r.error) errs.push(f.name + ': ' + r.error); else { tot += r.imported || 0; found += r.found || 0; }
    }
    absorbPending(); e.target.value = '';
    st.textContent = ` ${tot} mesej diimport · ${found} mesyuarat dikesan${errs.length ? ' · ralat: ' + errs.join('; ') : ''}`;
    toast(`💬 ${tot} mesej WhatsApp diimport · ${found} mesyuarat dikesan`, 5000);
  };
  if (g('#s_waan')) g('#s_waan').onclick = async () => {
    save(); const st = g('#s_wast'); st.textContent = ' Menganalisis…';
    const r = await nAsync('waAnalyze'); absorbPending(); render();
    st.textContent = r.err ? ' Ralat: ' + r.err : ` ${r.active != null ? r.active + ' notifikasi dibaca · ' : ''}${r.found || 0} mesyuarat baharu dikesan`;
  };
}
/* "Eksport sembang" WhatsApp dikongsi ke app -> sahkan import */
function confirmWaImport(group) {
  const el = document.createElement('div'); el.className = 'popbg';
  el.innerHTML = `<div class="popcard sendc"><div class="bellic">💬</div><h3>Import sembang WhatsApp?</h3>
    <div class="mt">${esc(String(group).replace(/^(whatsapp chat (with|-)|sembang whatsapp dengan)\s*/i, '').replace(/\.(txt|zip)$/i, ''))}</div>
    <p>Mesej 60 hari terakhir akan disimpan & dianalisis oleh Claude untuk mengesan mesyuarat. Group ini juga akan dipilih untuk dibaca seterusnya.</p>
    <button class="go">Import & kesan mesyuarat</button><div class="sub2"><button data-a="no">Batal</button></div></div>`;
  $('#popups').appendChild(el);
  el.querySelector('[data-a=no]').onclick = () => { el.remove(); nCall('waDiscardPending'); };
  el.querySelector('.go').onclick = async () => {
    el.querySelector('.go').disabled = true; el.querySelector('.go').textContent = 'Mengimport…';
    const r = await nAsync('waImportPending');
    el.remove(); absorbPending(); TAB = 'projek'; render();
    toast(r.error ? 'Import gagal: ' + r.error : `💬 ${r.imported || 0} mesej diimport daripada "${r.group || ''}" · ${r.found || 0} mesyuarat dikesan`, 6000);
  };
}
