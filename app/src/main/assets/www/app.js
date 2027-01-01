/* Status Kerja v3 — UI (WebView) + jambatan native (window.Android)
 * - Semua rekod disimpan dalam status_kerja.csv di Nextcloud (link share), salinan setempat untuk luar talian
 * - Mesyuarat dari emel (IMAP + Claude API), peringatan 1 hari & 5 jam sebelum
 */
'use strict';

/* ================= NATIVE BRIDGE ================= */
const N = window.Android || null;
const cbs = {}; let cbSeq = 1;
window.__nativeCb = (id, json) => { const f = cbs[id]; delete cbs[id]; if (f) { try { f(JSON.parse(json)); } catch (e) { f({ ok: false, error: String(e) }); } } };
function nAsync(fn, ...args) {
  return new Promise(res => {
    if (!N) return res(MOCK[fn] ? MOCK[fn](...args) : { ok: false, error: 'native tiada' });
    const id = cbSeq++; cbs[id] = res; N[fn](id, ...args);
  });
}
const P = {
  get: k => N ? (N.getPref(k) || '') : (localStorage.getItem('sk_' + k) || ''),
  set: (k, v) => { v = v == null ? '' : String(v); if (N) N.setPref(k, v); else localStorage.setItem('sk_' + k, v); },
};
// Mod pelayar (ujian tanpa Android)
const MOCK = {
  http: async (method, url, headers, body) => {
    const k = 'mockcloud_' + url;
    if (method === 'GET') { const v = localStorage.getItem(k); return v == null ? { status: 404, body: '' } : { status: 200, body: v }; }
    if (method === 'PUT') { localStorage.setItem(k, body); return { status: 201, body: '' }; }
    return { status: 405 };
  },
  claude: async () => ({ ok: true, text: 'RINGKASAN EKSEKUTIF\n• (Mod ujian pelayar) Laporan AI akan dijana oleh Claude API pada peranti.' }),
  extractMeetings: async (s, f, d, body) => ({ ok: true, meetings: [{ title: 'Mesyuarat Penyelarasan JPS-IFOS', date: addDays(todayISO(), 2), start_time: '10:00', end_time: '12:00', location: 'Bilik Mesyuarat Aras 3', organizer: 'PMO Izwan', project: 'JPS-IFOS 2.-', notes: 'Semakan dokumen INFRA DC/DRC', cancelled: false }] }),
  scanEmail: async () => ({ ok: false, error: 'Imbasan emel hanya pada peranti Android' }),
};
const nCall = (fn, ...a) => { try { if (N && N[fn]) return N[fn](...a); } catch (e) { console.log(fn, e); } return undefined; };

/* ================= UTIL ================= */
const $ = s => document.querySelector(s);
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const pad = n => String(n).padStart(2, '0');
const iso = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const todayISO = () => iso(new Date());
function addDays(s, n) { const d = toDate(s) || new Date(); d.setDate(d.getDate() + n); return iso(d); }
function toDate(s) { if (!s) return null; const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(s); if (!m) return null; return new Date(+m[1], +m[2] - 1, +m[3]); }
function normDate(s) {
  s = String(s || '').trim(); if (!s) return '';
  let m = /^(\d{4})-(\d{1,2})-(\d{1,2})/.exec(s); if (m) return `${m[1]}-${pad(m[2])}-${pad(m[3])}`;
  m = /^(\d{1,2})[\/\-.](\d{1,2})[\/\-.](\d{4})/.exec(s); if (m) return `${m[3]}-${pad(m[2])}-${pad(m[1])}`;
  m = /^(\d{1,2})[\/\-.](\d{1,2})[\/\-.](\d{2})$/.exec(s); if (m) return `20${m[3]}-${pad(m[2])}-${pad(m[1])}`;
  return '';
}
function normTime(s) { const m = /(\d{1,2})[:.](\d{2})/.exec(String(s || '')); return m ? `${pad(Math.min(23, +m[1]))}:${m[2]}` : ''; }
const dmy = s => { const d = toDate(s); return d ? `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()}` : '—'; };
const HARI = ['Ahad', 'Isnin', 'Selasa', 'Rabu', 'Khamis', 'Jumaat', 'Sabtu'];
const BULAN = ['Januari', 'Februari', 'Mac', 'April', 'Mei', 'Jun', 'Julai', 'Ogos', 'September', 'Oktober', 'November', 'Disember'];
const BLN3 = ['JAN', 'FEB', 'MAC', 'APR', 'MEI', 'JUN', 'JUL', 'OGO', 'SEP', 'OKT', 'NOV', 'DIS'];
const daysBetween = (a, b) => Math.round((toDate(b) - toDate(a)) / 864e5);
const hm = ts => { const d = new Date(ts); return `${pad(d.getHours())}:${pad(d.getMinutes())}`; };
const newId = () => String(Date.now()) + String(Math.floor(Math.random() * 1000)).padStart(3, '0');
function b64(s) { return btoa(unescape(encodeURIComponent(s))); }
function toast(msg, ms = 2600) { const t = $('#toast'); t.textContent = msg; t.classList.add('on'); clearTimeout(t._h); t._h = setTimeout(() => t.classList.remove('on'), ms); }
function countdown(ms) {
  if (ms <= 0) return 'sedang/sudah berlangsung';
  const m = Math.round(ms / 6e4), d = Math.floor(m / 1440), h = Math.floor((m % 1440) / 60), mm = m % 60;
  if (d > 0) return `${d} hari ${h} jam lagi`; if (h > 0) return `${h} jam ${mm} min lagi`; return `${mm} min lagi`;
}

/* ================= CSV ================= */
const COLS = ['id', 'project', 'subproject', 'title', 'lead', 'start_date', 'due_date', 'status', 'notes', 'remark', 'done_date', 'updated', 'deleted',
  'type', 'meeting_time', 'end_time', 'location', 'source', 'email_ref', 'ics_uid', 'ics_seq', 'skip', 'sk_updates', 'sk_files'];
const ALIAS = {
  id: ['id'], project: ['project', 'projek', 'projects'], subproject: ['subproject', 'subprojek', 'sub', 'sub project', 'kategori'],
  title: ['title', 'tugasan', 'task', 'tajuk'], lead: ['lead', 'leads', 'pic'], start_date: ['start_date', 'start', 'tarikh_mula', 'tarikh mula', 'mula'],
  due_date: ['due_date', 'due', 'tarikh_due', 'tarikh due'], status: ['status'], notes: ['notes', 'note', 'noted', 'catatan'],
  remark: ['remark', 'remarks'], done_date: ['done_date', 'tarikh_siap', 'tarikh siap'], updated: ['updated'], deleted: ['deleted'],
  type: ['type', 'jenis'], meeting_time: ['meeting_time', 'masa', 'time', 'start_time', 'masa_mula'], end_time: ['end_time', 'masa_tamat'],
  location: ['location', 'lokasi', 'tempat'], source: ['source', 'sumber'], email_ref: ['email_ref'], ics_uid: ['ics_uid'], ics_seq: ['ics_seq'], skip: ['skip', 'tidak_terlibat'], sk_updates: ['sk_updates'], sk_files: ['sk_files'],
};
function csvRows(text) {
  text = String(text || '').replace(/^﻿/, '');
  const first = text.split(/\r?\n/)[0] || '';
  const delim = (first.split(';').length > first.split(',').length) ? ';' : ',';
  const rows = []; let row = [], f = '', q = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (q) { if (c === '"') { if (text[i + 1] === '"') { f += '"'; i++; } else q = false; } else f += c; }
    else if (c === '"') q = true;
    else if (c === delim) { row.push(f); f = ''; }
    else if (c === '\n' || c === '\r') { if (c === '\r' && text[i + 1] === '\n') i++; row.push(f); f = ''; if (row.some(x => x !== '')) rows.push(row); row = []; }
    else f += c;
  }
  row.push(f); if (row.some(x => x !== '')) rows.push(row);
  return rows;
}
function parseCsv(text) {
  const rows = csvRows(text); if (!rows.length) return [];
  const head = rows[0].map(h => h.trim().toLowerCase());
  const idx = {}; for (const k in ALIAS) idx[k] = head.findIndex(h => ALIAS[k].includes(h));
  if (idx.title < 0 && idx.project < 0) return [];
  const known = new Set(Object.values(idx).filter(i => i >= 0));
  const extraCols = rows[0].map((h, i) => ({ h: h.trim(), i })).filter(c => c.h && !known.has(c.i));
  const out = [];
  rows.slice(1).forEach((r, n) => {
    const g = k => idx[k] >= 0 ? (r[idx[k]] || '').trim() : '';
    const t = {
      id: g('id') || ('r' + n + '_' + Date.now()), project: g('project'), subproject: g('subproject'), title: g('title'), lead: g('lead'),
      start_date: normDate(g('start_date')), due_date: normDate(g('due_date')),
      status: /done|siap|selesai|complete/i.test(g('status')) ? 'DONE' : 'IN_PROGRESS',
      notes: g('notes'), remark: g('remark'), done_date: normDate(g('done_date')), updated: +g('updated') || 0,
      deleted: /^(1|true|ya|yes)$/i.test(g('deleted')) ? 1 : 0, type: /meet|mesyuarat/i.test(g('type')) ? 'meeting' : 'task',
      meeting_time: normTime(g('meeting_time')), end_time: normTime(g('end_time')), location: g('location'), source: g('source'), email_ref: g('email_ref'),
      ics_uid: g('ics_uid'), ics_seq: +g('ics_seq') || 0, skip: /^(1|true|ya|yes)$/i.test(g('skip')) ? 1 : 0,
      sk_updates: (() => { try { const v = JSON.parse(g('sk_updates') || '[]'); return Array.isArray(v) ? v : []; } catch (e) { return []; } })(),
      sk_files: (() => { try { const v = JSON.parse(g('sk_files') || '[]'); return Array.isArray(v) ? v : []; } catch (e) { return []; } })(),
    };
    // lajur lain (cth. update/gambar dari versi app lain) disimpan utuh dan ditulis semula
    if (extraCols.length) { t._x = {}; for (const c of extraCols) t._x[c.h] = r[c.i] == null ? '' : r[c.i]; }
    if (t.title || t.project) out.push(t);
  });
  return out;
}
function toCsv(list) {
  const q = v => { v = v == null ? '' : String(v); return /[",\n\r]/.test(v) ? '"' + v.replace(/"/g, '""') + '"' : v; };
  const sorted = [...list].sort((a, b) => String(a.id).localeCompare(String(b.id)));
  const extra = []; for (const t of sorted) if (t._x) for (const k in t._x) if (!extra.includes(k) && !COLS.includes(k)) extra.push(k);
  const val = (t, c) => c === 'sk_updates' || c === 'sk_files' ? (Array.isArray(t[c]) && t[c].length ? JSON.stringify(t[c]) : '') : t[c];
  const row = t => COLS.map(c => q(val(t, c))).concat(extra.map(k => q(t._x ? t._x[k] : ''))).join(',');
  return '\uFEFF' + COLS.concat(extra.map(q)).join(',') + '\r\n' + sorted.map(row).join('\r\n') + '\r\n';
}

/* ================= STORE ================= */
let DB = [];
function loadLocal() { try { DB = JSON.parse(P.get('tasks_json') || '[]'); } catch (e) { DB = []; } }
function saveLocal() { P.set('tasks_json', JSON.stringify(DB)); }
const live = () => DB.filter(t => !t.deleted);
const tasks = () => live().filter(t => t.type !== 'meeting');
const meetingsAll = () => live().filter(t => t.type === 'meeting');
const meetings = () => meetingsAll().filter(t => !t.skip);           // "Tidak Terlibat" dikecualikan dari semua paparan/peringatan/kalendar
const skipped = () => meetingsAll().filter(t => t.skip);
function upsert(rec) {
  rec.updated = Date.now();
  const i = DB.findIndex(t => t.id === rec.id);
  if (i >= 0) DB[i] = { ...DB[i], ...rec }; else DB.push(rec);
  saveLocal(); afterChange();
}
function removeRec(id) { const t = DB.find(x => x.id === id); if (!t) return; t.deleted = 1; t.updated = Date.now(); saveLocal(); afterChange(); }
function afterChange() { scheduleNative(); render(); debounceSync(); debounceCal(); }

/* ================= KALENDAR ANDROID ================= */
const calOn = () => !!N && P.get('cal_on') === '1' && N.calendarPermission && N.calendarPermission();
function calItems() {
  const from = addDays(T0(), -60), out = [], alarm = P.get('cal_alarm') === '1';
  for (const m of meetings()) {
    if (!m.start_date || m.start_date < from) continue;
    const s = mAt(m), e = mEnd(m);
    out.push({ key: m.id, title: (isDone(m) ? '✓ ' : '') + m.title, start: s, end: e, location: m.location || '',
      desc: [m.notes, m.lead ? 'Pengerusi: ' + m.lead : '', m.project && m.project !== 'MESYUARAT' ? 'Projek: ' + m.project : '', '— Status Kerja'].filter(Boolean).join('\n\n'),
      alarms: alarm && s > Date.now() ? [1440, 300] : [] });
  }
  if (P.get('cal_tasks') !== '0') for (const t of tasks()) {
    if (!t.due_date || t.due_date < from) continue;
    const pre = isDone(t) ? '✓ ' : isLate(t) ? '⚠ ' : '📋 ';
    out.push({ key: t.id, title: pre + t.title + (t.project ? ' · ' + t.project : ''), allDay: true, date: t.due_date, location: '',
      desc: [t.lead ? 'Lead: ' + t.lead : '', t.subproject ? 'Subprojek: ' + t.subproject : '', `${dmy(t.start_date)} → ${dmy(t.due_date)}`, t.notes, '— Status Kerja'].filter(Boolean).join('\n'), alarms: [] });
  }
  return out;
}
let calTimer = null, calBusy = false;
function debounceCal() { clearTimeout(calTimer); calTimer = setTimeout(syncCalendar, 2000); }
async function syncCalendar(manual) {
  if (!calOn()) { if (manual) toast('Hidupkan Kalendar Android di Tetapan dahulu'); return null; }
  if (calBusy) { debounceCal(); return null; }
  calBusy = true;
  const r = await nAsync('calendarSync', JSON.stringify(calItems()));
  calBusy = false;
  if (manual) toast(r.ok ? `Kalendar Android: ${r.added} baru, ${r.updated} dikemas kini, ${r.removed} dibuang` : 'Kalendar gagal: ' + r.error, 4000);
  return r;
}
window.__onCalPerm = () => { if (N.calendarPermission()) { P.set('cal_on', '1'); toast('Kebenaran kalendar diberi'); syncCalendar(true); } else toast('Kebenaran kalendar ditolak'); const st = document.querySelector('#s_calst'); if (st) { document.querySelector('.sheetbg') && document.querySelector('.sheetbg').remove(); openSettings(); } };

/* status task */
const T0 = () => todayISO();
const isDone = t => t.status === 'DONE';
const isLate = t => !isDone(t) && t.due_date && t.due_date < T0();
function stateOf(t) { return isDone(t) ? 'done' : isLate(t) ? 'late' : 'ip'; }

/* mesyuarat */
function mAt(m) { const d = toDate(m.start_date || m.due_date); if (!d) return 0; const [h, mi] = (m.meeting_time || '09:00').split(':'); d.setHours(+h || 0, +mi || 0, 0, 0); return d.getTime(); }
function mEnd(m) { if (m.end_time) { const d = toDate(m.start_date); const [h, mi] = m.end_time.split(':'); d.setHours(+h, +mi); if (d.getTime() > mAt(m)) return d.getTime(); } return mAt(m) + 3600e3; }
const mPast = m => isDone(m) || mEnd(m) < Date.now();
const mToday = m => (m.start_date === T0()) && !mPast(m);
const upcoming = () => meetings().filter(m => !mPast(m)).sort((a, b) => mAt(a) - mAt(b));

/* ================= CLOUD SYNC (Nextcloud public share, WebDAV) ================= */
const DEFAULT_URL = 'https://box.fhsbatwork.com.my/s/m5QKficRKte2ePg';
const OLD_URL = 'https://box.fhsbatwork.com.my/s/S3TtfL7jjxYDd9B';
const DEFAULT_FILE = 'status_kerja.csv';
const cfg = () => ({ url: P.get('cloud_url') || DEFAULT_URL, pass: P.get('cloud_pass'), file: P.get('cloud_file') || DEFAULT_FILE });
function parseShare(url) {
  const m = /^(https?:\/\/[^\/\s]+)(\/[^\s]*?)?\/(?:index\.php\/)?s\/([A-Za-z0-9]+)/.exec(String(url).trim());
  return m ? { base: m[1] + (m[2] || ''), token: m[3] } : null;
}
function targets(c) {
  const s = parseShare(c.url); if (!s) throw new Error('Link share tidak sah (contoh: https://server/s/TOKEN)');
  const f = encodeURIComponent(c.file);
  const auth = 'Basic ' + b64(s.token + ':' + (c.pass || ''));
  const anon = c.pass ? 'Basic ' + b64('anonymous:' + c.pass) : null;
  return [
    { key: 'folder-webdav', url: `${s.base}/public.php/webdav/${f}`, auth },
    { key: 'folder-dav', url: `${s.base}/public.php/dav/files/${s.token}/${f}`, auth: anon },
    { key: 'file-webdav', url: `${s.base}/public.php/webdav/`, auth, file: true },
    { key: 'file-dav', url: `${s.base}/public.php/dav/files/${s.token}`, auth: anon, file: true },
  ];
}
const hdr = t => JSON.stringify(Object.assign({ 'X-Requested-With': 'XMLHttpRequest' }, t.auth ? { Authorization: t.auth } : {}));
const looksHtml = b => /^\s*</.test(b || '') || /<html|<d:multistatus|WebDAV interface|WebDAV clients/i.test((b || '').slice(0, 600));
/* Pastikan kandungan benar-benar CSV Status Kerja (bukan mesej "This is the WebDAV interface" untuk folder) */
function looksCsv(b) {
  if (looksHtml(b)) return false;
  const first = String(b || '').replace(/^﻿/, '').split(/\r?\n/)[0].toLowerCase();
  return /(^|[,;"])\s*(title|tugasan|task|tajuk|project|projek)\s*("|[,;]|$)/.test(first);
}
let netLog = [];
function httpErr(r) {
  if (!r.status) return 'Tiada sambungan ke server' + (r.error ? ` (${r.error})` : '');
  if (r.status === 401) return 'Kata laluan share salah / share perlukan kata laluan (isi di Tetapan)';
  if (r.status === 403) return "Share tiada kebenaran edit — aktifkan 'Allow upload and editing'";
  if (r.status === 404) return 'Link share tidak dijumpai (404)';
  if (r.status === 409) return 'Laluan fail tidak sah dalam share (HTTP 409)';
  return `Server tidak sokong WebDAV share (HTTP ${r.status})`;
}
const diag = () => netLog.length ? ' [' + netLog.join(' · ') + ']' : '';
async function cloudRead(c) {
  netLog = [];
  const ts = targets(c); const cached = P.get('cloud_target_' + c.url);
  if (cached) ts.sort((a, b) => (b.key === cached) - (a.key === cached));
  let createAt = null, emptyFile = null, lastErr = null;
  for (const t of ts) {
    const r = await nAsync('http', 'GET', t.url, hdr(t), '');
    netLog.push(`${t.key} GET ${r.status || 'ERR'}`);
    if (!r.status) throw new Error(httpErr(r));
    if (r.status === 200 && (t.file ? looksCsv(r.body) : !looksHtml(r.body))) return { t, exists: true, body: r.body };
    // share fail tunggal yang masih kosong
    if (r.status === 200 && t.file && !String(r.body || '').trim() && !emptyFile) emptyFile = t;
    if (r.status === 404 && !t.file && !createAt) createAt = t;
    if (r.status !== 200 && r.status !== 404) lastErr = r;
  }
  if (createAt) return { t: createAt, exists: false, body: '' };
  if (emptyFile) return { t: emptyFile, exists: false, body: '' };
  if (lastErr && lastErr.status === 401) throw new Error(httpErr(lastErr) + diag());
  throw new Error((lastErr ? httpErr(lastErr) : 'Fail CSV tidak dijumpai dan tidak boleh dicipta') + diag());
}
async function cloudWrite(c, read, csv) {
  // cuba sasaran yang dipilih dahulu, kemudian semua laluan lain (folder dahulu)
  const order = [read.t, ...targets(c).filter(t => t.key !== read.t.key)];
  let last = null, auth = null;
  for (const t of order) {
    const r = await nAsync('http', 'PUT', t.url, JSON.stringify(Object.assign(JSON.parse(hdr(t)), { 'Content-Type': 'text/csv; charset=utf-8' })), csv);
    netLog.push(`${t.key} PUT ${r.status || 'ERR'}`);
    if (r.status >= 200 && r.status < 300) { P.set('cloud_target_' + c.url, t.key); return; }
    if (!r.status) { last = r; break; }
    if (r.status === 401 || r.status === 403) auth = auth || r;
    last = r;
  }
  P.set('cloud_target_' + c.url, '');
  throw new Error('Gagal simpan CSV: ' + httpErr(auth || last || {}) + diag());
}
function mergeLists(local, remote) {
  const m = new Map();
  for (const r of remote) m.set(String(r.id), r);
  for (const l of local) { const r = m.get(String(l.id)); if (!r || (+l.updated || 0) >= (+r.updated || 0)) m.set(String(l.id), l); }
  return [...m.values()];
}
let syncing = false, syncAgain = false, syncTimer = null;
function debounceSync() { clearTimeout(syncTimer); syncTimer = setTimeout(sync, 1500); }
function setSyncLine(cls, text) { const el = $('#syncline'); el.className = 'syncline ' + cls; el.textContent = text; }
async function sync(manual) {
  if (syncing) { syncAgain = true; return; }
  syncing = true; $('#btnSync').classList.add('spin'); setSyncLine('busy', '☁ Sync...');
  try {
    const c = cfg();
    const rd = await cloudRead(c);
    let remote = rd.exists ? parseCsv(rd.body) : [];
    if (!rd.exists && !P.get('migrated_old') && c.url !== OLD_URL) {
      const keepLog = netLog.slice();
      try { const old = await cloudRead({ url: P.get('old_url') || OLD_URL, pass: P.get('old_pass'), file: DEFAULT_FILE }); if (old.exists) { remote = mergeLists(parseCsv(old.body), remote); toast(`Data lama diimport (${remote.length} rekod)`); } } catch (e) { console.log('old import', e.message); }
      netLog = keepLog;
      P.set('migrated_old', '1');
    }
    loadLocal();
    DB = mergeLists(DB, remote); saveLocal();
    const csv = toCsv(DB);
    if (!rd.exists || csv.replace(/\r/g, '') !== String(rd.body).replace(/\r/g, '')) await cloudWrite(c, rd, csv);
    P.set('last_sync', String(Date.now())); P.set('last_sync_err', '');
    setSyncLine('', `☁ Sync OK ${hm(Date.now())}`);
    if (manual) toast('Sync berjaya');
    scheduleNative(); render(); debounceCal();
    setTimeout(flushUploads, 1000);
  } catch (e) {
    P.set('last_sync_err', e.message);
    setSyncLine('err', `☁ Sync gagal: ${e.message}`);
    if (manual) toast('Sync gagal: ' + e.message, 4000);
  } finally {
    syncing = false; $('#btnSync').classList.remove('spin');
    if (syncAgain) { syncAgain = false; setTimeout(sync, 400); }
  }
}

/* ================= PERINGATAN ================= */
function scheduleNative() {
  const list = meetings().filter(m => mAt(m) > Date.now()).map(m => ({ id: m.id, title: m.title, date: m.start_date, time: m.meeting_time || '09:00', location: m.location || '', deleted: 0 }));
  nCall('scheduleReminders', JSON.stringify(list));
  P.set('skip_ids', JSON.stringify(skipped().map(m => m.id)));
  updateWidget();
}
function acked() { try { return new Set(JSON.parse(P.get('acked_reminders') || '[]')); } catch (e) { return new Set(); } }
function ack(key) { const a = [...acked(), key].slice(-500); P.set('acked_reminders', JSON.stringify(a)); nCall('ackPopup', key); }
const snoozed = {};
let popupOpen = false;
function dueReminders() {
  const A = acked(), now = Date.now(), out = [];
  let q = []; try { q = JSON.parse(N ? N.getPopupQueue() : '[]'); } catch (e) { }
  const sk = new Set(skipped().map(m => m.id));
  for (const o of q) if (!A.has(o.key) && !sk.has(o.id)) out.push({ key: o.key, id: o.id, kind: o.kind, title: o.title, location: o.location, at: o.meetingAt });
  for (const m of meetings()) {
    const at = mAt(m); if (!at || at < now || isDone(m)) continue;
    const k5 = m.id + '|5H', k1 = m.id + '|1D';
    if (now >= at - 5 * 3600e3) { if (!A.has(k5)) out.push({ key: k5, id: m.id, kind: '5H', title: m.title, location: m.location, at, also: k1 }); }
    else if (now >= at - 864e5 && !A.has(k1)) out.push({ key: k1, id: m.id, kind: '1D', title: m.title, location: m.location, at });
  }
  const seen = new Set();
  return out.filter(o => !seen.has(o.key) && seen.add(o.key) && !(snoozed[o.key] > now));
}
function checkReminders() { if (popupOpen) return; const d = dueReminders(); if (d.length) showReminder(d[0]); }
const BELL_SVG = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M18 16v-5a6 6 0 1 0-12 0v5l-2 2h16z"/><path d="M10 21a2 2 0 0 0 4 0"/></svg>';
function showReminder(r) {
  popupOpen = true;
  const d = new Date(r.at);
  const when = `${HARI[d.getDay()]}, ${dmy(iso(d))} · ${hm(r.at)}`;
  const kind = r.kind === '1D' ? '1 HARI LAGI' : '5 JAM LAGI';
  const el = document.createElement('div'); el.className = 'popbg';
  el.innerHTML = `<div class="popcard">
    <div class="bellic">${BELL_SVG}</div>
    <h3>Peringatan Mesyuarat</h3>
    <div class="kind">${kind}</div>
    <div class="mt">${esc(r.title)}</div>
    <p>${esc(when)}<br><span style="color:#F2B807">${esc(countdown(r.at - Date.now()))}</span>${r.location ? `<br>📍 ${esc(r.location)}` : ''}</p>
    <button class="go">Ketik untuk tutup</button>
    <div class="sub2"><button data-a="view">Lihat butiran</button><button data-a="snz">Tunda 10 min</button></div>
  </div>`;
  const close = (doAck) => { if (doAck) { ack(r.key); if (r.also) ack(r.also); } el.remove(); popupOpen = false; setTimeout(checkReminders, 400); };
  el.querySelector('.go').onclick = () => close(true);
  el.querySelector('[data-a=view]').onclick = () => { close(true); const m = DB.find(x => x.id === r.id); if (m) openMeetingEditor(m); };
  el.querySelector('[data-a=snz]').onclick = () => { snoozed[r.key] = Date.now() + 600e3; close(false); };
  $('#popups').appendChild(el);
}

/* ================= EMEL → MESYUARAT ================= */
function similar(a, b) { a = String(a || '').toLowerCase().replace(/[^a-z0-9]/g, ''); b = String(b || '').toLowerCase().replace(/[^a-z0-9]/g, ''); return a && b && (a.includes(b) || b.includes(a)); }
function mergeMeetings(list, source) {
  let added = 0, updated = 0, cancelled = 0, moved = 0; const map = [];
  for (const m of list || []) {
    const date = normDate(m.date); if (!date) continue;
    const time = normTime(m.start_time), seq = +m.ics_seq || 0;
    const ex = DB.find(t => t.id === m.id) || (m.ics_uid && DB.find(t => t.ics_uid && t.ics_uid === m.ics_uid))
      || DB.find(t => t.type === 'meeting' && !t.deleted && t.start_date === date && similar(t.title, m.title));
    // jemputan lama (SEQUENCE lebih rendah) tidak menimpa pindaan terkini
    if (ex && m.ics_uid && ex.ics_uid === m.ics_uid && seq < (+ex.ics_seq || 0)) continue;
    if (m.cancelled) {
      if (ex && !ex.deleted) { ex.deleted = 1; ex.updated = Date.now(); ex.ics_seq = seq; cancelled++; nCall('ackPopup', ex.id + '|1D'); nCall('ackPopup', ex.id + '|5H'); }
      continue;
    }
    if (ex && ex.deleted && (!m.ics_uid || seq <= (+ex.ics_seq || 0))) continue; // dipadam manual: hanya jemputan pindaan baharu menghidupkan semula
    const userNotes = ex && ex.source === 'manual' ? ex.notes : '';
    const rec = {
      id: ex ? ex.id : (m.id || newId()), type: 'meeting', title: m.title || 'Mesyuarat',
      project: m.project || (ex && ex.project) || 'MESYUARAT', subproject: 'MESYUARAT',
      lead: m.organizer || (ex && ex.lead) || '', start_date: date, due_date: date, meeting_time: time || (ex && ex.meeting_time) || '',
      end_time: normTime(m.end_time), location: m.location || (ex && ex.location) || '',
      notes: (m.notes || (ex && ex.notes) || '') + (userNotes && m.notes && !String(m.notes).includes(userNotes) ? '\n\nNota saya:\n' + userNotes : ''),
      remark: m.wa_group ? 'WhatsApp: ' + m.wa_group : m.email_subject ? 'Emel: ' + m.email_subject : (ex && ex.remark) || '',
      status: ex && !ex.deleted ? ex.status : 'IN_PROGRESS', source: m.wa_group ? 'whatsapp' : m.ics_uid ? 'invite' : (source || 'email'), email_ref: m.email_ref || '',
      ics_uid: m.ics_uid || (ex && ex.ics_uid) || '', ics_seq: Math.max(seq, ex ? +ex.ics_seq || 0 : 0),
      deleted: 0, updated: Date.now(), done_date: ex ? ex.done_date : '',
    };
    if (ex) {
      if (ex.start_date !== rec.start_date || (ex.meeting_time || '') !== (rec.meeting_time || '')) {
        moved++;
        // tarikh/masa berubah -> peringatan baharu perlu dipapar semula
        try { const a = JSON.parse(P.get('acked_reminders') || '[]').filter(k => !k.startsWith(ex.id + '|')); P.set('acked_reminders', JSON.stringify(a)); } catch (e) { }
      }
      Object.assign(ex, rec); updated++;
    } else { DB.push(rec); added++; }
    map.push({ from: m.id, to: rec.id });
  }
  if (added || updated || cancelled) { saveLocal(); afterChange(); }
  for (const x of map) if (x.from && x.from !== x.to) nCall('copyEmailPreview', x.from, x.to);
  return { added, updated, cancelled, moved, map };
}
function absorbPending() {
  if (!N) return;
  let p = []; try { p = JSON.parse(N.takePendingMeetings() || '[]'); } catch (e) { }
  if (p.length) { const r = mergeMeetings(p, 'email'); const msg = mergeMsg(r); if (msg) toast((p.some(m => m.wa_group) ? '💬 WhatsApp: ' : '📧 ') + msg, 4000); }
}
function mergeMsg(r) {
  const a = [];
  if (r.added) a.push(`${r.added} mesyuarat baru`);
  if (r.moved) a.push(`${r.moved} dipinda (tarikh/masa)`);
  else if (r.updated) a.push(`${r.updated} dikemas kini`);
  if (r.cancelled) a.push(`${r.cancelled} dibatalkan`);
  return a.join(', ');
}
let scanning = false;
async function scanEmail(manual) {
  if (scanning) return; scanning = true;
  if (manual) toast(`Mengimbas semua emel ${(+P.get('imap_days') || 180) >= 180 ? '6 bulan' : (+P.get('imap_days') || 180) + ' hari'}… (imbasan pertama mungkin lama)`, 4000);
  const poll = setInterval(() => { const p = N ? N.getPref('scan_prog') : ''; const el = document.getElementById('mProg'); if (el) el.textContent = p ? `Mengimbas ${p}…` : ''; }, 1500);
  const r = await nAsync('scanEmail');
  clearInterval(poll); const pe = document.getElementById('mProg'); if (pe) pe.textContent = '';
  scanning = false;
  absorbPending();
  if (!r.ok) { if (manual) toast('Imbas emel gagal: ' + r.error, 4500); return r; }
  loadMails(true); if (TAB === 'emel') render(); syncMailBox(); setTimeout(() => runScamScan(false), 2000);
  if (manual) toast(`Imbas: ${r.scanned} emel · ${r.invites || 0} jemputan kalendar · ${r.found} mesyuarat${r.warning ? ' — ' + r.warning : ''}`, 5000);
  render();
  return r;
}
function maybeAutoScan() {
  if (!N || P.get('imap_auto') === '0' || !P.get('imap_host')) return;
  const last = +P.get('imap_last_scan') || 0, every = (+P.get('imap_interval') || 60) * 6e4;
  if (Date.now() - last > every) scanEmail(false);
}

/* ================= STATS ================= */
function stats() {
  const T = tasks(), today = T0(), in7 = addDays(today, 7), mon = today.slice(0, 7);
  const done = T.filter(isDone), late = T.filter(isLate), ip = T.filter(t => !isDone(t) && !isLate(t));
  const due7 = T.filter(t => !isDone(t) && t.due_date && t.due_date >= today && t.due_date <= in7).sort((a, b) => a.due_date.localeCompare(b.due_date));
  const projects = [...new Set(T.map(t => t.project || '(Tiada Projek)'))];
  const leads = [...new Set(T.map(t => t.lead).filter(Boolean))];
  const group = key => { const g = {}; for (const t of T) { const k = t[key] || (key === 'lead' ? '(Tiada Lead)' : '(Tiada Projek)'); (g[k] = g[k] || { n: k, total: 0, done: 0, late: 0 }); g[k].total++; if (isDone(t)) g[k].done++; if (isLate(t)) g[k].late++; } return Object.values(g).sort((a, b) => b.total - a.total); };
  return { T, done, late, ip, due7, projects, leads, byProject: group('project'), byLead: group('lead'), doneMonth: done.filter(t => (t.done_date || '').startsWith(mon)) };
}
function updateWidget() {
  const s = stats(), nx = upcoming()[0];
  // v5.23: widget papar senarai HARI INI (seperti Kalendar): mesyuarat + tugasan aktif. Data 14 hari supaya widget betul bila hari bertukar.
  const from = T0(), to = addDays(T0(), 14);
  const mt = meetings().filter(m => !m.deleted && m.start_date >= from && m.start_date <= to).sort((a, b) => mAt(a) - mAt(b)).slice(0, 60)
    .map(m => ({ d: m.start_date, t: m.meeting_time || '', title: m.title || 'Mesyuarat', loc: m.location || '', at: mAt(m) }));
  const tk = tasks().filter(t => !t.deleted && ((t.start_date || t.due_date || '') <= to) && ((t.due_date || t.start_date || '') >= from || !isDone(t)))
    .slice(0, 120).map(t => ({ title: t.title || '', p: t.project || '', l: t.lead || '', s: t.start_date || '', e: t.due_date || '', done: isDone(t) ? 1 : 0 }));
  // v5.24: titik kalendar (bulan lepas → 2 bulan depan): m=mesyuarat, d=due, l=lewat, s=siap
  const cal = {}, c0 = addDays(T0(), -45), c1 = addDays(T0(), 75);
  const fl = (k, f) => { if (k && k >= c0 && k <= c1 && !(cal[k] || '').includes(f)) cal[k] = (cal[k] || '') + f; };
  tasks().filter(t => !t.deleted).forEach(t => fl(t.due_date, isDone(t) ? 's' : isLate(t) ? 'l' : 'd'));
  meetings().filter(m => !m.deleted).forEach(m => fl(m.start_date, 'm'));
  nCall('updateWidget', JSON.stringify({ done: s.done.length, total: s.T.length, late: s.late.length, due7: s.due7.length, next: nx ? `${nx.title} · ${dmy(nx.start_date)} ${nx.meeting_time || ''}` : '', mt, tk, cal }));
}

/* ================= RENDER ================= */
let TAB = 'dashboard', FILTER = 'all', QUERY = '', CALM = null, CALSEL = null, DONEBY = 'proj', ARANGE = 30;
const SUB = { dashboard: 'DASHBOARD', analisis: 'ANALISIS', projek: 'PROJEK', emel: 'EMEL', kalendar: 'KALENDAR', siap: 'TELAH SELESAI' };
function render() {
  $('#subtitle').textContent = '// ' + SUB[TAB];
  document.querySelectorAll('#tabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === TAB));
  const v = $('#view');
  v.innerHTML = ({ dashboard: vDashboard, analisis: vAnalisis, projek: vProjek, emel: vEmel, kalendar: vKalendar, siap: vSiap }[TAB])();
  bindView();
}
function donut(parts, size = 150, stroke = 22) {
  const r = (size - stroke) / 2, C = 2 * Math.PI * r, tot = parts.reduce((a, p) => a + p.v, 0);
  let off = 0, segs = '';
  if (!tot) segs = `<circle cx="${size / 2}" cy="${size / 2}" r="${r}" fill="none" stroke="#1B2A4A" stroke-width="${stroke}"/>`;
  for (const p of parts) { if (!p.v) continue; const len = C * p.v / tot; segs += `<circle cx="${size / 2}" cy="${size / 2}" r="${r}" fill="none" stroke="${p.c}" stroke-width="${stroke}" stroke-dasharray="${len} ${C - len}" stroke-dashoffset="${-off}"/>`; off += len; }
  return `<svg viewBox="0 0 ${size} ${size}"><circle cx="${size / 2}" cy="${size / 2}" r="${r + stroke / 2 + 4}" fill="none" stroke="rgba(255,176,32,.18)" stroke-width="6"/>${segs}</svg>`;
}
const pillFor = st => ({ done: '<span class="pill dn"><i></i>DONE</span>', late: '<span class="pill lt"><i></i>LEWAT</span>', ip: '<span class="pill ip"><i></i>IN PROGRESS</span>' })[st];

function vDashboard() {
  const s = stats(), tot = s.T.length, pct = tot ? Math.round(s.done.length * 100 / tot) : 0;
  const up = upcoming(), nx = up[0], now = Date.now();
  const wkEnd = addDays(T0(), 7), mon = T0().slice(0, 7);
  const nToday = up.filter(m => m.start_date === T0()).length, mWeek = up.filter(m => m.start_date <= wkEnd).length;
  const mMonth = meetings().filter(m => (m.start_date || '').startsWith(mon)).length;
  const d = new Date();
  const TP = tasks().filter(t => !isDone(t));
  return `
  ${TP.length ? `<div class="panel cy"><div class="ptitle">Timeplan</div>${timePlan(TP)}</div>` : ''}
  <div class="panel cy">
    <div class="ptitle">Ringkasan · ${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()}</div>
    <div class="split2">
      <div class="col">
        <div class="ptitle" style="font-size:11px;color:var(--dim);margin-bottom:6px">TUGASAN</div>
        <div class="donutwrap">
          <div class="donut">${donut([{ v: s.done.length, c: '#22E39B' }, { v: s.ip.length, c: '#FFB020' }, { v: s.late.length, c: '#FF3B5C' }])}
            <div class="lbl"><div class="pct">${pct}%</div><div class="cap">SIAP</div></div></div>
          <div class="legend">
            <div class="row"><i class="dot" style="background:var(--green)"></i><span class="nm">Done</span><b class="v" style="color:var(--green)">${s.done.length}</b></div>
            <div class="row"><i class="dot" style="background:var(--amber)"></i><span class="nm">In Progress</span><b class="v" style="color:var(--amber)">${s.ip.length}</b></div>
            <div class="row"><i class="dot" style="background:var(--red)"></i><span class="nm">Lewat</span><b class="v" style="color:var(--red)">${s.late.length}</b></div>
            <div class="row"><i class="dot" style="background:var(--cyan)"></i><span class="nm">Jumlah</span><b class="v" style="color:var(--cyan)">${tot}</b></div>
          </div>
        </div>
      </div>
      <div class="col vdiv mtgsum">
        <div class="ptitle" style="font-size:11px;color:var(--amber);margin-bottom:6px">MESYUARAT</div>
        <div><span class="big">${up.length}</span> <span style="color:var(--dim);font-size:13px">akan datang</span></div>
        ${nx ? `<div class="nx" data-mid="${esc(nx.id)}"><div class="t">${esc(nx.title)}</div>
            <div class="w">${HARI[new Date(mAt(nx)).getDay()]}, ${dmy(nx.start_date)} · ${esc(nx.meeting_time || '--:--')}</div>
            <div class="c">⏱ ${countdown(mAt(nx) - now)}</div></div>`
      : `<div class="nx"><div class="w" style="color:var(--dim)">Tiada mesyuarat akan datang</div></div>`}
        <div class="minis"><div class="mini"><b style="color:var(--pink)">${nToday}</b><span>HARI INI</span></div>
          <div class="mini"><b style="color:var(--amber)">${mWeek}</b><span>7 HARI</span></div>
          <div class="mini"><b style="color:var(--cyan)">${mMonth}</b><span>BULAN INI</span></div></div>
      </div>
    </div>
  </div>
  <div class="kpis">
    <div class="kpi" style="border-color:var(--cyan)"><b style="color:var(--cyan)">${s.projects.length}</b><span>PROJEK</span></div>
    <div class="kpi" style="border-color:var(--pink)"><b style="color:var(--pink)">${s.leads.length}</b><span>LEAD</span></div>
    <div class="kpi" style="border-color:var(--amber)"><b style="color:var(--amber)">${s.due7.length}</b><span>DUE 7 HARI</span></div>
    <div class="kpi" style="border-color:var(--green)"><b style="color:var(--green)">${s.doneMonth.length}</b><span>SIAP BULAN INI</span></div>
  </div>
  <div class="split2 dashsplit">
    <div class="col">
    <div class="panel cy"><div class="ptitle">Progress Projek</div>
      ${s.byProject.length ? s.byProject.map(p => `<div class="prow"><div class="top"><span class="n">${esc(p.n)}</span><span class="f" style="color:var(--cyan)">${p.done}/${p.total}&nbsp;&nbsp;${Math.round(p.done * 100 / p.total)}%</span></div><div class="bar"><i style="width:${p.done * 100 / p.total}%"></i></div></div>`).join('') : '<div class="empty">Tiada data</div>'}
    </div>
    </div>
    <div class="col">
    <div class="panel am"><div class="ptitle">Due 7 Hari</div>
      ${s.due7.length ? s.due7.map(t => `<div class="li" data-tid="${esc(t.id)}"><i class="d" style="background:var(--amber)"></i><div class="b"><div class="t">${esc(t.title)}</div><div class="s">${esc(t.project)} · ${esc(t.subproject || '-')} · ${esc(t.lead || '-')}</div></div><span class="r" style="color:var(--amber)">${daysBetween(T0(), t.due_date)}h</span></div>`).join('') : '<div class="empty">Tiada task due minggu ini</div>'}
    </div>
    </div>
  </div>
  <div class="panel pk"><div class="ptitle">Prestasi Lead</div>
    ${s.byLead.length ? s.byLead.map(p => `<div class="prow"><div class="top"><span class="n">${esc(p.n)}</span><span class="f" style="color:var(--pink)">${p.done}/${p.total}&nbsp;&nbsp;${Math.round(p.done * 100 / p.total)}%</span></div><div class="bar pk"><i style="width:${p.done * 100 / p.total}%"></i></div></div>`).join('') : '<div class="empty">Tiada lead</div>'}
  </div>
  <div class="panel rd"><div class="ptitle">Lewat</div>
    ${s.late.length ? s.late.map(t => `<div class="li" data-tid="${esc(t.id)}"><i class="d" style="background:var(--red)"></i><div class="b"><div class="t">${esc(t.title)}</div><div class="s">${esc(t.project)} · ${esc(t.lead || '-')} · due ${dmy(t.due_date)}</div></div><span class="r" style="color:var(--red)">${daysBetween(t.due_date, T0())}h</span></div>`).join('') : '<div class="empty">Tiada task lewat ✓</div>'}
  </div>
  <div class="panel am"><div class="ptitle"><span class="grow">Mesyuarat Akan Datang</span><small>🔔 1 hari & 5 jam sebelum</small></div>
    ${up.length ? up.slice(0, 12).map(m => mtgRow(m)).join('') : '<div class="empty">Tiada mesyuarat. Tekan + → Mesyuarat / Tampal emel</div>'}
  </div>`;
}
const srcBadge = m => (m.skip ? '<span class="src skipb">TIDAK TERLIBAT</span>' : '') + (m.source === 'invite' ? '<span class="src inv">JEMPUTAN</span>' : m.source === 'email' ? '<span class="src">EMEL</span>' : m.source === 'whatsapp' ? '<span class="src wa">WHATSAPP</span>' : '');
function mtgRow(m) {
  const at = mAt(m), d = new Date(at), now = Date.now(), A = acked();
  const b1 = at - 864e5, b5 = at - 5 * 3600e3;
  const bell = (k, t, lbl) => `<span class="bell ${t > now ? 'on' : ''}">${t > now ? '🔔' : (A.has(m.id + '|' + k) ? '✓' : '·')} ${lbl}</span>`;
  return `<div class="li" data-mid="${esc(m.id)}">
    <div class="mtime" style="margin:0"><div class="dbox"><b>${pad(d.getDate())}</b><span>${BLN3[d.getMonth()]}</span></div></div>
    <div class="b"><div class="t">${esc(m.title)}${srcBadge(m)}</div>
      <div class="s">${HARI[d.getDay()]} · ${esc(m.meeting_time || '--:--')}${m.end_time ? '–' + esc(m.end_time) : ''}${m.location ? ' · 📍 ' + esc(m.location) : ''}</div>
      <div class="bells">${bell('1D', b1, '1 hari')}${bell('5H', b5, '5 jam')}<span class="bell" style="color:var(--cyan)">⏱ ${countdown(at - now)}</span></div></div></div>`;
}

/* ---------- PROJEK: kiri = selain mesyuarat, kanan = mesyuarat ---------- */
function match(t) {
  if (!QUERY) return true;
  const q = QUERY.toLowerCase();
  return [t.title, t.project, t.subproject, t.lead, t.notes, t.remark, t.location].some(x => String(x || '').toLowerCase().includes(q));
}
function taskCard(t) {
  const st = stateOf(t);
  return `<div class="card ${st}" data-tid="${esc(t.id)}">
    <div class="row1"><div class="ttl">${esc(t.title)}</div><button class="cb ${isDone(t) ? 'on' : ''}" data-toggle="${esc(t.id)}">${isDone(t) ? '✓' : ''}</button></div>
    ${t.lead ? `<div class="lead">Lead: ${esc(t.lead)}</div>` : ''}
    <div class="dates">${dmy(t.start_date)} &nbsp;→&nbsp; ${dmy(t.due_date)}${isDone(t) && t.done_date ? ` · SIAP: ${dmy(t.done_date)}` : ''}</div>
    ${t.notes ? `<div class="note">Noted: ${esc(t.notes)}</div>` : ''}
    ${t.remark ? `<div class="rem">Remark: ${esc(t.remark)}</div>` : ''}
    ${updSummary(t)}
    ${pillFor(st)}
  </div>`;
}
function mtgCard(m) {
  const at = mAt(m), d = new Date(at), past = mPast(m), today = mToday(m);
  const pill = past ? '<span class="pill ps"><i></i>SELESAI</span>' : today ? '<span class="pill td"><i></i>HARI INI</span>' : '<span class="pill up"><i></i>AKAN DATANG</span>';
  return `<div class="card mtg ${past ? 'past' : ''} ${today ? 'today' : ''}" data-mid="${esc(m.id)}">
    <div class="row1"><div class="ttl">${esc(m.title)}${srcBadge(m)}</div></div>
    ${m.lead ? `<div class="lead">Pengerusi: ${esc(m.lead)}</div>` : ''}
    <div class="mtime"><div class="dbox"><b>${pad(d.getDate())}</b><span>${BLN3[d.getMonth()]} ${String(d.getFullYear()).slice(2)}</span></div>
      <div class="tx">${HARI[d.getDay()]}<br>${esc(m.meeting_time || '--:--')}${m.end_time ? ' – ' + esc(m.end_time) : ''}</div></div>
    ${m.location ? `<div class="note">📍 ${esc(m.location)}</div>` : ''}
    ${m.project && m.project !== 'MESYUARAT' ? `<div class="rem">Projek: ${esc(m.project)}</div>` : ''}
    ${m.notes ? `<div class="agenda"><b>AGENDA</b>${esc(m.notes)}</div>` : ''}
    ${!past && !m.skip ? `<div class="bells"><span class="bell ${at - 864e5 > Date.now() ? 'on' : ''}">🔔 1 hari</span><span class="bell ${at - 5 * 3600e3 > Date.now() ? 'on' : ''}">🔔 5 jam</span></div>` : ''}
    ${updSummary(m)}
    ${pill}
  </div>`;
}
/* Lajur kiri: task dikumpul ikut projek -> subprojek */
function groupByProject(T) {
  const byP = {};
  for (const t of T) { const p = t.project || '(Tiada Projek)', sp = t.subproject || 'Umum'; ((byP[p] = byP[p] || {})[sp] = byP[p][sp] || []).push(t); }
  const allT = tasks();
  return Object.keys(byP).sort().map(p => {
    const inP = allT.filter(t => (t.project || '(Tiada Projek)') === p), dn = inP.filter(isDone).length;
    return `<div class="projcard"><div class="top"><span class="nm">${esc(p)}</span><span class="f">${dn}/${inP.length}</span></div><div class="bar"><i style="width:${inP.length ? dn * 100 / inP.length : 0}%"></i></div></div>` +
      Object.keys(byP[p]).sort().map(sp => `<div class="subhead">${esc(sp.toUpperCase())} &nbsp;[${byP[p][sp].length}]</div>` +
        byP[p][sp].map(taskCard).join('')).join('');
  }).join('');
}
const searchBox = ph => `<div class="search"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4"><circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5L21 21"/></svg>
    <input id="q" placeholder="${ph}" value="${esc(QUERY)}"></div>`;

/* ---------- TIMEPLAN (v5.26): Gantt mingguan Isnin–Ahad, milestone = projek, bar = tugasan ---------- */
let PVIEW = '', tpScroll = null;
function isoWeek(d) { const t = new Date(d); t.setDate(t.getDate() + 3 - ((t.getDay() + 6) % 7)); const y1 = new Date(t.getFullYear(), 0, 4); return 1 + Math.round(((t - y1) / 864e5 - 3 + ((y1.getDay() + 6) % 7)) / 7); }
/* v5.30: paparan MINGGUAN — tekan kolum minggu dalam Timeplan */
function weekHtml(monIso) {
  const mon = toDate(monIso), sun = toDate(addDays(monIso, 6)), today = T0(), DAY = 864e5;
  const dm = d => `${pad(d.getDate())}/${pad(d.getMonth() + 1)}`;
  const days = [...Array(7)].map((_, i) => addDays(monIso, i));
  const HR = ['ISN', 'SEL', 'RAB', 'KHA', 'JUM', 'SAB', 'AHD'];
  const col = `background-image:repeating-linear-gradient(90deg,transparent 0 calc(100%/7 - 1px),rgba(46,196,166,.18) calc(100%/7 - 1px) calc(100%/7))`;
  const ti = days.indexOf(today), nowLine = ti >= 0 ? `<i class="tp-now" style="left:calc(${(ti + .5) * 100 / 7}% - 1px)"></i>` : '';
  const rows = tasks().map(t => { const a = toDate(t.start_date || t.due_date), b = toDate(t.due_date || t.start_date); if (!a || !b) return null; const s0 = a <= b ? a : b, e0 = a <= b ? b : a; return s0 <= sun && e0 >= mon ? { t, s: s0, e: e0 } : null; }).filter(Boolean);
  const M = meetings().filter(m => !m.deleted && m.start_date >= monIso && m.start_date <= days[6]).sort((a, b) => mAt(a) - mAt(b));
  const byP = {}; rows.forEach(r => { const p = r.t.project || '(Tiada Projek)'; (byP[p] = byP[p] || []).push(r); });
  const body = Object.keys(byP).sort().map(p => `<div class="tp-row ph"><div class="tp-lbl wl">▣ ${esc(p)}</div><div class="tp-trk wt" style="${col}">${nowLine}</div></div>` +
    byP[p].sort((a, b) => a.s - b.s).map(r => {
      const cs = r.s < mon ? mon : r.s, ce = r.e > sun ? sun : r.e, i0 = Math.round((cs - mon) / DAY), i1 = Math.round((ce - mon) / DAY);
      const st = isDone(r.t) ? 'done' : isLate(r.t) ? 'late' : 'ip';
      return `<div class="tp-row" data-wtid="${esc(r.t.id)}"><div class="tp-lbl wl">${esc(r.t.title)}${r.t.lead ? `<small>${esc(r.t.lead)}</small>` : ''}</div>
        <div class="tp-trk wt" style="${col}">${nowLine}<div class="tp-bar ${st}" style="left:calc(${i0 * 100 / 7}% + 2px);width:calc(${(i1 - i0 + 1) * 100 / 7}% - 4px)"><span>${r.s < mon ? '◂ ' : ''}${dm(r.s)} – ${dm(r.e)}${r.e > sun ? ' ▸' : ''}</span></div></div></div>`;
    }).join('')).join('');
  const mrow = M.length ? `<div class="tp-row ph"><div class="tp-lbl wl">◷ MESYUARAT</div><div class="tp-trk wt" style="${col}">${nowLine}</div></div>
    <div class="tp-row"><div class="tp-lbl wl" style="color:var(--dim)">${M.length} mesyuarat</div><div class="tp-trk wt wm" style="${col}">${days.map((d, i) => `<div class="wday">${M.filter(m => m.start_date === d).map(m => `<div class="wmt" data-wmid="${esc(m.id)}"><b>${esc(m.meeting_time || '--:--')}</b>${esc(m.title)}</div>`).join('')}</div>`).join('')}</div></div>` : '';
  return `<div class="wknav"><button class="btn ghost" data-wnav="-7">‹ Minggu lepas</button><button class="btn ghost" data-wnav="0">Minggu ini</button><button class="btn ghost" data-wnav="7">Minggu depan ›</button></div>
  <div class="tp wk"><div class="tp-row wkr"><div class="tp-lbl wl">M${isoWeek(mon)}<br><small>${dm(mon)} – ${dm(sun)}</small></div><div class="tp-trk wt" style="display:flex">${days.map((d, i) => `<div class="tp-wk ${d === today ? 'cur' : ''}" style="flex:1"><b>${HR[i]}</b><span>${dm(toDate(d))}</span></div>`).join('')}</div></div>
  ${body || ''}${mrow}${!body && !mrow ? '<div class="empty" style="padding:20px">Tiada tugasan atau mesyuarat pada minggu ini.</div>' : ''}
  <div class="tp-lg"><span><i style="background:var(--cyan)"></i>In progress</span><span><i style="background:var(--red)"></i>Lewat</span><span><i style="background:var(--green)"></i>Siap</span><span>◂ ▸ bersambung minggu lain</span></div></div>`;
}
function openWeek(monIso) {
  let cur = monIso;
  const title = () => `PAPARAN MINGGUAN · ${dmy(cur)} – ${dmy(addDays(cur, 6))}`;
  openSheet(title(), '<div class="wkbody"></div>', (sh, close) => {
    const draw = () => {
      sh.querySelector('h2').firstChild.textContent = title();
      const b = sh.querySelector('.wkbody'); b.innerHTML = weekHtml(cur);
      b.querySelectorAll('[data-wnav]').forEach(x => x.onclick = () => { const k = +x.dataset.wnav; if (!k) { const t = toDate(T0()); t.setDate(t.getDate() - ((t.getDay() + 6) % 7)); cur = iso(t); } else cur = addDays(cur, k); draw(); });
      b.querySelectorAll('[data-wtid]').forEach(x => x.onclick = () => { const t = DB.find(z => z.id === x.dataset.wtid); if (t) { close(); openTaskEditor(t); } });
      b.querySelectorAll('[data-wmid]').forEach(x => x.onclick = () => { const t = DB.find(z => z.id === x.dataset.wmid); if (t) { close(); openMeetingEditor(t); } });
    };
    draw();
  }, 'wide');
}
function timePlan(T) {
  const W = 104, DW = W / 7, LBL = 132, DAY = 864e5;
  const rows = T.map(t => { const s = toDate(t.start_date || t.due_date), e = toDate(t.due_date || t.start_date); return s && e ? { t, s: s <= e ? s : e, e: s <= e ? e : s } : null; }).filter(Boolean);
  const noDate = T.length - rows.length;
  if (!rows.length) return '<div class="empty">Tiada tugasan bertarikh untuk dipaparkan dalam timeplan.</div>';
  const today = toDate(T0());
  let min = new Date(Math.min(today, ...rows.map(r => r.s))), max = new Date(Math.max(today, ...rows.map(r => r.e)));
  const start = new Date(min); start.setDate(start.getDate() - ((start.getDay() + 6) % 7)); // Isnin
  let weeks = Math.ceil(((max - start) / DAY + 1) / 7); weeks = Math.min(Math.max(weeks, 4), 78);
  const span = weeks * W, x = d => Math.round((d - start) / DAY) * DW;
  const dm = d => `${pad(d.getDate())}/${pad(d.getMonth() + 1)}`;
  const wkNo = isoWeek;
  const grid = `background-image:repeating-linear-gradient(90deg,transparent 0 ${W - 1}px,rgba(212,175,55,.14) ${W - 1}px ${W}px)`;
  const todayLine = today >= start && x(today) <= span ? `<i class="tp-now" style="left:${x(today) + DW / 2}px"></i>` : '';
  // 1) garis masa mingguan
  let wk = '';
  for (let i = 0; i < weeks; i++) { const a = new Date(start); a.setDate(a.getDate() + i * 7); const b = new Date(a); b.setDate(b.getDate() + 6);
    const cur = today >= a && today <= b;
    wk += `<div class="tp-wk ${cur ? 'cur' : ''}" data-wk="${iso(a)}" style="width:${W}px"><b>${BLN3[a.getMonth()]} · M${wkNo(a)}</b><span>${dm(a)} – ${dm(b)}</span></div>`; }
  // 2) milestone = tajuk projek, pada tarikh tamat projek
  const byP = {}; rows.forEach(r => { const p = r.t.project || '(Tiada Projek)'; (byP[p] = byP[p] || []).push(r); });
  const ms = Object.keys(byP).map(p => ({ p, d: new Date(Math.max(...byP[p].map(r => r.e))) })).sort((a, b) => a.d - b.d);
  // susun bendera ikut aras supaya label tidak bertindih
  const ends = [], lvOf = ms.map(m => { const l = x(m.d) + DW / 2, w = Math.max(m.p.length * 8.5, 84) + 26; let k = ends.findIndex(e => e < l - 4); if (k < 0) { k = ends.length; ends.push(0); } ends[k] = l + w; return k; });
  const LV = Math.max(3, ends.length), LH = 34, MSH = LV * LH + 20;
  const flags = ms.map((m, i) => { const lv = lvOf[i], left = x(m.d) + DW / 2, top = lv * LH + 8;
    return `<div class="tp-ms ${m.d < today ? 'past' : ''}" style="left:${left}px;top:${top}px;height:${MSH - top}px"><i class="pole"></i><i class="flag"></i><div class="mt"><b>${esc(m.p)}</b><span>${dm(m.d)}/${m.d.getFullYear()}</span></div></div>`; }).join('');
  // 3) + 4) tajuk tugasan & bar tarikh mula–tamat, dikumpul ikut projek
  const body = Object.keys(byP).sort().map(p => {
    const R = byP[p].sort((a, b) => a.s - b.s), ps = new Date(Math.min(...R.map(r => r.s))), pe = new Date(Math.max(...R.map(r => r.e)));
    return `<div class="tp-row ph"><div class="tp-lbl" style="width:${LBL}px">▣ ${esc(p)}</div><div class="tp-trk" style="width:${span}px;${grid}">${todayLine}<i class="tp-pbar" style="left:${x(ps)}px;width:${x(pe) + DW - x(ps)}px"></i></div></div>` +
      R.map(r => { const st = isLate(r.t) ? 'late' : 'ip', w = Math.max(x(r.e) + DW - x(r.s), 6);
        return `<div class="tp-row" data-tid="${esc(r.t.id)}"><div class="tp-lbl" style="width:${LBL}px" title="${esc(r.t.title)}">${esc(r.t.title)}</div>
          <div class="tp-trk" style="width:${span}px;${grid}">${todayLine}<div class="tp-bar ${st}" style="left:${x(r.s)}px;width:${w}px"><span>${dm(r.s)} – ${dm(r.e)}</span></div></div></div>`; }).join('');
  }).join('');
  return `<div class="tp"><div class="tp-scroll" data-today="${Math.max(0, x(today) - 2 * W)}"><div style="width:${LBL + span}px">
    <div class="tp-row msr"><div class="tp-lbl" style="width:${LBL}px;height:${MSH}px">MILESTONE</div><div class="tp-trk" style="width:${span}px;height:${MSH}px">${flags}</div></div>
    <div class="tp-row wkr"><div class="tp-lbl" style="width:${LBL}px">MINGGU<br><small>Isnin – Ahad</small></div><div class="tp-trk" style="width:${span}px;display:flex">${wk}</div></div>
    ${body}
  </div></div>
  <div class="tp-lg"><span><i style="background:var(--cyan)"></i>In progress</span><span><i style="background:var(--red)"></i>Lewat</span><span><i class="f"></i>Milestone (tamat projek)</span><span><i style="background:var(--red);width:2px"></i>Hari ini</span>${noDate ? `<span>· ${noDate} tugasan tanpa tarikh</span>` : ''}</div></div>`;
}

/* PROJEK: hanya kerja yang belum selesai (task DONE & mesyuarat selesai dipindah ke tab Siap) */
function vProjek() {
  if (!['all', 'ip', 'late'].includes(FILTER)) FILTER = 'all';
  const chips = [['all', 'Semua'], ['ip', 'In Progress'], ['late', 'Lewat']];
  let T = tasks().filter(t => !isDone(t)).filter(match);
  if (FILTER === 'ip') T = T.filter(t => stateOf(t) === 'ip'); else if (FILTER === 'late') T = T.filter(isLate);
  T.sort((a, b) => (a.due_date || '9').localeCompare(b.due_date || '9'));
  let M = FILTER === 'late' ? [] : meetings().filter(m => !mPast(m)).filter(match).sort((a, b) => mAt(a) - mAt(b));
  const nDone = tasks().filter(isDone).length + meetings().filter(mPast).length;
  return `${searchBox('Cari projek, task, lead, mesyuarat...')}
  <div class="chips">${chips.map(([k, l]) => `<button class="chip ${FILTER === k ? 'on' : ''}" data-filter="${k}">${l}</button>`).join('')}
    ${nDone ? `<button class="chip" data-goto="siap" style="margin-left:auto;border-color:#1F6B4E;color:var(--green)">✓ ${nDone} selesai → Siap</button>` : ''}</div>
  ${T.length ? `<div class="panel cy" style="margin-bottom:14px"><div class="ptitle">Timeplan</div>${timePlan(T)}</div>` : ''}
  <div class="split2">
    <div class="col">
      <div class="colhead t">▣ TUGASAN <span class="cnt">${T.length}</span></div>
      ${groupByProject(T) || `<div class="empty">${tasks().length ? (QUERY || FILTER !== 'all' ? 'Tiada padanan.' : 'Semua task sudah siap ✓') : 'Belum ada task.<br>Tekan + untuk tambah.'}</div>`}
    </div>
    <div class="col vdiv">
      <div class="colhead m">◷ MESYUARAT <span class="cnt">${M.length}</span></div>
      ${(() => {
        // atas: daripada emel (termasuk jemputan kalendar & manual) · bawah: daripada group WhatsApp
        const ME = M.filter(m => m.source !== 'whatsapp'), MW = M.filter(m => m.source === 'whatsapp');
        return `<div class="mtgsec em"><div class="subhead" style="color:var(--amber)">📧 DARIPADA EMEL · AKAN DATANG [${ME.length}]</div>
          ${ME.length ? ME.map(mtgCard).join('') : `<div class="empty">${FILTER === 'late' ? 'Tiada' : 'Tiada mesyuarat akan datang daripada emel.'}</div>`}</div>
        <div class="mtgsec wa"><div class="subhead" style="color:#25D366">💬 DARIPADA WHATSAPP · AKAN DATANG [${MW.length}]</div>
          ${MW.length ? MW.map(mtgCard).join('') : `<div class="empty">${FILTER === 'late' ? 'Tiada' : (N && N.waAccess && !N.waAccess() ? 'Belum disambung ke WhatsApp.<br>⚙ Tetapan → WHATSAPP' : 'Tiada mesyuarat akan datang daripada group WhatsApp yang dipilih.')}</div>`}</div>`;
      })()}
    </div>
  </div>`;
}

/* ---------- KALENDAR ---------- */
function vKalendar() {
  const now = new Date(); if (!CALM) CALM = new Date(now.getFullYear(), now.getMonth(), 1); if (!CALSEL) CALSEL = T0();
  const y = CALM.getFullYear(), mo = CALM.getMonth(), first = new Date(y, mo, 1), start = new Date(first); start.setDate(1 - ((first.getDay() + 6) % 7));
  const T = tasks(), M = meetings();
  let cells = '';
  for (let i = 0; i < 42; i++) {
    const d = new Date(start); d.setDate(start.getDate() + i); const s = iso(d);
    const dt = T.filter(t => t.due_date === s), dm = M.filter(m => m.start_date === s);
    const dots = dt.slice(0, 4).map(t => `<i style="background:${isDone(t) ? 'var(--green)' : isLate(t) ? 'var(--red)' : 'var(--cyan)'}"></i>`).join('') + dm.slice(0, 3).map(() => '<i style="background:var(--amber)"></i>').join('');
    cells += `<div class="day ${d.getMonth() !== mo ? 'out' : ''} ${s === T0() ? 'today' : ''} ${s === CALSEL ? 'sel' : ''}" data-day="${s}"><span class="n">${d.getDate()}</span><div class="dots">${dots}</div></div>`;
  }
  const selT = T.filter(t => (t.start_date && t.due_date && t.start_date <= CALSEL && t.due_date >= CALSEL) || t.due_date === CALSEL || t.start_date === CALSEL);
  const selM = M.filter(m => m.start_date === CALSEL).sort((a, b) => mAt(a) - mAt(b));
  const sd = toDate(CALSEL);
  return `<div class="panel cy">
    <div class="calhead"><button class="btn" data-cal="-1">‹ Bulan lepas</button><div class="m">${BULAN[mo].toUpperCase()} ${y}</div><button class="btn" data-cal="1">Bulan depan ›</button></div>
    <div style="text-align:center;margin-bottom:10px;display:flex;gap:8px;justify-content:center;flex-wrap:wrap"><button class="btn ghost" data-cal="0">HARI INI</button>
      ${N ? `<button class="btn ghost" id="openAndroidCal">📅 Buka Kalendar Android</button>${P.get('cal_on') === '1' ? `<button class="btn ghost" id="syncAndroidCal">⟳ Sync ke kalendar</button>` : `<button class="btn ghost" id="setupAndroidCal" style="border-color:var(--amber);color:var(--amber)">+ Papar dalam Kalendar Android</button>`}` : ''}</div>
    <div class="calgrid">${['ISN', 'SEL', 'RAB', 'KHA', 'JUM', 'SAB', 'AHD'].map(w => `<div class="wd">${w}</div>`).join('')}${cells}</div>
    <div class="chart"><div class="lg"><span><i style="background:var(--cyan)"></i>Task due</span><span><i style="background:var(--red)"></i>Lewat</span><span><i style="background:var(--green)"></i>Siap</span><span><i style="background:var(--amber)"></i>Mesyuarat</span></div></div>
  </div>
  <div class="panel am"><div class="ptitle">${HARI[sd.getDay()]}, ${dmy(CALSEL)}</div>
    ${selM.map(mtgRow).join('')}
    ${selT.map(t => `<div class="li" data-tid="${esc(t.id)}"><i class="d" style="background:${isDone(t) ? 'var(--green)' : isLate(t) ? 'var(--red)' : 'var(--cyan)'}"></i><div class="b"><div class="t">${esc(t.title)}</div><div class="s">${esc(t.project)} · ${esc(t.lead || '-')} · ${dmy(t.start_date)} → ${dmy(t.due_date)}</div></div></div>`).join('')}
    ${!selM.length && !selT.length ? '<div class="empty">Tiada tugasan pada hari ini.</div>' : ''}
  </div>`;
}

/* ---------- SIAP ---------- */
function vSiap() {
  if (!['proj', 'lead', 'date'].includes(DONEBY)) DONEBY = 'proj';
  const D = tasks().filter(isDone).filter(match).sort((a, b) => (b.done_date || '').localeCompare(a.done_date || ''));
  const M = meetings().filter(mPast).filter(match).sort((a, b) => mAt(b) - mAt(a));
  let left = '';
  if (DONEBY === 'lead') {
    const g = {}; D.forEach(t => (g[t.lead || '(Tiada Lead)'] = g[t.lead || '(Tiada Lead)'] || []).push(t));
    left = Object.keys(g).sort().map(k => `<div class="projcard done"><div class="top"><span class="nm lead">${esc(k)}</span><span class="f">${g[k].length} siap</span></div></div>` + g[k].map(taskCard).join('')).join('');
  } else if (DONEBY === 'date') {
    const g = {}; D.forEach(t => { const k = (t.done_date || '').slice(0, 7) || 'Tiada tarikh'; (g[k] = g[k] || []).push(t); });
    left = Object.keys(g).sort().reverse().map(k => { const d = toDate(k + '-01'); return `<div class="subhead">${d ? BULAN[d.getMonth()].toUpperCase() + ' ' + d.getFullYear() : k} [${g[k].length}]</div>` + g[k].map(taskCard).join(''); }).join('');
  } else left = groupByProject(D);
  // mesyuarat selesai dikumpul ikut bulan
  const gm = {}; M.forEach(m => { const k = (m.start_date || '').slice(0, 7) || '-'; (gm[k] = gm[k] || []).push(m); });
  const right = Object.keys(gm).sort().reverse().map(k => { const d = toDate(k + '-01'); return `<div class="subhead" style="color:var(--dim)">${d ? BULAN[d.getMonth()].toUpperCase() + ' ' + d.getFullYear() : k} [${gm[k].length}]</div>` + gm[k].map(mtgCard).join(''); }).join('');
  const views = [['proj', 'Ikut Projek'], ['lead', 'Ikut Lead'], ['date', 'Ikut Tarikh']];
  return `${searchBox('Cari dalam yang telah selesai...')}
  <div class="chips">${views.map(([k, l]) => `<button class="chip ${DONEBY === k ? 'on' : ''}" data-doneby="${k}">${l}</button>`).join('')}
    <span class="siapcount">SIAP: ${D.length} task · ${M.length} mesyuarat</span></div>
  <div class="split2">
    <div class="col">
      <div class="colhead g">✓ TUGASAN SIAP <span class="cnt">${D.length}</span></div>
      ${left || `<div class="empty">${QUERY ? 'Tiada padanan.' : 'Belum ada task yang siap.'}</div>`}
    </div>
    <div class="col vdiv">
      <div class="colhead d">◷ MESYUARAT SELESAI <span class="cnt">${M.length}</span></div>
      ${right || `<div class="empty">${QUERY ? 'Tiada padanan.' : 'Belum ada mesyuarat yang selesai.'}</div>`}
      ${(() => { const S = skipped().filter(match).sort((a, b) => mAt(b) - mAt(a)); return S.length ? `<div class="subhead skiphead">⊘ TIDAK TERLIBAT [${S.length}]</div>` + S.map(mtgCard).join('') : ''; })()}
    </div>
  </div>`;
}

/* ---------- ANALISIS (gaya contoh no. 4) ---------- */
const IC = {
  list: '<svg viewBox="0 0 24 24" fill="none" stroke="#3DFFA8" stroke-width="2"><path d="M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01"/></svg>',
  check: '<svg viewBox="0 0 24 24" fill="none" stroke="#3DFFA8" stroke-width="2"><path d="M20 6 9 17l-5-5"/></svg>',
  alert: '<svg viewBox="0 0 24 24" fill="none" stroke="#FF3B5C" stroke-width="2"><path d="M12 9v4M12 17h.01"/><path d="M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/></svg>',
  cal: '<svg viewBox="0 0 24 24" fill="none" stroke="#FFB020" stroke-width="2"><rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/></svg>',
  clock: '<svg viewBox="0 0 24 24" fill="none" stroke="#00E5FF" stroke-width="2"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 3"/></svg>',
  spark: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 2l1.8 5.2L19 9l-5.2 1.8L12 16l-1.8-5.2L5 9l5.2-1.8zM19 14l.9 2.6L22.5 17.5l-2.6.9L19 21l-.9-2.6-2.6-.9 2.6-.9z"/></svg>',
};
function weekStart(d) { const x = new Date(d); x.setHours(0, 0, 0, 0); x.setDate(x.getDate() - ((x.getDay() + 6) % 7)); return x; }
function lineChart(series, labels, opts = {}) {
  const W = 640, H = 230, L = 34, R = 24, Tp = 14, B = 26, max = Math.max(4, ...series.flatMap(s => s.v.filter(x => x != null)));
  const nx = labels.length, X = i => L + (W - L - R) * (nx === 1 ? 0.5 : i / (nx - 1)), Y = v => Tp + (H - Tp - B) * (1 - v / max);
  let g = '';
  for (let k = 0; k <= 4; k++) { const v = Math.round(max * k / 4), y = Y(v); g += `<line x1="${L}" x2="${W - R}" y1="${y}" y2="${y}" stroke="#1A2A28" stroke-dasharray="3 5"/><text x="${L - 6}" y="${y + 4}" fill="#7F978F" font-size="11" text-anchor="end">${v}</text>`; }
  labels.forEach((l, i) => { g += `<text x="${X(i)}" y="${H - 6}" fill="#7F978F" font-size="11" text-anchor="middle">${l}</text>`; });
  if (opts.nowIdx != null) g += `<line x1="${X(opts.nowIdx)}" x2="${X(opts.nowIdx)}" y1="${Tp}" y2="${H - B}" stroke="#2F4A44" stroke-dasharray="4 4"/><text x="${X(opts.nowIdx)}" y="${Tp + 10}" fill="#9DB3AC" font-size="10" text-anchor="middle">kini</text>`;
  const path = pts => pts.map((p, i) => {
    if (i === 0) return `M${p[0]},${p[1]}`; const q = pts[i - 1], cx = (q[0] + p[0]) / 2; return `C${cx},${q[1]} ${cx},${p[1]} ${p[0]},${p[1]}`;
  }).join(' ');
  let defs = '', body = '';
  series.forEach((s, si) => {
    const pts = s.v.map((v, i) => v == null ? null : [X(i), Y(v)]).filter(Boolean); if (!pts.length) return;
    const d = path(pts);
    if (s.fill) { defs += `<linearGradient id="gf${si}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${s.c}" stop-opacity=".45"/><stop offset="1" stop-color="${s.c}" stop-opacity="0"/></linearGradient>`; body += `<path d="${d} L${pts[pts.length - 1][0]},${H - B} L${pts[0][0]},${H - B} Z" fill="url(#gf${si})"/>`; }
    body += `<path d="${d}" fill="none" stroke="${s.c}" stroke-width="${s.w || 2.5}" ${s.dash ? `stroke-dasharray="${s.dash}"` : ''} stroke-linecap="round"/>`;
    if (s.dots) pts.forEach(p => body += `<circle cx="${p[0]}" cy="${p[1]}" r="3.5" fill="#0E1617" stroke="${s.c}" stroke-width="2"/>`);
  });
  return `<svg viewBox="0 0 ${W} ${H}"><defs>${defs}</defs>${g}${body}</svg>`;
}
function ring(pct, c) { const r = 46, C = 2 * Math.PI * r; return `<div class="ring"><svg viewBox="0 0 110 110"><circle cx="55" cy="55" r="${r}" stroke="#1A2A28" stroke-width="10" fill="none"/><circle cx="55" cy="55" r="${r}" stroke="${c}" stroke-width="10" fill="none" stroke-linecap="round" stroke-dasharray="${C * pct / 100} ${C}"/></svg><div>${pct}%<small>siap ikut masa</small></div></div>`; }
function analysis() {
  const s = stats(), today = T0(), from = ARANGE ? addDays(today, -ARANGE) : '0000';
  const inR = d => d && d >= from && d <= today;
  const T = s.T, open = T.filter(t => !isDone(t));
  const doneR = s.done.filter(t => inR(t.done_date)), startedR = T.filter(t => inR(t.start_date));
  const onTime = s.done.filter(t => t.done_date && t.due_date), onTimeOk = onTime.filter(t => t.done_date <= t.due_date);
  const dur = s.done.filter(t => t.done_date && t.start_date).map(t => Math.max(0, daysBetween(t.start_date, t.done_date)));
  const M = meetings(), mR = M.filter(m => inR(m.start_date)), up = upcoming();
  // siri mingguan: 8 minggu lepas + 3 minggu ramalan
  const w0 = weekStart(new Date()), weeks = [];
  for (let i = -7; i <= 3; i++) { const a = new Date(w0); a.setDate(a.getDate() + 7 * i); weeks.push(a); }
  const wk = (d) => { const x = toDate(d); if (!x) return -1; const i = Math.floor((weekStart(x) - weeks[0]) / (7 * 864e5)); return i; };
  const cDone = weeks.map(() => 0), cStart = weeks.map(() => 0), cDue = weeks.map(() => 0), cMtg = weeks.map(() => 0);
  T.forEach(t => { let i = wk(t.done_date); if (isDone(t) && i >= 0 && i < 11) cDone[i]++; i = wk(t.start_date); if (i >= 0 && i < 11) cStart[i]++; i = wk(t.due_date); if (!isDone(t) && i >= 0 && i < 11) cDue[i]++; });
  M.forEach(m => { const i = wk(m.start_date); if (i >= 0 && i < 11) cMtg[i]++; });
  const hist = cDone.slice(0, 8), n = hist.length, mx = (n - 1) / 2, my = hist.reduce((a, b) => a + b, 0) / n;
  let num = 0, den = 0; hist.forEach((v, i) => { num += (i - mx) * (v - my); den += (i - mx) ** 2; });
  const slope = den ? num / den : 0;
  const fc = weeks.map((_, i) => i < 7 ? null : Math.max(0, +(my + slope * (i - mx)).toFixed(1)));
  return { s, open, doneR, startedR, onTime, onTimeOk, dur, M, mR, up, weeks, cDone, cStart, cDue, cMtg, fc, slope };
}
function insights(a) {
  const out = [], s = a.s;
  if (s.late.length) { const g = {}; s.late.forEach(t => g[t.project || '-'] = (g[t.project || '-'] || 0) + 1); const top = Object.entries(g).sort((x, y) => y[1] - x[1])[0]; out.push(['bad', `${s.late.length} task lewat`, `Paling banyak di ${top[0]} (${top[1]}). Semak due date atau tukar status jika sudah siap.`]); }
  else out.push(['good', 'Tiada task lewat', 'Semua task terbuka masih dalam tempoh.']);
  if (s.due7.length) out.push(['warn', `${s.due7.length} task due dalam 7 hari`, s.due7.slice(0, 3).map(t => `${t.title} (${dmy(t.due_date)})`).join('; ')]);
  const busy = s.byLead.map(l => ({ n: l.n, open: l.total - l.done })).sort((x, y) => y.open - x.open)[0];
  if (busy && busy.open >= 3) out.push(['warn', `Beban tinggi: ${busy.n}`, `${busy.open} task terbuka. Pertimbang agihan semula.`]);
  if (a.up[0]) { const m = a.up[0]; out.push(['info', `Mesyuarat seterusnya: ${m.title}`, `${HARI[new Date(mAt(m)).getDay()]} ${dmy(m.start_date)} ${m.meeting_time || ''} · ${countdown(mAt(m) - Date.now())}`]); }
  const thisWeekM = a.cMtg[7]; if (thisWeekM >= 4) out.push(['warn', `${thisWeekM} mesyuarat minggu ini`, 'Jadual padat — rancang masa untuk siapkan task.']);
  if (a.slope > 0.2) out.push(['good', 'Kadar siap meningkat', `Trend +${a.slope.toFixed(1)} task/minggu dalam 8 minggu.`]);
  else if (a.slope < -0.2) out.push(['warn', 'Kadar siap menurun', `Trend ${a.slope.toFixed(1)} task/minggu dalam 8 minggu.`]);
  return out;
}
function vAnalisis() {
  const a = analysis(), s = a.s, tot = s.T.length, pct = tot ? Math.round(s.done.length * 100 / tot) : 0;
  const otp = a.onTime.length ? Math.round(a.onTimeOk.length * 100 / a.onTime.length) : 0;
  const avg = a.dur.length ? (a.dur.reduce((x, y) => x + y, 0) / a.dur.length).toFixed(1) : '—';
  const labels = a.weeks.map(w => `${pad(w.getDate())}/${pad(w.getMonth() + 1)}`);
  const rng = [[7, '7 hari'], [30, '30 hari'], [90, '90 hari'], [0, 'Semua']];
  const stk = [[s.done.length, '#3DFFA8', 'Done'], [s.ip.length, '#FFB020', 'In Progress'], [s.late.length, '#FF3B5C', 'Lewat']];
  const report = P.get('ai_report'), repAt = +P.get('ai_report_at') || 0;
  const hb = (rows, kind) => rows.length ? rows.slice(0, 8).map(r => {
    const open = r.total - r.done - r.late;
    return `<div class="hbar"><div class="top"><span class="n">${esc(r.n)}</span><b>${r.done}/${r.total}${r.late ? ` · <span style="color:#FF3B5C">${r.late} lewat</span>` : ''}</b></div>
      <div class="tr"><i style="width:${r.done * 100 / r.total}%;background:#3DFFA8"></i><i style="width:${open * 100 / r.total}%;background:${kind === 'lead' ? '#9B7BFF' : '#00E5FF'}"></i><i style="width:${r.late * 100 / r.total}%;background:#FF3B5C"></i></div></div>`;
  }).join('') : '<div class="empty">Tiada data</div>';
  return `<div class="an">
  <div class="hero"><h2>Overview</h2>
    <button class="aibtn" id="aiBtn">${IC.spark}<span>Jana laporan AI</span></button></div>
  <div class="tabs" style="margin-bottom:14px">${rng.map(([v, l]) => `<button class="${ARANGE === v ? 'on' : ''}" data-range="${v}">${l}</button>`).join('')}</div>
  <div class="agrid">
    <div class="acard"><div class="ic">${IC.list}</div><div class="k">Jumlah Tugasan</div><div class="v">${tot}</div><div class="d"><span class="up">+${a.startedR.length}</span> bermula dalam tempoh</div></div>
    <div class="acard"><div class="ic">${IC.check}</div><div class="k">Kadar Siap</div><div class="v">${pct}<small>%</small></div><div class="d"><span class="up">${a.doneR.length} siap</span> dalam tempoh</div></div>
    <div class="acard"><div class="ic">${IC.alert}</div><div class="k">Tugasan Lewat</div><div class="v" style="color:${s.late.length ? '#FF3B5C' : ''}">${s.late.length}</div><div class="d">${a.open.length ? Math.round(s.late.length * 100 / a.open.length) : 0}% daripada ${a.open.length} terbuka</div></div>
    <div class="acard"><div class="ic">${IC.cal}</div><div class="k">Mesyuarat</div><div class="v">${a.mR.length}</div><div class="d"><span style="color:#FFB020">${a.up.length} akan datang</span> · ${a.M.length} jumlah</div></div>
  </div>
  <div class="agrid2">
    <div class="acard chart"><h4><span class="grow">Aliran Siap vs Bermula &amp; Ramalan</span><small>mingguan</small></h4>
      ${lineChart([{ v: a.cStart, c: '#5E7A73', dash: '6 6', w: 2 }, { v: a.cDone.map((v, i) => i < 8 ? v : null), c: '#3DFFA8', fill: true, dots: true }, { v: a.fc, c: '#3DFFA8', dash: '2 6', w: 2.5 }, { v: a.cDue.map((v, i) => i >= 7 ? v : null), c: '#FFB020', dash: '1 5', w: 2 }], labels, { nowIdx: 7 })}
      <div class="lg"><span><i style="background:#3DFFA8"></i>Siap</span><span><i style="background:#5E7A73"></i>Bermula</span><span><i style="background:repeating-linear-gradient(90deg,#3DFFA8 0 3px,transparent 3px 7px)"></i>Ramalan AI (trend)</span><span><i style="background:#FFB020"></i>Due akan datang</span></div>
    </div>
    <div class="acard"><h4><span class="grow">Keadaan Semasa</span><small>dikemas kini ${hm(Date.now())}</small></h4>
      ${ring(otp, '#3DFFA8')}
      <div class="agrid" style="grid-template-columns:1fr 1fr;margin:8px 0 0">
        <div class="acard" style="padding:12px"><div class="k" style="margin:0">Purata hari siap</div><div class="v" style="font-size:22px;margin-top:6px">${avg}<small>hari</small></div></div>
        <div class="acard" style="padding:12px"><div class="k" style="margin:0">Due 7 hari</div><div class="v" style="font-size:22px;margin-top:6px;color:#FFB020">${s.due7.length}</div></div>
        <div class="acard" style="padding:12px"><div class="k" style="margin:0">Projek aktif</div><div class="v" style="font-size:22px;margin-top:6px">${s.byProject.filter(p => p.done < p.total).length}<small>/${s.projects.length}</small></div></div>
        <div class="acard" style="padding:12px"><div class="k" style="margin:0">Siap bulan ini</div><div class="v" style="font-size:22px;margin-top:6px;color:#3DFFA8">${s.doneMonth.length}</div></div>
      </div>
    </div>
  </div>
  <div class="agrid3">
    <div class="acard"><h4>Status Tugasan</h4>
      <div class="stack">${tot ? stk.map(([v, c]) => `<i style="width:${v * 100 / tot}%;background:${c}"></i>`).join('') : ''}</div>
      ${stk.map(([v, c, l]) => `<div class="kv"><i class="dot" style="background:${c}"></i><span class="n">${l}</span><b>${v}</b><span style="color:#7F978F;font-size:12px;width:42px;text-align:right">${tot ? Math.round(v * 100 / tot) : 0}%</span></div>`).join('')}
      <div class="kv"><i class="dot" style="background:#00E5FF"></i><span class="n">Jumlah</span><b>${tot}</b><span style="width:42px"></span></div>
    </div>
    <div class="acard"><h4>Projek</h4>${hb(s.byProject, 'proj')}</div>
    <div class="acard"><h4>Beban Lead</h4>${hb(s.byLead, 'lead')}</div>
  </div>
  <div class="agrid2">
    <div class="acard"><h4><span class="grow">${IC.spark} AI Insights</span>${report ? `<small>laporan ${dmy(iso(new Date(repAt)))} ${hm(repAt)}</small>` : ''}</h4>
      ${insights(a).map(([k, t, d]) => `<div class="insight ${k}"><b>${esc(t)}</b><span>${esc(d)}</span></div>`).join('')}
      ${report ? `<div class="insight info" style="margin-top:12px"><b>Laporan Claude</b><div class="aireport">${esc(report)}</div></div>` : `<div class="note">Tekan <b>Jana laporan AI</b> untuk analisis penuh oleh Claude (perlu kunci API di Tetapan).</div>`}
    </div>
    <div class="acard"><h4><span class="grow">Mesyuarat per Minggu</span><small>8 lepas + 3 depan</small></h4>
      <div class="weekbars">${a.cMtg.map((v, i) => `<div class="wb"><em>${v || ''}</em><i style="height:${Math.max(2, v * 100 / Math.max(1, ...a.cMtg))}%;${i > 7 ? 'opacity:.55' : ''}${i === 7 ? ';box-shadow:0 0 10px #FFB020' : ''}"></i><span>${labels[i].slice(0, 5)}</span></div>`).join('')}</div>
      <div style="margin-top:12px">${a.up.slice(0, 4).map(mtgRow).join('') || '<div class="empty">Tiada mesyuarat akan datang</div>'}</div>
    </div>
  </div></div>`;
}
async function aiReport() {
  const btn = $('#aiBtn'); if (btn) { btn.disabled = true; btn.querySelector('span').textContent = 'Menjana…'; }
  const a = analysis(), s = a.s;
  const data = {
    tarikh: T0(), jumlah: s.T.length, siap: s.done.length, in_progress: s.ip.length, lewat: s.late.length,
    projek: s.byProject, lead: s.byLead, due_7_hari: s.due7.map(t => ({ task: t.title, projek: t.project, lead: t.lead, due: t.due_date })),
    lewat_senarai: s.late.map(t => ({ task: t.title, projek: t.project, lead: t.lead, due: t.due_date, nota: t.notes })),
    mesyuarat_akan_datang: a.up.slice(0, 10).map(m => ({ tajuk: m.title, tarikh: m.start_date, masa: m.meeting_time, lokasi: m.location })),
    siap_mingguan_8_minggu: a.cDone.slice(0, 8), purata_hari_siap: a.dur.length ? a.dur.reduce((x, y) => x + y, 0) / a.dur.length : null,
    peratus_siap_ikut_masa: a.onTime.length ? Math.round(a.onTimeOk.length * 100 / a.onTime.length) : null,
  };
  const r = await nAsync('claude', 'Anda penganalisis PMO. Tulis dalam Bahasa Melayu, ringkas dan berstruktur, teks biasa tanpa markdown (guna • untuk poin).',
    'Analisis status kerja berikut dan beri: 1) RINGKASAN EKSEKUTIF (2-3 ayat), 2) RISIKO UTAMA, 3) TINDAKAN DICADANGKAN minggu ini, 4) PERSEDIAAN MESYUARAT akan datang. Data JSON:\n' + JSON.stringify(data), 1200);
  if (r.ok) { P.set('ai_report', r.text.trim()); P.set('ai_report_at', String(Date.now())); toast('Laporan AI siap'); }
  else toast('Gagal: ' + r.error, 4500);
  render();
}

/* ================= EVENTS ================= */
function bindView() {
  const v = $('#view');
  v.querySelectorAll('[data-toggle]').forEach(b => b.onclick = e => {
    e.stopPropagation(); const t = DB.find(x => x.id === b.dataset.toggle); if (!t) return;
    const done = !isDone(t); upsert({ ...t, status: done ? 'DONE' : 'IN_PROGRESS', done_date: done ? T0() : '' });
  });
  v.querySelectorAll('[data-tid]').forEach(el => el.onclick = () => { const t = DB.find(x => x.id === el.dataset.tid); if (t) openTaskEditor(t); });
  v.querySelectorAll('[data-mid]').forEach(el => el.onclick = () => { const t = DB.find(x => x.id === el.dataset.mid); if (t) openMeetingEditor(t); });
  v.querySelectorAll('[data-filter]').forEach(b => b.onclick = () => { FILTER = b.dataset.filter; render(); });
  v.querySelectorAll('[data-goto]').forEach(b => b.onclick = () => { TAB = b.dataset.goto; render(); window.scrollTo(0, 0); });
  v.querySelectorAll('[data-wk]').forEach(b => b.onclick = e => { e.stopPropagation(); openWeek(b.dataset.wk); });
  v.querySelectorAll('[data-pview]').forEach(b => b.onclick = () => { PVIEW = b.dataset.pview; P.set('pview', PVIEW); render(); });
  const tps = v.querySelector('.tp-scroll'); if (tps) { if (tpScroll == null) tpScroll = +tps.dataset.today || 0; tps.scrollLeft = tpScroll; tps.onscroll = () => { tpScroll = tps.scrollLeft; }; }
  v.querySelectorAll('[data-doneby]').forEach(b => b.onclick = () => { DONEBY = b.dataset.doneby; render(); });
  v.querySelectorAll('[data-range]').forEach(b => b.onclick = () => { ARANGE = +b.dataset.range; render(); });
  v.querySelectorAll('[data-day]').forEach(b => b.onclick = () => { CALSEL = b.dataset.day; render(); });
  v.querySelectorAll('[data-cal]').forEach(b => b.onclick = () => { const k = +b.dataset.cal; if (!k) { const n = new Date(); CALM = new Date(n.getFullYear(), n.getMonth(), 1); CALSEL = T0(); } else CALM = new Date(CALM.getFullYear(), CALM.getMonth() + k, 1); render(); });
  const q = $('#q'); if (q) q.oninput = () => { QUERY = q.value; const pos = q.selectionStart; render(); const nq = $('#q'); nq.focus(); nq.setSelectionRange(pos, pos); };
  const ai = $('#aiBtn'); if (ai) ai.onclick = aiReport;
  if (TAB === 'emel') bindEmel();
  const oc = $('#openAndroidCal'); if (oc) oc.onclick = () => nCall('openCalendarApp');
  const sc = $('#syncAndroidCal'); if (sc) sc.onclick = () => syncCalendar(true);
  const su = $('#setupAndroidCal'); if (su) su.onclick = () => enableCalendar();
}

/* ================= SHEETS (modal) ================= */
function openSheet(title, html, onMount, cls) {
  const bg = document.createElement('div'); bg.className = 'sheetbg';
  bg.innerHTML = `<div class="sheet ${cls || ''}"><h2>${title}<button class="x">×</button></h2>${html}</div>`;
  const close = () => bg.remove();
  bg.querySelector('.x').onclick = close;
  bg.addEventListener('click', e => { if (e.target === bg) close(); });
  $('#sheets').appendChild(bg);
  if (onMount) onMount(bg.querySelector('.sheet'), close);
  return close;
}
const opts = key => [...new Set(tasks().concat(meetings()).map(t => t[key]).filter(Boolean))].sort();
const suggest = (key, target) => `<div class="sugg">${opts(key).slice(0, 12).map(o => `<button type="button" data-sg="${target}">${esc(o)}</button>`).join('')}</div>`;
function bindCombo(inp, getList) {
  const box = inp.parentElement, list = box.querySelector('.cb-list');
  const show = all => { const q = all ? '' : inp.value.trim().toLowerCase(); const L = getList().filter(o => !q || o.toLowerCase().includes(q));
    list.innerHTML = L.length ? L.map(o => `<div class="cb-opt${o === inp.value ? ' on' : ''}">${esc(o)}</div>`).join('') : `<div class="cb-none">${q ? 'Tiada padanan — teks baru akan disimpan' : 'Tiada senarai'}</div>`;
    list.querySelectorAll('.cb-opt').forEach(d => d.onmousedown = d.ontouchstart = e => { e.preventDefault(); inp.value = d.textContent; box.classList.remove('open'); inp.dispatchEvent(new Event('change')); });
    box.classList.add('open'); };
  inp.onfocus = () => show(true); inp.oninput = () => show(false);
  inp.onblur = () => setTimeout(() => box.classList.remove('open'), 150);
  box.querySelector('.cb-arr').onmousedown = e => { e.preventDefault(); if (box.classList.contains('open')) box.classList.remove('open'); else { inp.focus(); show(true); } };
}
function bindSugg(sh) { sh.querySelectorAll('[data-sg]').forEach(b => b.onclick = () => { sh.querySelector('#' + b.dataset.sg).value = b.textContent; }); }

function openTaskEditor(t) {
  const isNew = !t; t = t || { id: newId(), type: 'task', status: 'IN_PROGRESS', start_date: T0(), due_date: '' };
  openSheet(isNew ? 'TASK BARU' : 'EDIT TASK', `<div class="mgrid"><div class="mleft">
    <div class="fld"><label>1. Projek *</label><div class="combo"><input id="f_project" value="${esc(t.project)}" autocomplete="off"><button type="button" class="cb-arr" tabindex="-1">▾</button><div class="cb-list"></div></div></div>
    <div class="fld"><label>2. Subprojek</label><div class="combo"><input id="f_sub" value="${esc(t.subproject)}" autocomplete="off"><button type="button" class="cb-arr" tabindex="-1">▾</button><div class="cb-list"></div></div></div>
    <div class="fld"><label>Tugasan / Task *</label><input id="f_title" value="${esc(t.title)}"></div>
    <div class="fld"><label>Lead</label><input id="f_lead" value="${esc(t.lead)}"></div>
    <div class="g2"><div class="fld"><label>3. Tarikh Mula</label><input type="date" id="f_start" value="${esc(t.start_date)}"></div>
      <div class="fld"><label>Tarikh Due</label><input type="date" id="f_due" value="${esc(t.due_date)}"></div></div>
    <div class="fld"><label>4. Noted</label><textarea id="f_notes">${esc(t.notes)}</textarea></div>
    <div class="fld"><label>5. Remark</label><textarea id="f_remark" style="min-height:60px">${esc(t.remark)}</textarea></div>
    <div class="fld"><label>6. Status</label><div class="seg"><button type="button" class="btn ${t.status !== 'DONE' ? 'amb' : ''}" data-st="IN_PROGRESS">In Progress</button><button type="button" class="btn ${t.status === 'DONE' ? 'pri' : ''}" data-st="DONE">Done</button></div></div>
    <div class="status-err" id="f_err"></div>
    <div class="actions">${isNew ? '' : '<button class="btn red" id="f_del">Padam</button>'}<span class="sp"></span><button class="btn ghost" id="f_cancel">Batal</button><button class="btn pri" id="f_save">${isNew ? 'Tambah' : 'Simpan'}</button></div>
    </div><div class="eprev"><div class="ephead"><span class="updtab on">📝 NOTES / UPDATE</span></div>${updPane()}</div></div>`,
    (sh, close) => {
      let st = t.status; bindSugg(sh);
      // v5.34: dropdown Projek (senarai Progress Projek) & Subprojek (ikut projek dipilih)
      const TK = tasks();
      bindCombo(sh.querySelector('#f_project'), () => stats().byProject.map(p => p.n));
      bindCombo(sh.querySelector('#f_sub'), () => { const pv = sh.querySelector('#f_project').value.trim().toLowerCase();
        const src = pv ? TK.filter(x => (x.project || '').toLowerCase() === pv) : TK;
        const l = [...new Set(src.map(x => x.subproject).filter(Boolean))].sort(); return l.length || !pv ? l : [...new Set(TK.map(x => x.subproject).filter(Boolean))].sort(); });
      mountUpdates(sh, t, isNew);
      sh.querySelectorAll('[data-st]').forEach(b => b.onclick = () => { st = b.dataset.st; sh.querySelectorAll('[data-st]').forEach(x => x.className = 'btn ' + (x.dataset.st === st ? (st === 'DONE' ? 'pri' : 'amb') : '')); });
      sh.querySelector('#f_cancel').onclick = close;
      const del = sh.querySelector('#f_del'); if (del) del.onclick = () => { if (del.dataset.c) { removeRec(t.id); close(); toast('Task dipadam'); } else { del.dataset.c = 1; del.textContent = 'Sahkan padam?'; } };
      sh.querySelector('#f_save').onclick = () => {
        const g = id => sh.querySelector(id).value.trim();
        if (!g('#f_project') || !g('#f_title')) { sh.querySelector('#f_err').textContent = 'Sila isi Projek dan Tugasan.'; return; }
        upsert({ ...t, type: 'task', project: g('#f_project'), subproject: g('#f_sub'), title: g('#f_title'), lead: g('#f_lead'), start_date: g('#f_start'), due_date: g('#f_due'),
          notes: sh.querySelector('#f_notes').value, remark: sh.querySelector('#f_remark').value, status: st, done_date: st === 'DONE' ? (t.done_date || T0()) : '', deleted: 0, source: t.source || 'manual' });
        close(); toast(isNew ? 'Task ditambah' : 'Task disimpan');
      };
    }, 'wide');
}
function openMeetingEditor(m) {
  const isNew = !m; m = m || { id: newId(), type: 'meeting', status: 'IN_PROGRESS', start_date: addDays(T0(), 1), meeting_time: '10:00', project: '' };
  const remindTxt = () => {
    const sh = document.querySelector('.sheet'); if (!sh) return '';
    const fake = { start_date: sh.querySelector('#m_date').value, meeting_time: sh.querySelector('#m_time').value }; const at = mAt(fake); if (!at) return '';
    const f = t => { const d = new Date(t); return `${HARI[d.getDay()]} ${dmy(iso(d))} ${hm(t)}`; };
    return `🔔 Popup: ${f(at - 864e5)} (1 hari sebelum) &amp; ${f(at - 5 * 3600e3)} (5 jam sebelum)`;
  };
  openSheet(isNew ? 'MESYUARAT BARU' : 'MESYUARAT', `<div class="mgrid"><div class="mleft">
    ${m.source === 'invite' ? `<div class="note">📅 Dari jemputan kalendar emel — pindaan/pembatalan oleh penganjur dikemas kini automatik${m.remark ? `<br>${esc(m.remark)}` : ''}</div>`
      : m.source === 'email' ? `<div class="note">📧 Dikesan dari emel oleh Claude${m.remark ? ` — ${esc(m.remark)}` : ''}</div>` : ''}
    <div class="fld"><label>Tajuk Mesyuarat *</label><input id="m_title" value="${esc(m.title)}"></div>
    <div class="fld"><label>Projek</label><input id="m_project" value="${esc(m.project === 'MESYUARAT' ? '' : m.project)}">${suggest('project', 'm_project')}</div>
    <div class="g3"><div class="fld"><label>Tarikh *</label><input type="date" id="m_date" value="${esc(m.start_date)}"></div>
      <div class="fld"><label>Masa mula *</label><input type="time" id="m_time" value="${esc(m.meeting_time)}"></div>
      <div class="fld"><label>Masa tamat</label><input type="time" id="m_end" value="${esc(m.end_time)}"></div></div>
    <div class="note warn" id="m_rem"></div>
    <div class="fld"><label>Lokasi / Pautan</label><input id="m_loc" value="${esc(m.location)}"></div>
    <div class="fld"><label>Pengerusi / Penganjur</label><input id="m_lead" value="${esc(m.lead)}">${suggest('lead', 'm_lead')}</div>
    <div class="fld"><label>Agenda / Nota</label><textarea id="m_notes" style="min-height:140px">${esc(m.notes)}</textarea></div>
    <div class="fld"><label>Status</label><div class="seg"><button type="button" class="btn ${m.status !== 'DONE' ? 'amb' : ''}" data-st="IN_PROGRESS">Akan datang</button><button type="button" class="btn ${m.status === 'DONE' ? 'pri' : ''}" data-st="DONE">Selesai</button></div></div>
    <div class="status-err" id="m_err"></div>
    ${m.skip ? `<div class="note skipnote">⊘ Anda ditanda <b>tidak terlibat</b> dalam mesyuarat ini — tiada peringatan, tidak dipapar dalam Projek / Dashboard / Kalendar Android. Pindaan dari emel masih dikemas kini.</div>` : ''}
    <div class="actions">${isNew ? '' : '<button class="btn red" id="m_del">Padam</button>'}${isNew ? '' : m.skip
      ? '<button class="btn grnline" id="m_skip">✓ Saya Terlibat</button>'
      : '<button class="btn skipbtn" id="m_skip">⊘ Tidak Terlibat</button>'}<span class="sp"></span><button class="btn ghost" id="m_cancel">Batal</button><button class="btn amb" id="m_save">${isNew ? 'Tambah' : 'Simpan'}</button></div>
    </div>${previewPanel()}</div>`,
    (sh, close) => {
      let st = m.status; bindSugg(sh);
      mountPreview(sh, m.id);
      sh.querySelectorAll('[data-pv]').forEach(x => x.classList.remove('on'));
      mountUpdates(sh, m, isNew);
      const upd = () => sh.querySelector('#m_rem').innerHTML = remindTxt(); upd();
      sh.querySelector('#m_date').onchange = upd; sh.querySelector('#m_time').onchange = upd;
      sh.querySelectorAll('[data-st]').forEach(b => b.onclick = () => { st = b.dataset.st; sh.querySelectorAll('[data-st]').forEach(x => x.className = 'btn ' + (x.dataset.st === st ? (st === 'DONE' ? 'pri' : 'amb') : '')); });
      sh.querySelector('#m_cancel').onclick = close;
      const del = sh.querySelector('#m_del'); if (del) del.onclick = () => { if (del.dataset.c) { removeRec(m.id); close(); toast('Mesyuarat dipadam'); } else { del.dataset.c = 1; del.textContent = 'Sahkan padam?'; } };
      const sk = sh.querySelector('#m_skip'); if (sk) sk.onclick = () => {
        const on = !m.skip;
        upsert({ ...m, skip: on ? 1 : 0 });
        if (on) { nCall('ackPopup', m.id + '|1D'); nCall('ackPopup', m.id + '|5H'); }
        close();
        toast(on ? 'Ditanda Tidak Terlibat — peringatan & kalendar dibatalkan. Lihat dalam tab Siap.' : 'Ditanda Terlibat — peringatan dijadualkan semula', 4000);
      };
      sh.querySelector('#m_save').onclick = () => {
        const g = id => sh.querySelector(id).value.trim();
        if (!g('#m_title') || !g('#m_date') || !g('#m_time')) { sh.querySelector('#m_err').textContent = 'Sila isi Tajuk, Tarikh dan Masa.'; return; }
        upsert({ ...m, type: 'meeting', title: g('#m_title'), project: g('#m_project') || 'MESYUARAT', subproject: 'MESYUARAT', start_date: g('#m_date'), due_date: g('#m_date'),
          meeting_time: g('#m_time'), end_time: g('#m_end'), location: g('#m_loc'), lead: g('#m_lead'), notes: sh.querySelector('#m_notes').value,
          status: st, done_date: st === 'DONE' ? (m.done_date || T0()) : '', deleted: 0, source: m.source || 'manual' });
        close(); toast(isNew ? 'Mesyuarat ditambah — peringatan dijadualkan' : 'Mesyuarat disimpan');
      };
    }, 'wide');
}

/* ================= NOTES / UPDATE (mesyuarat & tugasan) ================= */
const ups = r => Array.isArray(r.sk_updates) ? r.sk_updates : [];
const lamps = r => Array.isArray(r.sk_files) ? r.sk_files : [];
function updSummary(r) {
  const u = ups(r), nf = lamps(r).length; if (!u.length && !nf) return '';
  const imgs = u.reduce((a, x) => a + (x.imgs || []).length, 0), last = u.map(x => x.date).sort().pop();
  return `<div class="updsum">${u.length ? `📝 ${u.length} update` : ''}${imgs ? ` · 🖼 ${imgs} gambar` : ''}${nf ? `${u.length ? ' · ' : ''}📎 ${nf} lampiran` : ''}${last ? ` · terkini ${dmy(last)}` : ''}</div>`;
}
/* gambar: setempat + folder share Nextcloud (StatusKerja_img_<nama>.jpg) */
const cloudImgName = n => 'StatusKerja_img_' + n;
function imgTarget() {
  try { const c = cfg(), key = P.get('cloud_target_' + c.url); if (!key) return null; const t = targets(c).find(x => x.key === key); return t && !t.file ? t : null; } catch (e) { return null; }
}
const imgUrl = (t, name) => t.url.replace(/[^/]*$/, encodeURIComponent(cloudImgName(name)));
async function getImg(name) {
  if (!N) return localStorage.getItem('sk_img_' + name) || '';
  const d = N.loadImage(name); if (d) return d;
  const t = imgTarget(); if (!t) return '';
  const r = await nAsync('downloadImage', imgUrl(t, name), hdr(t), name);
  return r.status === 200 ? N.loadImage(name) : '';
}
function putImg(name, dataUrl) {
  if (N) N.saveImage(name, dataUrl); else { try { localStorage.setItem('sk_img_' + name, dataUrl); } catch (e) { } }
  const q = JSON.parse(P.get('img_upq') || '[]'); q.push(name); P.set('img_upq', JSON.stringify(q));
}
let flushing = false;
async function flushUploads() {
  if (!N || flushing) return; const t = imgTarget(); if (!t) return;
  flushing = true;
  const q = JSON.parse(P.get('img_upq') || '[]'), left = [];
  for (const n of q) {
    if (!N.hasImage(n)) continue;
    const r = await nAsync('uploadImage', imgUrl(t, n), hdr(t), n);
    if (!(r.status >= 200 && r.status < 300)) left.push(n);
  }
  P.set('img_upq', JSON.stringify([...new Set(left.concat(JSON.parse(P.get('img_upq') || '[]').filter(n => !q.includes(n))))]));
  flushing = false;
}
/* mampatkan foto; mod "scan" = dokumen hitam-putih berkontras tinggi */
function processImage(file, scan) {
  return new Promise((res, rej) => {
    const rd = new FileReader();
    rd.onerror = rej;
    rd.onload = () => {
      const im = new Image();
      im.onerror = rej;
      im.onload = () => {
        const max = scan ? 2000 : 1600, sc = Math.min(1, max / Math.max(im.width, im.height));
        const cv = document.createElement('canvas'); cv.width = Math.round(im.width * sc); cv.height = Math.round(im.height * sc);
        const g = cv.getContext('2d'); g.drawImage(im, 0, 0, cv.width, cv.height);
        if (scan) {
          const d = g.getImageData(0, 0, cv.width, cv.height), px = d.data, hist = new Uint32Array(256);
          for (let i = 0; i < px.length; i += 4) { const y = (px[i] * 299 + px[i + 1] * 587 + px[i + 2] * 114) / 1000 | 0; px[i] = y; hist[y]++; }
          const n = px.length / 4; let acc = 0, lo = 0, hi = 255;
          for (let v = 0; v < 256; v++) { acc += hist[v]; if (acc > n * 0.03) { lo = v; break; } }
          acc = 0; for (let v = 255; v >= 0; v--) { acc += hist[v]; if (acc > n * 0.25) { hi = v; break; } }
          const span = Math.max(16, hi - lo);
          for (let i = 0; i < px.length; i += 4) {
            let v = (px[i] - lo) * 255 / span; v = v < 0 ? 0 : v > 255 ? 255 : v;
            v = 255 * Math.pow(v / 255, 1.6); px[i] = px[i + 1] = px[i + 2] = v;
          }
          g.putImageData(d, 0, 0);
        }
        res(cv.toDataURL('image/jpeg', scan ? 0.85 : 0.8));
      };
      im.src = rd.result;
    };
    rd.readAsDataURL(file);
  });
}
function updPane() {
  return `<div class="updpane" id="upd_pane">
    <div class="updlist" id="upd_list"></div>
    <div class="updadd">
      <div class="updh">TAMBAH UPDATE</div>
      <label class="datechip">Tarikh: <span id="upd_dl">${dmy(T0())}</span><input type="date" id="upd_date" value="${T0()}"></label>
      <textarea id="upd_text" placeholder="Tulis notes / update…"></textarea>
      <div class="updpend" id="upd_pend"></div>
      <div class="g2"><label class="btn ob">📷 Ambil Gambar<input type="file" accept="image/*" capture="environment" id="upd_cam" hidden></label>
        <label class="btn ob">📄 Scan Dokumen<input type="file" accept="image/*" capture="environment" id="upd_scan" hidden></label></div>
      <label class="linkbtn">🖼 Pilih dari galeri<input type="file" accept="image/*" multiple id="upd_gal" hidden></label>
      <button type="button" class="btn savebig" id="upd_save">SIMPAN UPDATE</button>
      <div class="status-err" id="upd_err"></div>
    </div>
    <div class="lampbox">
      <div class="updh">📎 LAMPIRAN FAIL <small>disimpan dalam Box</small></div>
      <label class="btn ob lampadd">📎 Tambah lampiran (PDF, Word, Excel, gambar…)<input type="file" id="lamp_in" multiple hidden accept=".pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt,.csv,.zip,image/*,application/pdf,application/msword,application/vnd.openxmlformats-officedocument.wordprocessingml.document,application/vnd.ms-excel,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/vnd.ms-powerpoint,application/vnd.openxmlformats-officedocument.presentationml.presentation,text/plain,text/csv,application/zip"></label>
      <div class="lampchips" id="lamp_list"></div>
      <div class="avbody lampview" id="lamp_view"><div class="updempty">Tiada lampiran. Fail yang dimuat naik dipapar di sini — ketik untuk skrin penuh.</div></div>
    </div>
    <div class="updfoot"><button type="button" class="btn fcyan" id="upd_pdf">⬇ PDF</button><button type="button" class="btn fgreen" id="upd_share">↗ SHARE</button><button type="button" class="btn fpink" id="upd_rep">📄 LAPORAN</button></div>
  </div>`;
}
function viewImage(src) {
  const el = document.createElement('div'); el.className = 'imgview';
  el.innerHTML = `<img src="${src}"><button class="x">×</button>`;
  el.onclick = () => el.remove();
  $('#popups').appendChild(el);
}
function mountUpdates(sh, r, isNew) {
  const kind = r.type === 'meeting' ? 'mesyuarat' : 'tugasan';
  sh.querySelector('#upd_text').placeholder = `Tulis notes / update ${kind}…`;
  let pend = [];
  const list = sh.querySelector('#upd_list');
  const drawList = () => {
    const u = ups(r).map((x, i) => ({ ...x, _i: i })).sort((a, b) => (a.date || '').localeCompare(b.date || '') || (a.at || 0) - (b.at || 0));
    list.innerHTML = u.length ? u.map((x, n) => `<div class="upditem">
        <div class="uh"><b>UPDATE ${n + 1} · ${dmy(x.date)}</b><button type="button" class="udel" data-del="${esc(x.id)}" title="Padam update">🗑</button></div>
        ${x.text ? `<div class="ut">${esc(x.text)}</div>` : ''}
        ${(x.imgs || []).length ? `<div class="uimgs">${x.imgs.map(nm => `<img data-img="${esc(nm)}" alt="">`).join('')}</div>` : ''}
      </div>`).join('') : `<div class="updempty">Belum ada update. Tambah nota & gambar di bawah.</div>`;
    list.querySelectorAll('img[data-img]').forEach(im => {
      getImg(im.dataset.img).then(d => { if (d) { im.src = d; im.onclick = () => viewImage(d); } else im.classList.add('missing'); });
    });
    list.querySelectorAll('[data-del]').forEach(b => b.onclick = () => {
      if (!b.dataset.c) { b.dataset.c = 1; b.textContent = 'Padam?'; b.classList.add('confirm'); return; }
      r.sk_updates = ups(r).filter(x => x.id !== b.dataset.del);
      if (!isNew) upsert({ ...r }); drawList(); toast('Update dipadam');
    });
  };
  const drawPend = () => {
    const box = sh.querySelector('#upd_pend');
    box.innerHTML = pend.map((p, i) => `<div class="pthumb"><img src="${p.d}"><button type="button" data-rm="${i}">×</button>${p.scan ? '<span>SCAN</span>' : ''}</div>`).join('');
    box.querySelectorAll('[data-rm]').forEach(b => b.onclick = () => { pend.splice(+b.dataset.rm, 1); drawPend(); });
  };
  const add = scan => async e => {
    const files = [...(e.target.files || [])]; e.target.value = '';
    for (const f of files) { try { pend.push({ d: await processImage(f, scan), scan }); } catch (er) { toast('Gagal baca gambar'); } }
    drawPend();
  };
  sh.querySelector('#upd_cam').onchange = add(false);
  sh.querySelector('#upd_scan').onchange = add(true);
  sh.querySelector('#upd_gal').onchange = add(false);
  const dIn = sh.querySelector('#upd_date');
  dIn.onchange = () => { sh.querySelector('#upd_dl').textContent = dmy(dIn.value || T0()); };
  sh.querySelector('#upd_save').onclick = () => {
    const text = sh.querySelector('#upd_text').value.trim();
    if (!text && !pend.length) { sh.querySelector('#upd_err').textContent = 'Tulis nota atau tambah gambar dahulu.'; return; }
    sh.querySelector('#upd_err').textContent = '';
    const uid = newId(), imgs = pend.map((p, i) => { const nm = `${r.id}_${uid}_${i}.jpg`.replace(/[^A-Za-z0-9_.-]/g, '_'); putImg(nm, p.d); return nm; });
    r.sk_updates = [...ups(r), { id: uid, date: dIn.value || T0(), text, imgs, at: Date.now() }];
    if (!isNew) upsert({ ...r });
    pend = []; drawPend(); sh.querySelector('#upd_text').value = '';
    drawList(); list.scrollTop = list.scrollHeight;
    toast(isNew ? 'Update ditambah — tekan Tambah/Simpan untuk simpan rekod' : 'Update disimpan');
    if (!isNew) setTimeout(flushUploads, 2500);
  };
  mountLampiran(sh, r, isNew);
  sh.querySelector('#upd_pdf').onclick = () => exportPdf(r);
  sh.querySelector('#upd_share').onclick = () => shareRecord(r);
  sh.querySelector('#upd_rep').onclick = () => makeReport(r);
  drawList();
}
/* ---------- LAMPIRAN FAIL (Box: share lampiran) ---------- */
function lampName(sh, r, orig) {
  const v = sel => { const el = sh.querySelector(sel); return el && el.value ? el.value.trim() : ''; };
  const isM = r.type === 'meeting';
  const parts = isM
    ? ['MESYUARAT', v('#m_project') || (r.project !== 'MESYUARAT' ? r.project : ''), v('#m_title') || r.title, v('#m_date') || r.start_date]
    : ['TUGASAN', v('#f_project') || r.project, v('#f_sub') || r.subproject, v('#f_title') || r.title, T0()];
  const clean = x => String(x || '').replace(/[\\/:*?"<>|\r\n\t]+/g, '-').replace(/\s+/g, ' ').trim().slice(0, 60);
  const base = parts.map(clean).filter(Boolean).join('_');
  const t = new Date(), hm = String(t.getHours()).padStart(2, '0') + String(t.getMinutes()).padStart(2, '0') + String(t.getSeconds()).padStart(2, '0');
  const o = clean(orig).slice(0, 80) || 'fail';
  return `${base}_${hm}_${o}`.slice(0, 220);
}
function mountLampiran(sh, r, isNew) {
  const list = sh.querySelector('#lamp_list'), view = sh.querySelector('#lamp_view');
  let cur = null;
  const kb = n => { n = Math.max(1, Math.round((+n || 0) / 1024)); return n >= 1024 ? (n / 1024).toFixed(1) + ' MB' : n + ' KB'; };
  const draw = () => {
    const fs = lamps(r);
    list.innerHTML = fs.map((f, i) => `<div class="lampchip ${cur === f.name ? 'on' : ''}" data-lamp="${i}"><span class="ln">📎 ${esc(f.orig || f.name)}</span><small>${kb(f.size)} · ${dmy(f.date || '')}</small><button type="button" class="udel" data-ldel="${i}" title="Padam lampiran">🗑</button></div>`).join('');
    list.querySelectorAll('[data-lamp]').forEach(el => el.onclick = e => { if (!e.target.closest('[data-ldel]')) show(fs[+el.dataset.lamp]); });
    list.querySelectorAll('[data-ldel]').forEach(b => b.onclick = async () => {
      if (!b.dataset.c) { b.dataset.c = 1; b.textContent = 'Padam?'; b.classList.add('confirm'); return; }
      const f = fs[+b.dataset.ldel]; b.textContent = '…';
      const res = N ? await nAsync('lampDelete', f.name) : { ok: true };
      if (!res.ok) { toast('Gagal padam dari Box: ' + (res.error || '')); return; }
      r.sk_files = lamps(r).filter(x => x.name !== f.name);
      if (!isNew) upsert({ ...r });
      if (cur === f.name) { cur = null; view.innerHTML = '<div class="updempty">Lampiran dipadam.</div>'; }
      draw(); toast('Lampiran dipadam dari Box');
    });
    if (!fs.length && !cur) view.innerHTML = '<div class="updempty">Tiada lampiran. Fail yang dimuat naik dipapar di sini — ketik untuk skrin penuh.</div>';
  };
  // paparan penuh dalam kotak; ketik = skrin penuh, ketik semula = saiz asal (sama seperti lampiran emel)
  view.addEventListener('click', ev => { if (!ev.target.closest('a,button') && cur) toggleAttZoom(ev.currentTarget); });
  const show = async f => {
    if (view.classList.contains('zoom')) toggleAttZoom(view);
    cur = f.name; draw();
    view.innerHTML = `<div class="mload">☁ Membuka ${esc(f.orig || f.name)} dari Box…</div>`;
    if (!N || !N.lampOpen) { view.innerHTML = '<div class="empty">Paparan lampiran hanya dalam app Android.</div>'; return; }
    const res = await nAsync('lampOpen', f.name, f.type || '');
    if (cur !== f.name) return;
    renderAttInto(view, res, f.orig || f.name);
  };
  sh.querySelector('#lamp_in').onchange = async e => {
    const files = [...(e.target.files || [])]; e.target.value = '';
    for (const file of files) {
      if (file.size > 30 * 1048576) { toast(`${file.name}: terlalu besar (maks 30 MB)`); continue; }
      const name = lampName(sh, r, file.name);
      view.innerHTML = `<div class="mload">☁ Memuat naik ${esc(file.name)} ke Box…</div>`;
      const b64 = await new Promise(res => { const rd = new FileReader(); rd.onload = () => res(rd.result); rd.onerror = () => res(''); rd.readAsDataURL(file); });
      const res = N ? await nAsync('lampUpload', name, b64, file.type || '') : { ok: true };
      if (!res.ok) { view.innerHTML = `<div class="empty">⚠ Gagal muat naik ${esc(file.name)}: ${esc(res.error || '')}</div>`; continue; }
      const f = { name, orig: file.name, size: file.size, type: file.type || '', date: T0(), at: Date.now() };
      r.sk_files = [...lamps(r), f];
      if (!isNew) upsert({ ...r });
      toast('📎 Dimuat naik ke Box: ' + name, 4000);
      await show(f);
    }
    draw();
  };
  draw();
  const fs = lamps(r); if (fs.length) show(fs[fs.length - 1]);
}
/* Papar hasil AttachView (gambar / PDF / dokumen / teks) dalam satu bekas */
async function renderAttInto(body, r, name) {
  if (!r.ok) { body.innerHTML = `<div class="empty">⚠ Tidak dapat membuka: ${esc(r.error || '')}</div>`; return; }
  if (r.kind === 'image') body.innerHTML = `<img class="avimg" src="${r.data}" alt="${esc(name)}">`;
  else if (r.kind === 'text') body.innerHTML = `<pre class="avtext">${esc(r.text)}</pre>`;
  else if (r.kind === 'html' || r.kind === 'htmldoc') {
    const fr = document.createElement('iframe');
    fr.setAttribute('sandbox', 'allow-same-origin'); fr.className = 'pvframe avframe';
    fr.srcdoc = r.kind === 'htmldoc' ? r.html : `<!DOCTYPE html><html><head><meta charset="utf-8"><style>body{font-family:Roboto,Arial,sans-serif;font-size:14px;color:#202124;margin:14px;line-height:1.5}table{border-collapse:collapse;margin:8px 0;max-width:none}td{border:1px solid #d0d5dd;padding:4px 8px;vertical-align:top;white-space:pre-wrap;overflow-wrap:break-word;min-width:60px;max-width:420px}.tw{overflow:visible}h3{margin:16px 0 6px;font-size:15px}.slide{border:1px solid #d0d5dd;border-radius:8px;padding:10px 14px;margin:0 0 12px}.sn{font-size:12px;color:#667085;margin-bottom:4px}</style></head><body>${r.html}</body></html>`;
    fr.onload = () => { fitAttFrame(fr); try { fr.contentDocument.addEventListener('click', ev => { if (!ev.target.closest('a')) toggleAttZoom(body); }); } catch (e) { } };
    body.innerHTML = ''; body.appendChild(fr);
  } else if (r.kind === 'pdf') {
    body.innerHTML = `<div class="avpages"></div><div class="mload">Halaman 0 / ${r.pages}</div>`;
    const wrap = body.querySelector('.avpages'), w = Math.round(Math.min(1600, (body.clientWidth || 700) * (window.devicePixelRatio || 1.5)));
    for (let p = 0; p < r.pages; p++) {
      if (!document.body.contains(body) || !wrap.isConnected) return;
      const pg = await nAsync('attPage', p, w);
      if (!pg.data || !wrap.isConnected) break;
      wrap.insertAdjacentHTML('beforeend', `<img class="avpage" src="${pg.data}" alt="Halaman ${p + 1}">`);
      const pl = body.querySelector('.mload'); if (pl) pl.textContent = p + 1 < r.pages ? `Halaman ${p + 1} / ${r.pages}…` : `${r.pages} halaman · ketik untuk skrin penuh`;
    }
  } else body.innerHTML = `<div class="empty">Pratonton tidak tersedia untuk jenis fail ini (${esc(r.type || name)}). Fail tersimpan dalam Box.</div>`;
}
function recordText(r) {
  const isM = r.type === 'meeting', L = [];
  L.push(`${isM ? 'MESYUARAT' : 'TUGASAN'}: ${r.title}`);
  if (r.project && r.project !== 'MESYUARAT') L.push(`Projek: ${r.project}${r.subproject && r.subproject !== 'MESYUARAT' ? ' › ' + r.subproject : ''}`);
  if (isM) { L.push(`Tarikh: ${dmy(r.start_date)} ${r.meeting_time || ''}${r.end_time ? '–' + r.end_time : ''}`); if (r.location) L.push(`Lokasi: ${r.location}`); if (r.lead) L.push(`Pengerusi: ${r.lead}`); }
  else { L.push(`Tempoh: ${dmy(r.start_date)} → ${dmy(r.due_date)}`); if (r.lead) L.push(`Lead: ${r.lead}`); L.push(`Status: ${isDone(r) ? 'DONE' + (r.done_date ? ' (' + dmy(r.done_date) + ')' : '') : isLate(r) ? 'LEWAT' : 'IN PROGRESS'}`); }
  if (r.notes) L.push('', isM ? 'Agenda / Nota:' : 'Noted:', r.notes);
  const u = ups(r).slice().sort((a, b) => (a.date || '').localeCompare(b.date || ''));
  if (u.length) { L.push('', 'UPDATE:'); u.forEach((x, i) => L.push(`${i + 1}. [${dmy(x.date)}] ${x.text || ''}${(x.imgs || []).length ? ` (${x.imgs.length} gambar)` : ''}`)); }
  return L.join('\n');
}
function shareRecord(r) {
  const t = recordText(r);
  if (N) N.share(r.title, t); else { navigator.clipboard && navigator.clipboard.writeText(t); toast('Disalin'); }
}
/* v5.35: PDF laporan ikut template FHSB "Laporan Kemas Kini" (tanpa ringkasan status / analisis AI / nota susulan) */
async function reportHtml(r, reportText, opt) {
  opt = opt || {}; const withLogo = opt.logo !== false;
  const u = ups(r).slice().sort((a, b) => (a.date || '').localeCompare(b.date || '') || (a.at || 0) - (b.at || 0)), isM = r.type === 'meeting';
  const proj = r.project && r.project !== 'MESYUARAT' ? r.project : '', sub = r.subproject && r.subproject !== 'MESYUARAT' ? r.subproject : '';
  const nImg = u.reduce((n, x) => n + (x.imgs || []).length, 0);
  const done = isDone(r), late = !done && isLate(r);
  const stTxt = isM ? (r.status === 'DONE' ? 'Selesai' : 'Dijadualkan') : done ? 'Selesai' : late ? 'Lewat' : 'Dalam Tindakan';
  const stCls = stTxt === 'Selesai' ? 'ok' : stTxt === 'Lewat' ? 'bad' : 'ip';
  const prog = isM ? '' : done ? 100 : 50;
  const dates = u.map(x => x.date).filter(Boolean);
  const tempoh = isM ? `${dmy(r.start_date)}${r.meeting_time ? ', ' + r.meeting_time : ''}${r.end_time ? ' – ' + r.end_time : ''}`
    : `${dmy(r.start_date || dates[0])} – ${dmy(r.due_date || dates[dates.length - 1])}`;
  let nama = 'KHAIRUL ANUAR JOHARI'; try { nama = (mailSig() || '').split('\n')[0].trim() || nama; } catch (e) { }
  const now = new Date(), title = isM ? 'Laporan Mesyuarat' : 'Laporan Kemas Kini';
  const L = isM
    ? [['Mesyuarat', r.title], ['Projek', proj], ['Pengerusi', r.lead], ['Lokasi', r.location]]
    : [['Nama Projek', proj], ['Module', sub], ['Tugasan', r.title], ['Pegawai Pelapor', r.lead]];
  const R = [[isM ? 'Tarikh / Masa' : 'Tempoh Rekod', tempoh], ['Tarikh Laporan', dmy(T0())], ['Bil. Gambar', String(nImg)], ['Bil. Kemas Kini', String(u.length)]];
  const kv = a => a.filter(x => x[1]).map(x => `<div><b>${x[0]}:</b> ${esc(x[1])}</div>`).join('');
  // baris jadual: satu baris bagi setiap gambar (update tanpa gambar = satu baris)
  const rowsArr = [];
  u.forEach((x, ui) => { const im = x.imgs || []; if (!im.length) rowsArr.push({ x, ui, nm: '', k: 0, n: 0 }); else im.forEach((nm, k) => rowsArr.push({ x, ui, nm, k: k + 1, n: im.length })); });
  let rows = '';
  for (let i = 0; i < rowsArr.length; i++) {
    const o = rowsArr[i], last = o.ui === u.length - 1 && (o.k === o.n);
    const src = o.nm ? await getImg(o.nm) : '';
    const who = o.x.by || r.lead || '';
    rows += `<tr class="rw"><td class="c1"><b>${dmy(o.x.date)}</b>${o.n ? `<small>Gambar ${o.k} / ${o.n}</small>` : `<small>Kemas kini ${o.ui + 1}</small>`}</td>
      <td class="c2">${src ? `<img src="${src}"><small>Ruj: ${esc(o.nm.replace(/\.[a-z0-9]+$/i, ''))}</small>` : '<span class="dash">-</span>'}</td>
      <td class="c3"><i>1. TARIKH</i><b>${dmy(o.x.date)}</b><i>2. PERKARA</i><b>${esc(r.title)}</b><i>3. REPORT INFO</i><span class="ri">${o.k <= 1 && o.x.text ? esc(o.x.text) : '-'}</span></td>
      <td class="c4">${last ? `<span class="pill ${stCls}">${stTxt}</span><small>Dikemas kini ${dmy(o.x.date)}${o.x.at ? ' ' + hm(o.x.at) : ''}${who ? ' oleh ' + esc(who) : ''}</small>` : '<span class="dash">-</span>'}</td></tr>`;
  }
  const foot = `${title} · ${proj || r.title}`;
  return `<!DOCTYPE html><html><head><meta charset="utf-8"><style>
@page{size:A4;margin:16mm 17mm 18mm;@bottom-left{content:"${foot.replace(/"/g, "'")}";font:8.5pt Helvetica,Arial,sans-serif;color:#637284}@bottom-right{content:"Halaman " counter(page) " dari " counter(pages);font:8.5pt Helvetica,Arial,sans-serif;color:#637284}}
*{box-sizing:border-box}body{font-family:Helvetica,Arial,sans-serif;color:#1d2230;margin:0;font-size:10pt;-webkit-print-color-adjust:exact;print-color-adjust:exact}
.hd{display:flex;align-items:center;gap:28px;padding-bottom:12px;border-bottom:2px solid #1d2230}
.lg{width:auto;text-align:left}.lg img{width:62px;height:62px;object-fit:contain;display:block;margin:0 0 4px 12px}.lg span{display:block;font-size:6.8pt;font-weight:700;letter-spacing:.02em;text-align:left;white-space:nowrap}
.hd h1{margin:0;font-size:22pt;letter-spacing:.02em}.hd .g{font-size:8.5pt;color:#637284;margin-top:4px}
.info{display:grid;grid-template-columns:1fr 1fr;gap:0 24px;background:#f4f7fb;border:1px solid #dde5ef;padding:12px 14px;margin:16px 0 18px;line-height:1.75;font-size:10pt}
h2{font-size:12.5pt;letter-spacing:.08em;margin:18px 0 10px;padding-bottom:6px;border-bottom:1px solid #dde3ea;text-transform:uppercase}
p{margin:0 0 6px;line-height:1.6;font-size:10.5pt}.sk{font-size:9.5pt;color:#5b6f86}.nt{white-space:pre-wrap;background:#fafbfc;border-left:3px solid #c8102e;padding:8px 10px;margin-top:8px;font-size:10pt;line-height:1.55}
table{width:100%;border-collapse:collapse;border:1px solid #d5dde8;font-size:9.5pt}thead{display:table-header-group}
th{background:#eef2f8;text-align:left;padding:7px 8px;border-bottom:1px solid #d5dde8;font-size:10pt}
.gh td{background:#f5f4f4;padding:6px 10px}.gh td:first-child{border-left:4px solid #c8102e}.gh small{display:block;font-size:7.5pt;letter-spacing:.12em;color:#8a5a62;font-weight:700}.gh b{font-size:11pt}
.gh .rt{text-align:right;font-size:8pt;color:#637284}.gh .rt b{display:block;color:#c8102e;font-size:9.5pt}.gh .rt b.ok{color:#16833a}
tr.rw{page-break-inside:avoid;break-inside:avoid}tr.rw td{border-top:1px solid #d5dde8;border-right:1px solid #d5dde8;padding:9px 8px;vertical-align:top}
.c1{width:15%}.c1 b{display:block;font-size:10pt}.c1 small{color:#637284;font-size:8pt}
.c2{width:35%}.c2 img{width:100%;max-height:230px;object-fit:cover;display:block}.c2 small{display:block;color:#637284;font-size:7.5pt;margin-top:3px;word-break:break-all}
.c3{width:29%}.c3 i{display:block;font-style:normal;font-size:7.5pt;letter-spacing:.12em;color:#4d5b6d;font-weight:700;margin-top:6px}.c3 i:first-child{margin-top:0}.c3 b{display:block;font-size:10pt}.c3 .ri{display:block;white-space:pre-wrap;font-size:9.5pt;line-height:1.45}
.c4{width:21%}.c4 small{display:block;color:#637284;font-size:7.5pt;margin-top:6px}.dash{color:#637284}
.pill{display:inline-block;padding:2px 7px;font-size:8.5pt;font-weight:700;border:1px solid}.pill.ok{color:#16833a;background:#e9f7ee;border-color:#8fd3a5}.pill.ip{color:#8a5a00;background:#fff6dd;border-color:#e3c15a}.pill.bad{color:#b0102a;background:#fdeaea;border-color:#eba0a8}
.sig{margin-top:34px;padding-top:14px;border-top:1px solid #dde3ea;page-break-inside:avoid}.sig h4{margin:0 0 6px;font-size:11pt}.sig div{display:flex;font-size:10pt}.sig div span{width:130px}
</style></head><body>
<div class="hd">${withLogo ? '<div class="lg"><img src="fhsb_logo.jpg"><span>FARADISSE HIGH SDN BHD</span></div>' : ''}<div><h1>${title}</h1><div class="g">Dijana pada ${dmy(T0())}, ${hm(now)} · Laporan Penuh</div></div></div>
<div class="info"><div>${kv(L)}</div><div>${kv(R)}</div></div>
<h2>1. Pengenalan &amp; Objektif</h2>
<p>Laporan ini adalah asas kepada update semasa. Setiap kemas kini direkodkan berdasarkan gambar fizikal dan penerangan status lapangan yang disertakan bagi memastikan laporan semasa.</p>
<div class="sk">Skop laporan: ${u.length} kemas kini, ${nImg} gambar.</div>
${r.notes ? `<div class="nt"><b>${isM ? 'Agenda / Nota' : 'Noted'}:</b>\n${esc(r.notes)}</div>` : ''}
<h2>2. Kemas Kini</h2>
<table><thead><tr><th>Tarikh</th><th>Rujukan Gambar</th><th>Penerangan</th><th>Status</th></tr></thead><tbody>
<tr class="gh"><td colspan="3"><small>${esc([proj, sub].filter(Boolean).join(' ').toUpperCase() || (isM ? 'MESYUARAT' : 'TUGASAN'))}</small><b>${esc(r.title)}</b></td><td class="rt">${nImg} gambar${prog !== '' ? `<b class="${prog === 100 ? 'ok' : ''}">Progress ${prog}%</b>` : ''}</td></tr>
${rows || '<tr class="rw"><td colspan="4" class="dash" style="padding:14px">Tiada kemas kini direkodkan.</td></tr>'}
</tbody></table>
<div class="sig"><h4>Disediakan oleh;</h4><div><span>Nama :</span>${esc(nama)}</div></div>
</body></html>`;
}
async function exportPdf(r, reportText) {
  // v5.36: pilih PDF dengan atau tanpa logo FHSB
  const last = P.get('pdf_logo') !== '0';
  openSheet('JANA PDF LAPORAN', `<div class="note">Pilih jenis header laporan:</div>
    <div class="pdfopt">
      <button class="btn ${last ? 'amb' : ''}" data-logo="1"><img src="fhsb_logo.jpg" alt=""><span><b>Dengan logo FHSB</b><small>Logo &amp; nama Faradisse High Sdn Bhd</small></span></button>
      <button class="btn ${!last ? 'amb' : ''}" data-logo="0"><span class="nolg">—</span><span><b>Tanpa logo</b><small>Tajuk laporan sahaja</small></span></button>
    </div>`, (sh, close) => {
    sh.querySelectorAll('[data-logo]').forEach(b => b.onclick = async () => {
      const logo = b.dataset.logo === '1'; P.set('pdf_logo', logo ? '1' : '0'); close();
      toast('Menyediakan PDF…');
      const html = await reportHtml(r, reportText, { logo });
      if (N && N.printHtml) N.printHtml((r.type === 'meeting' ? 'Mesyuarat ' : 'Tugasan ') + r.title, html);
      else { const w = window.open(''); if (w) { w.document.write(html); w.document.close(); } }
    });
  });
}
async function makeReport(r) {
  const isM = r.type === 'meeting';
  let close2 = openSheet('LAPORAN · CLAUDE', `<div class="note">Menjana laporan ${isM ? 'mesyuarat' : 'tugasan'} daripada butiran & semua update…</div><div class="empty">⏳</div>`, null);
  const res = await nAsync('claude', 'Anda pegawai PMO. Tulis dalam Bahasa Melayu formal, teks biasa tanpa markdown (guna • untuk poin).',
    `Tulis ${isM ? 'LAPORAN MESYUARAT / MINIT RINGKAS' : 'LAPORAN KEMAJUAN TUGASAN'} berdasarkan maklumat di bawah. Struktur: 1) Ringkasan, 2) Perkara / kemajuan utama mengikut tarikh, 3) Isu & risiko, 4) Tindakan susulan (siapa/bila jika ada). Jangan reka fakta yang tiada.\n\n${recordText(r)}`, 1500);
  close2();
  if (!res.ok) {
    // v5.37: laporan PDF (template FHSB) tidak perlukan Claude — teruskan tanpa teks AI
    const bad = /401|x-api-key|api key|authentication/i.test(res.error || '');
    toast(bad ? 'Claude API key tidak sah — semak Tetapan › Claude API. Laporan PDF dijana tanpa teks AI.' : 'Claude tidak dapat dihubungi — laporan PDF dijana tanpa teks AI.', 6000);
    exportPdf(r); return;
  }
  openSheet('LAPORAN · CLAUDE', `
    <div class="fld"><textarea id="rp_text" style="min-height:52vh;font-size:14.5px;line-height:1.55">${esc(res.text.trim())}</textarea></div>
    <div class="actions"><button class="btn" id="rp_copy">Salin</button><button class="btn" id="rp_share">↗ Kongsi</button><button class="btn" id="rp_pdf">⬇ PDF (dengan gambar)</button><span class="sp"></span><button class="btn amb" id="rp_save">Simpan sebagai update</button></div>`,
    (sh, close) => {
      const txt = () => sh.querySelector('#rp_text').value;
      sh.querySelector('#rp_copy').onclick = () => { try { navigator.clipboard.writeText(txt()); toast('Disalin'); } catch (e) { toast('Tidak dapat salin'); } };
      sh.querySelector('#rp_share').onclick = () => { if (N) N.share('Laporan: ' + r.title, txt()); };
      sh.querySelector('#rp_pdf').onclick = () => exportPdf(r, txt());
      sh.querySelector('#rp_save').onclick = () => {
        const cur = DB.find(x => x.id === r.id) || r;
        cur.sk_updates = [...ups(cur), { id: newId(), date: T0(), text: 'LAPORAN\n' + txt(), imgs: [], at: Date.now() }];
        r.sk_updates = cur.sk_updates; upsert({ ...cur }); close(); toast('Laporan disimpan sebagai update');
        const s2 = document.querySelectorAll('.sheet'); const top = s2[s2.length - 1]; if (top && top.querySelector('#upd_list')) top.querySelector('#rt_upd') ? top.querySelector('#rt_upd').click() : null;
      };
    }, 'wide');
}

/* ---------- Paparan emel asal (kanan) ---------- */
function getPreview(id) {
  if (N && N.getEmailPreview) { try { return JSON.parse(N.getEmailPreview(id)); } catch (e) { return {}; } }
  return { html: localStorage.getItem('sk_prev_' + id) || '', img: localStorage.getItem('sk_pimg_' + id) || '' };
}
function savePreview(id, kind, v) {
  if (N && N.saveEmailHtml) { kind === 'img' ? N.saveEmailImage(id, v) : N.saveEmailHtml(id, v); }
  else localStorage.setItem((kind === 'img' ? 'sk_pimg_' : 'sk_prev_') + id, v);
}
function textEmailHtml(text, subject) {
  return `<!DOCTYPE html><html><head><meta charset="utf-8"><style>html,body{margin:0;background:#fff;color:#202124;font-family:Roboto,Arial,sans-serif;font-size:14px}
  .hd{padding:14px 16px 12px;border-bottom:1px solid #e3e6ea;background:#f6f8fb}.sj{font-size:17px;font-weight:600;color:#111}.mt{font-size:12.5px;color:#5f6368;margin-top:6px}
  pre{white-space:pre-wrap;font-family:inherit;margin:0;padding:14px 16px;overflow-wrap:anywhere}</style></head><body>
  <div class="hd"><div class="sj">${esc(subject || '(emel ditampal)')}</div><div class="mt">Ditampal / dikongsi ke app · ${dmy(T0())}</div></div><pre>${esc(text)}</pre></body></html>`;
}
function previewPanel() {
  return `<div class="eprev">
    <div class="ephead"><button type="button" class="updtab on" id="rt_upd">📝 NOTES / UPDATE</button><span class="sp"></span>
      <div class="pvtabs"><button type="button" data-pv="email">Emel</button><button type="button" data-pv="img">Screenshot</button></div></div>
    ${updPane()}
    <div id="pv_wrap" class="hidden"><div class="epbody" id="pv_body"></div>
    <div class="epfoot"><label class="btn ghost">📷 Tambah screenshot<input type="file" accept="image/*" id="pv_file" hidden></label>
      <button type="button" class="btn ghost" id="pv_del">Buang screenshot</button><span class="sp"></span><span class="pvhint" id="pv_hint"></span></div></div>
  </div>`;
}
function mountPreview(sh, id) {
  let pv = getPreview(id), mode = pv.img ? 'img' : 'email';
  const body = sh.querySelector('#pv_body');
  const draw = () => {
    sh.querySelectorAll('[data-pv]').forEach(b => b.classList.toggle('on', b.dataset.pv === mode));
    sh.querySelector('#pv_del').style.display = pv.img ? '' : 'none';
    sh.querySelector('#pv_hint').textContent = pv.html ? '' : (pv.img ? '' : '');
    body.innerHTML = '';
    if (mode === 'img' && pv.img) {
      const im = document.createElement('img'); im.src = pv.img; im.className = 'pvimg'; body.appendChild(im);
    } else if (mode === 'email' && pv.html) {
      const fr = document.createElement('iframe');
      fr.setAttribute('sandbox', 'allow-same-origin allow-popups allow-popups-to-escape-sandbox');
      fr.className = 'pvframe'; fr.srcdoc = pv.html;
      fr.onload = () => { try { const d = fr.contentDocument; fr.style.height = Math.max(400, d.documentElement.scrollHeight + 4) + 'px'; } catch (e) { } };
      body.appendChild(fr);
    } else {
      body.innerHTML = `<div class="pvempty"><div class="ic">✉</div>${mode === 'img'
        ? 'Belum ada screenshot.<br>Tekan <b>📷 Tambah screenshot</b> untuk pilih gambar emel dari galeri.'
        : 'Tiada salinan emel untuk mesyuarat ini.<br>Mesyuarat yang dikesan dari imbasan emel akan memaparkan emel asal di sini.<br><br>Untuk mesyuarat lama, tekan ⚙ Tetapan → <b>Imbas semula semua</b>, atau tambah screenshot.'}</div>`;
    }
  };
  const showPv = on => { sh.querySelector('#pv_wrap').classList.toggle('hidden', !on); sh.querySelector('#upd_pane').classList.toggle('hidden', on); sh.querySelector('#rt_upd').classList.toggle('on', !on); };
  sh.querySelectorAll('[data-pv]').forEach(b => b.onclick = () => { mode = b.dataset.pv; showPv(true); draw(); });
  sh.querySelector('#rt_upd').onclick = () => { showPv(false); sh.querySelectorAll('[data-pv]').forEach(x => x.classList.remove('on')); };
  sh.querySelector('#pv_file').onchange = e => {
    const f = e.target.files && e.target.files[0]; if (!f) return;
    const rd = new FileReader();
    rd.onload = () => {
      const im = new Image();
      im.onload = () => {
        const max = 1600, sc = Math.min(1, max / im.width), cv = document.createElement('canvas');
        cv.width = Math.round(im.width * sc); cv.height = Math.round(im.height * sc);
        cv.getContext('2d').drawImage(im, 0, 0, cv.width, cv.height);
        const url = cv.toDataURL('image/jpeg', 0.85);
        savePreview(id, 'img', url); pv.img = url; mode = 'img'; draw(); toast('Screenshot disimpan');
      };
      im.src = rd.result;
    };
    rd.readAsDataURL(f);
  };
  sh.querySelector('#pv_del').onclick = () => { savePreview(id, 'img', ''); pv.img = ''; mode = 'email'; draw(); };
  draw();
  sh.querySelectorAll('[data-pv]').forEach(x => x.classList.remove('on'));
}
function openPasteEmail(prefill, auto) {
  openSheet('EMEL → MESYUARAT', `
    <div class="note">Tampal kandungan emel (atau kongsi emel dari Gmail/Outlook ke app ini). Claude akan kenal pasti mesyuarat, tarikh dan masa.</div>
    <div class="fld"><label>Kandungan emel</label><textarea id="p_text" style="min-height:180px">${esc(prefill || '')}</textarea></div>
    <div class="actions"><span class="sp"></span><button class="btn pri" id="p_go">Analisis dengan Claude</button></div>
    <div id="p_res"></div>`, (sh, close) => {
    const go = async () => {
      const txt = sh.querySelector('#p_text').value.trim(); if (!txt) return;
      const btn = sh.querySelector('#p_go'); btn.disabled = true; btn.textContent = 'Menganalisis…';
      const subj = (/^(?:SUBJEK|Subject|Perkara)\s*:\s*(.+)$/im.exec(txt) || [])[1] || '';
      const r = await nAsync('extractMeetings', subj, '', new Date().toString(), txt);
      btn.disabled = false; btn.textContent = 'Analisis semula';
      const res = sh.querySelector('#p_res');
      if (!r.ok) { res.innerHTML = `<div class="status-err">${esc(r.error)}</div>`; return; }
      const ms = (r.meetings || []).map(m => ({ ...m, id: newId(), email_subject: subj }));
      if (!ms.length) { res.innerHTML = '<div class="empty">Tiada mesyuarat dikesan dalam emel ini.</div>'; return; }
      res.innerHTML = ms.map((m, i) => `<label class="toggle" style="align-items:flex-start;background:rgba(255,176,32,.06);border:1px solid rgba(255,176,32,.3);border-radius:10px;padding:10px">
          <input type="checkbox" data-i="${i}" checked><span><b>${esc(m.title)}</b>${m.cancelled ? ' <span style="color:var(--red)">(DIBATALKAN)</span>' : ''}<br>
          <span style="font-family:var(--mono);font-size:13px;color:var(--amber)">${dmy(normDate(m.date))} · ${esc(m.start_time || '--:--')}${m.end_time ? '–' + esc(m.end_time) : ''}</span><br>
          <span style="color:var(--dim);font-size:13px">${esc(m.location || '')} ${m.organizer ? '· ' + esc(m.organizer) : ''}</span></span></label>`).join('') +
        '<div class="actions"><span class="sp"></span><button class="btn amb" id="p_save">Simpan ke app</button></div>';
      res.querySelector('#p_save').onclick = () => {
        const pick = ms.filter((_, i) => res.querySelector(`[data-i="${i}"]`).checked);
        const o = mergeMeetings(pick, 'email');
        const html = textEmailHtml(sh.querySelector('#p_text').value, subj);
        o.map.forEach(x => { if (!getPreview(x.to).html) savePreview(x.to, 'html', html); });
        close(); toast(`${o.added} ditambah, ${o.updated} dikemas kini${o.cancelled ? `, ${o.cancelled} dibatalkan` : ''}`); TAB = 'projek'; render();
      };
    };
    sh.querySelector('#p_go').onclick = go;
    if (auto && prefill) go();
  });
}
function openAddMenu() {
  openSheet('TAMBAH', `<div class="menu">
    <button class="btn" data-a="task">✚ Task baru<small>Tugasan projek (kiri dalam tab Projek)</small></button>
    <button class="btn" data-a="mtg" style="border-color:var(--amber)">◷ Mesyuarat baru<small>Peringatan popup 1 hari & 5 jam sebelum</small></button>
    <button class="btn" data-a="paste" style="border-color:var(--violet)">📧 Tampal emel → Claude<small>Ekstrak tarikh & masa mesyuarat secara automatik</small></button>
    <button class="btn" data-a="mail" style="border-color:var(--cyan)">✉ Emel baru<small>Tulis sendiri atau minta Claude tulis (boleh guna suara)</small></button>
    <button class="btn" data-a="scan">⟳ Imbas peti masuk sekarang<small>IMAP + Claude API (lihat Tetapan)</small></button></div>`, (sh, close) => {
    sh.querySelectorAll('[data-a]').forEach(b => b.onclick = () => { close(); ({ task: () => openTaskEditor(), mtg: () => openMeetingEditor(), paste: () => openPasteEmail(''), mail: () => openComposer(null, 'new'), scan: () => scanEmail(true) })[b.dataset.a](); });
  });
}
function openShare() {
  openSheet('KONGSI', `<div class="menu">
    <button class="btn" data-a="sum">Ringkasan status (teks)<small>WhatsApp / Telegram / emel</small></button>
    <button class="btn" data-a="csv">Export CSV<small>Semua rekod (task + mesyuarat)</small></button></div>`, (sh, close) => {
    sh.querySelector('[data-a=sum]').onclick = () => {
      const s = stats(), up = upcoming();
      const txt = `STATUS KERJA — ${dmy(T0())}\nSiap ${s.done.length}/${s.T.length} · In Progress ${s.ip.length} · Lewat ${s.late.length}\n\n` +
        s.byProject.map(p => `◆ ${p.n}: ${p.done}/${p.total}`).join('\n') +
        (s.late.length ? `\n\nLEWAT:\n` + s.late.map(t => `• ${t.title} (${t.lead || '-'}, due ${dmy(t.due_date)})`).join('\n') : '') +
        (s.due7.length ? `\n\nDUE 7 HARI:\n` + s.due7.map(t => `• ${t.title} (${dmy(t.due_date)})`).join('\n') : '') +
        (up.length ? `\n\nMESYUARAT:\n` + up.slice(0, 8).map(m => `• ${dmy(m.start_date)} ${m.meeting_time || ''} — ${m.title}${m.location ? ' @ ' + m.location : ''}`).join('\n') : '');
      if (N) N.share('Status Kerja', txt); else { navigator.clipboard && navigator.clipboard.writeText(txt); toast('Disalin'); }
      close();
    };
    sh.querySelector('[data-a=csv]').onclick = () => { const c = toCsv(DB.filter(t => !t.deleted)); if (N) N.share('status_kerja.csv', c); else toast('CSV ' + c.length + ' bait'); close(); };
  });
}
function openSettings() {
  const v = k => esc(P.get(k));
  const lastScan = +P.get('imap_last_scan') || 0, scanErr = P.get('imap_last_error');
  const exact = N ? N.canExactAlarm() : true, notif = N ? N.notificationsEnabled() : true;
  openSheet('TETAPAN', `
    <h3 style="border:0;padding:0;margin-top:0">TEMA</h3>
    <div class="themepick">${Object.entries(THEMES).map(([k, t]) => `<button type="button" data-theme-pick="${k}" class="${(P.get('theme') || 'neon') === k ? 'on' : ''}"><div class="tp ${k}"></div><span class="tn">${t.name}</span></button>`).join('')}</div>
    <h3>DATABASE CSV · NEXTCLOUD</h3>
    <div class="fld"><label>Link share</label><input id="s_url" value="${esc(cfg().url)}"></div>
    <div class="g2"><div class="fld"><label>Kata laluan share (jika ada)</label><input id="s_pass" type="password" value="${v('cloud_pass')}"></div>
      <div class="fld"><label>Nama fail</label><input id="s_file" value="${esc(cfg().file)}"></div></div>
    <div class="note">Semua rekod (task + mesyuarat) disimpan dalam fail CSV di link share. App sync automatik bila dibuka dan setiap kali ada perubahan. Data juga disimpan dalam telefon — boleh guna tanpa internet, sync bila online.<br><br>Share mesti ada kebenaran <b>'Allow upload and editing'</b>. Jika link ialah share folder, fail di atas akan dicipta di dalam folder itu.</div>
    <div class="actions"><button class="btn" id="s_test">Uji & Sync sekarang</button></div>
    <div class="fld" style="margin-top:12px"><label>Link share lama (untuk import data dari app versi lama)</label><input id="s_oldurl" value="${esc(P.get('old_url') || OLD_URL)}"></div>
    <div class="actions" style="margin-top:0"><button class="btn ghost" id="s_old">Import dari link lama</button></div>
    <div id="s_cloudst" class="${P.get('last_sync_err') ? 'status-err' : 'status-ok'}">${P.get('last_sync_err') ? esc(P.get('last_sync_err')) : (P.get('last_sync') ? 'Sync terakhir ' + dmy(iso(new Date(+P.get('last_sync')))) + ' ' + hm(+P.get('last_sync')) : '')}</div>

    <h3>CLAUDE API</h3>
    <div class="fld"><label>Kunci API (sk-ant-…)</label><input id="s_ckey" type="password" value="${v('claude_key')}" placeholder="dari console.anthropic.com → API Keys"></div>
    <div class="fld"><label>Model</label><input id="s_cmodel" value="${esc(P.get('claude_model') || 'claude-haiku-5-5')}"><div class="hint">Haiku: murah & pantas untuk baca emel. Tukar ke claude-sonnet-5-5 untuk laporan lebih mendalam.</div></div>
    <div class="actions"><button class="btn" id="s_ctest">Uji Claude</button></div><div id="s_cst"></div>

    <h3>EMEL (IMAP) — JEJAK MESYUARAT</h3>
    <div class="sugg" style="margin-bottom:10px">${[['Gmail', 'imap.gmail.com'], ['Outlook / M365', 'outlook.office365.com'], ['Yahoo', 'imap.mail.yahoo.com'], ['cPanel / lain', 'mail.' + (P.get('imap_user').split('@')[1] || 'domain.com.my')]].map(([l, h]) => `<button type="button" data-host="${h}">${l}</button>`).join('')}</div>
    <div class="g2"><div class="fld"><label>Server IMAP</label><input id="s_ihost" value="${v('imap_host')}" placeholder="imap.gmail.com"></div>
      <div class="fld"><label>Port (SSL)</label><input id="s_iport" inputmode="numeric" value="${esc(P.get('imap_port') || '993')}"></div></div>
    <div class="g2"><div class="fld"><label>Emel</label><input id="s_iuser" value="${v('imap_user')}" placeholder="nama@syarikat.com.my"></div>
      <div class="fld"><label>Kata laluan / App password</label><input id="s_ipass" type="password" value="${v('imap_pass')}"></div></div>
    <div class="g3"><div class="fld"><label>Folder (* = semua)</label><input id="s_ifold" value="${esc(P.get('imap_folder') || '*')}"></div>
      <div class="fld"><label>Imbas (hari)</label><input id="s_idays" inputmode="numeric" value="${esc(P.get('imap_days') || '180')}"></div>
      <div class="fld"><label>Setiap (minit)</label><select id="s_iint">${[15, 30, 60, 120, 240].map(n => `<option ${(+P.get('imap_interval') || 60) === n ? 'selected' : ''}>${n}</option>`).join('')}</select></div></div>
    <label class="toggle"><input type="checkbox" id="s_iauto" ${P.get('imap_auto') === '0' ? '' : 'checked'}> Imbas automatik di latar belakang</label>
    <div class="note warn">Gmail: aktifkan 2-Step Verification dan guna <b>App Password</b>. Microsoft 365/Outlook syarikat biasanya menyekat IMAP kata laluan — jika gagal, guna butang <b>Kongsi → Status Kerja</b> dalam app Outlook/Gmail, atau + → Tampal emel.</div>
    <div class="actions"><button class="btn" id="s_iscan">Simpan & imbas sekarang</button><button class="btn ghost" id="s_irescan">Imbas semula semua (jemputan lama)</button></div>
    <div class="${scanErr ? 'status-err' : 'status-ok'}" id="s_ist">${scanErr ? esc(scanErr) : lastScan ? 'Imbasan terakhir ' + dmy(iso(new Date(lastScan))) + ' ' + hm(lastScan) : ''}</div>

    ${mailSettingsHtml()}
    ${waSettingsHtml()}

    <h3>KALENDAR ANDROID</h3>
    <div class="note">Papar mesyuarat & task Status Kerja dalam app Kalendar telefon/tablet (Xiaomi Calendar, Google Calendar dll). Dikemas kini automatik setiap kali ada perubahan, termasuk pindaan & pembatalan dari emel. Ketik acara dalam kalendar untuk buka rekod dalam app ini.</div>
    <label class="toggle"><input type="checkbox" id="s_calon" ${P.get('cal_on') === '1' && N && N.calendarPermission() ? 'checked' : ''}> Papar dalam Kalendar Android</label>
    <div class="fld"><label>Kalendar sasaran</label><select id="s_caltgt">${calTargets()}</select>
      <div class="hint">"Status Kerja" = kalendar khas dalam peranti ini. Pilih akaun Google untuk lihat juga di peranti lain / web (acara akan disimpan dalam akaun itu).</div></div>
    <label class="toggle"><input type="checkbox" id="s_caltasks" ${P.get('cal_tasks') === '0' ? '' : 'checked'}> Masukkan task (acara seharian pada tarikh due)</label>
    <label class="toggle"><input type="checkbox" id="s_calalarm" ${P.get('cal_alarm') === '1' ? 'checked' : ''}> Peringatan kalendar juga (1 hari & 5 jam) — app ini sudah ada popup sendiri</label>
    <div class="actions"><button class="btn" id="s_calsync">Sync ke kalendar sekarang</button><button class="btn ghost" id="s_calopen">Buka Kalendar Android</button></div>
    <div id="s_calst" class="${P.get('cal_err') ? 'status-err' : 'status-ok'}">${P.get('cal_err') ? esc(P.get('cal_err')) : (+P.get('cal_last') ? 'Sync kalendar terakhir ' + hm(+P.get('cal_last')) : '')}</div>

    <h3>KEMAS KINI APP</h3>
    <div class="kv"><span class="n">Versi dipasang</span><b>${N ? esc(N.appVersion()) + ' (' + esc(N.appVersionCode()) + ')' : 'web'}</b></div>
    <label class="toggle"><input type="checkbox" id="s_updauto" ${P.get('upd_auto') === '0' ? '' : 'checked'}> Kemas kini automatik (semak setiap 6 jam, muat turun & pasang sendiri)</label>
    <div class="kv"><span class="n">Kebenaran pasang kemas kini</span><b class="${!N || N.canInstallUpdates() ? 'status-ok' : 'status-err'}">${!N || N.canInstallUpdates() ? 'DIBENARKAN' : 'BELUM'}</b>${N && !N.canInstallUpdates() ? '<button class="btn" id="s_updperm">Benarkan</button>' : ''}</div>
    <div class="note">Versi baharu diterbitkan automatik di GitHub (anuarjohari1977/WorkStatus → Releases) dan dipasang <b>atas versi sedia ada tanpa uninstall</b> — data, tetapan & salinan emel kekal. Kali pertama Android akan minta pengesahan; selepas itu boleh berlaku tanpa tanya (Android 12+).</div>
    <div class="actions"><button class="btn" id="s_updchk">Semak kemas kini sekarang</button></div>
    <div id="s_updst" class="${P.get('upd_err') ? 'status-err' : 'status-ok'}">${P.get('upd_err') ? esc(P.get('upd_err')) : (+P.get('upd_last_check') ? 'Semakan terakhir ' + dmy(iso(new Date(+P.get('upd_last_check')))) + ' ' + hm(+P.get('upd_last_check')) : '')}</div>

    <h3>PERINGATAN MESYUARAT</h3>
    <div class="note">Popup + bunyi <b>1 hari</b> dan <b>5 jam</b> sebelum setiap mesyuarat (walaupun app ditutup / skrin dikunci).</div>
    <div class="kv"><span class="n">Notifikasi</span><b class="${notif ? 'status-ok' : 'status-err'}">${notif ? 'AKTIF' : 'DISEKAT'}</b>${notif ? '' : '<button class="btn" id="s_notif">Benarkan</button>'}</div>
    <div class="kv"><span class="n">Alarm tepat masa</span><b class="${exact ? 'status-ok' : 'status-err'}">${exact ? 'AKTIF' : 'TIDAK'}</b>${exact ? '' : '<button class="btn" id="s_exact">Benarkan</button>'}</div>
    <div class="actions"><button class="btn ghost" id="s_tpop">Uji popup dalam app</button><button class="btn ghost" id="s_tnat">Uji notifikasi skrin penuh</button></div>
    <div class="actions"><span class="sp"></span><button class="btn pri" id="s_save">Simpan</button></div>
    <div style="text-align:center;color:var(--dim2);font-family:var(--mono);font-size:11px;margin-top:14px">Status Kerja v${N ? esc(N.appVersion()) : 'web'}</div>`,
    (sh, close) => {
      const g = id => sh.querySelector(id).value.trim();
      const saveAll = () => {
        P.set('cloud_url', g('#s_url')); P.set('cloud_pass', sh.querySelector('#s_pass').value); P.set('cloud_file', g('#s_file') || DEFAULT_FILE);
        P.set('claude_key', (g('#s_ckey') || '').replace(/\s+/g, '')); P.set('claude_model', g('#s_cmodel'));
        P.set('imap_host', g('#s_ihost')); P.set('imap_port', g('#s_iport') || '993'); P.set('imap_user', g('#s_iuser')); P.set('imap_pass', sh.querySelector('#s_ipass').value);
        P.set('imap_folder', g('#s_ifold') || '*'); P.set('imap_days', g('#s_idays') || '180'); P.set('imap_interval', g('#s_iint'));
        P.set('imap_auto', sh.querySelector('#s_iauto').checked ? '1' : '0');
      };
      sh.querySelectorAll('[data-host]').forEach(b => b.onclick = () => { sh.querySelector('#s_ihost').value = b.dataset.host; sh.querySelector('#s_iport').value = '993'; });
      sh.querySelector('#s_test').onclick = async () => { saveAll(); const st = sh.querySelector('#s_cloudst'); st.className = ''; st.textContent = 'Menyambung…'; await sync(true); const e = P.get('last_sync_err'); st.className = e ? 'status-err' : 'status-ok'; st.textContent = e || `OK — ${DB.length} rekod disimpan dalam ${cfg().file}`; };
      sh.querySelector('#s_old').onclick = () => {
        const url = g('#s_oldurl'); if (!url) return;
        P.set('old_url', url); toast('Mengimport…');
        (async () => { try { const o = await cloudRead({ url, pass: '', file: DEFAULT_FILE }); if (!o.exists) return toast('Fail tidak dijumpai di link lama'); const before = DB.length; DB = mergeLists(DB, parseCsv(o.body)); saveLocal(); afterChange(); toast(`Import: ${DB.length - before} rekod baru`); } catch (e) { toast('Import gagal: ' + e.message, 4000); } })();
      };
      sh.querySelector('#s_ctest').onclick = async () => { saveAll(); const st = sh.querySelector('#s_cst'); st.className = ''; st.textContent = 'Menguji…'; const r = await nAsync('claude', '', 'Balas dengan satu perkataan: OK', 10); st.className = r.ok ? 'status-ok' : 'status-err'; st.textContent = r.ok ? 'Claude API berfungsi ✓ (' + r.text.trim() + ')' : r.error; };
      sh.querySelector('#s_iscan').onclick = async () => { saveAll(); const st = sh.querySelector('#s_ist'); st.className = ''; st.textContent = 'Mengimbas… (boleh ambil masa 1-2 minit)'; const r = await scanEmail(false); st.className = r && r.ok ? 'status-ok' : 'status-err'; st.textContent = r ? (r.ok ? `Imbas ${r.scanned} emel · ${r.invites || 0} jemputan · ${r.found} mesyuarat${r.warning ? ' — ' + r.warning : ''}` : r.error) : ''; };
      sh.querySelector('#s_irescan').onclick = async () => { saveAll(); nCall('resetEmailSeen'); const st = sh.querySelector('#s_ist'); st.className = ''; st.textContent = `Mengimbas semula ${g('#s_idays') || 7} hari… (1-3 minit)`; const r = await scanEmail(false); st.className = r && r.ok && !r.warning ? 'status-ok' : 'status-err'; st.textContent = r ? (r.ok ? `Imbas ${r.scanned} emel · ${r.invites || 0} jemputan · ${r.found} mesyuarat${r.warning ? ' — ' + r.warning : ''}` : r.error) : ''; };
      const ne = sh.querySelector('#s_notif'); if (ne) ne.onclick = () => nCall('openNotificationSettings');
      const ex = sh.querySelector('#s_exact'); if (ex) ex.onclick = () => nCall('openExactAlarmSettings');
      sh.querySelector('#s_tpop').onclick = () => { close(); showReminder({ key: 'test|' + Date.now(), id: '', kind: '1D', title: 'Contoh: Mesyuarat Penyelarasan Projek', location: 'Bilik Mesyuarat Utama', at: Date.now() + 864e5 }); };
      sh.querySelector('#s_tnat').onclick = () => { if (N) { N.testReminder(); toast('Notifikasi ujian dihantar'); } };
      sh.querySelectorAll('[data-theme-pick]').forEach(b => b.onclick = () => {
        P.set('theme', b.dataset.themePick); applyTheme(b.dataset.themePick);
        sh.querySelectorAll('[data-theme-pick]').forEach(x => x.classList.toggle('on', x === b));
        toast(b.dataset.themePick === 'spy' ? 'Tema Ejen Risikan diaktifkan' : 'Tema Neon Siber diaktifkan');
      });
      const saveMail = bindMailSettings(sh);
      bindWaSettings(sh);
      sh.querySelector('#s_save').onclick = () => { saveAll(); saveCal(); saveMail(); close(); toast('Tetapan disimpan'); sync(); };
      const saveCal = () => {
        const tgt = sh.querySelector('#s_caltgt').value, oldT = P.get('cal_target') || 'local';
        P.set('cal_tasks', sh.querySelector('#s_caltasks').checked ? '1' : '0');
        P.set('cal_alarm', sh.querySelector('#s_calalarm').checked ? '1' : '0');
        P.set('cal_target', tgt);
        return oldT !== tgt;
      };
      sh.querySelector('#s_calon').onchange = async e => {
        if (e.target.checked) { saveCal(); enableCalendar(); }
        else { P.set('cal_on', '0'); const r = await nAsync('calendarClear'); toast(`Kalendar Android dimatikan (${r.removed || 0} acara dibuang)`); }
      };
      sh.querySelector('#s_caltgt').onchange = () => { saveCal(); if (P.get('cal_on') === '1') syncCalendar(true); };
      ['#s_caltasks', '#s_calalarm'].forEach(id => sh.querySelector(id).onchange = () => { saveCal(); if (P.get('cal_on') === '1') debounceCal(); });
      sh.querySelector('#s_calsync').onclick = async () => { saveCal(); const st = sh.querySelector('#s_calst'); st.className = ''; st.textContent = 'Menyegerak…'; const r = await syncCalendar(true); st.className = r && r.ok ? 'status-ok' : 'status-err'; st.textContent = r ? (r.ok ? `OK — ${r.added} baru · ${r.updated} dikemas kini · ${r.removed} dibuang · ${r.same} tiada perubahan` : r.error) : 'Hidupkan "Papar dalam Kalendar Android" dahulu'; };
      sh.querySelector('#s_calopen').onclick = () => nCall('openCalendarApp');
      sh.querySelector('#s_updauto').onchange = e => { P.set('upd_auto', e.target.checked ? '1' : '0'); nCall('rescheduleUpdateJob'); };
      const up = sh.querySelector('#s_updperm'); if (up) up.onclick = () => nCall('openInstallSettings');
      sh.querySelector('#s_updchk').onclick = async () => { const st = sh.querySelector('#s_updst'); st.className = ''; st.textContent = 'Menyemak…'; updShown = false; const r = await checkUpdate(true); st.className = r && r.ok ? 'status-ok' : 'status-err'; st.textContent = r ? (r.ok ? (r.available ? `Versi baharu ${r.name} tersedia` : `Terkini (${r.currentName})`) : r.error) : ''; };
    });
}

/* ================= KEMAS KINI APP (GitHub Releases) ================= */
let updShown = false, updBusy = false;
async function checkUpdate(manual) {
  if (!N || !N.checkUpdate) return null;
  if (!manual && Date.now() - (+P.get('upd_last_check') || 0) < 6 * 3600e3) return null;
  const r = await nAsync('checkUpdate');
  if (!r.ok) { if (manual) toast('Semak kemas kini gagal: ' + r.error, 4000); return r; }
  if (r.available) { if (!updShown) showUpdate(r); }
  else if (manual) toast(`Anda sudah guna versi terkini (${r.currentName})`);
  return r;
}
function showUpdate(r) {
  updShown = true;
  const canInst = N.canInstallUpdates();
  const auto = P.get('upd_auto') !== '0';
  const notes = String(r.notes || '').split('\n').filter(l => l.trim() && !/^Co-Authored-By|^Claude-Session/i.test(l)).slice(0, 12).join('\n');
  const el = document.createElement('div'); el.className = 'popbg';
  el.innerHTML = `<div class="popcard upd">
    <div class="bellic">⇪</div>
    <h3>Kemas kini tersedia</h3>
    <div class="kind">${esc(r.currentName)} → ${esc(String(r.name || '').replace(/^Status Kerja /, ''))}</div>
    <div class="updnotes">${esc(notes)}</div>
    <p>Dipasang terus atas versi sekarang — <b>tidak perlu uninstall</b>, semua data kekal.</p>
    ${canInst ? '' : `<div class="note warn" style="text-align:left">Sekali sahaja: benarkan Status Kerja memasang kemas kini.<br>Tekan <b>Benarkan</b> → hidupkan <b>"Benarkan dari sumber ini"</b> → kembali ke app.</div>`}
    <div class="updbar hidden"><i></i><span>0%</span></div>
    <button class="go">${canInst ? 'Kemas kini sekarang' : 'Benarkan'}</button>
    <div class="sub2"><button data-a="later">Nanti</button></div>
  </div>`;
  const go = el.querySelector('.go'), bar = el.querySelector('.updbar');
  const start = async () => {
    if (updBusy) return;
    if (!N.canInstallUpdates()) { N.openInstallSettings(); go.textContent = 'Saya sudah benarkan — kemas kini'; return; }
    updBusy = true; go.disabled = true; go.textContent = 'Memuat turun…'; bar.classList.remove('hidden');
    window.__onUpdProgress = p => { bar.querySelector('i').style.width = p + '%'; bar.querySelector('span').textContent = p + '%'; };
    const res = await nAsync('installUpdate', r.url, String(r.code));
    updBusy = false;
    if (res.ok) { go.textContent = 'Memasang… sahkan jika Android bertanya'; }
    else { go.disabled = false; go.textContent = 'Cuba lagi'; toast('Kemas kini gagal: ' + res.error, 5000); }
  };
  go.onclick = start;
  el.querySelector('[data-a=later]').onclick = () => { el.remove(); };
  $('#popups').appendChild(el);
  if (auto && canInst) start();
}

function calTargets() {
  const cur = P.get('cal_target') || 'local';
  let list = []; try { list = N && N.calendarPermission() ? JSON.parse(N.calendarList()) : []; } catch (e) { }
  const opts = [`<option value="local" ${cur === 'local' ? 'selected' : ''}>Status Kerja (kalendar khas dalam peranti)</option>`];
  for (const c of list) if (!c.local) opts.push(`<option value="${c.id}" ${String(c.id) === cur ? 'selected' : ''}>${esc(c.name)}${c.account && c.account !== c.name ? ' — ' + esc(c.account) : ''}</option>`);
  return opts.join('');
}
function enableCalendar() {
  if (!N) return;
  if (N.calendarPermission()) { P.set('cal_on', '1'); syncCalendar(true); render(); }
  else N.requestCalendarPermission(); // hasil -> window.__onCalPerm
}

/* ================= INIT ================= */
window.__onBack = () => {
  const s = document.querySelectorAll('#sheets .sheetbg'); if (s.length) { s[s.length - 1].remove(); return true; }
  const p = document.querySelector('#popups .popbg'); if (p) return true;
  if (TAB !== 'dashboard') { TAB = 'dashboard'; render(); window.scrollTo(0, 0); return true; }
  return false;
};
window.__onResume = () => {
  absorbPending(); render(); checkReminders();
  if (Date.now() - (+P.get('last_sync') || 0) > 60e3) sync();
  maybeAutoScan();
  checkUpdate(false);
};
window.__onIntent = () => {
  if (!N) return;
  const sh = N.consumeShared(); if (sh) openPasteEmail(sh, !!P.get('claude_key'));
  if (N.sharedWaGroup && N.sharedWaGroup()) confirmWaImport(N.sharedWaGroup());
  consumePendingVoice();
  const ot = N.consumeTab ? N.consumeTab() : ''; if (ot) { TAB = ot; if (ot === 'kalendar') { CALSEL = T0(); CALM = null; } render(); window.scrollTo(0, 0); }
  const lm = N.consumeLaunch(); if (lm) { const m = DB.find(x => x.id === lm && !x.deleted); if (m) { TAB = m.type === 'meeting' || !isDone(m) ? 'projek' : 'siap'; render(); m.type === 'meeting' ? openMeetingEditor(m) : openTaskEditor(m); } }
};
/* ---------- TEMA: neon (asal) / spy (ejen risikan) ---------- */
const THEMES = { neon: { name: 'Neon Siber (asal)', bar: '#070B16', nav: '#0D1428' }, spy: { name: 'Ejen Risikan (Spy)', bar: '#080907', nav: '#0A0B08' } };
function applyTheme(t) {
  t = THEMES[t] ? t : 'neon';
  document.documentElement.dataset.theme = t;
  if (N && N.setBarColors) N.setBarColors(THEMES[t].bar, THEMES[t].nav);
}
function init() {
  // v5.17: tema baharu Ejen Risikan diaktifkan sekali (boleh ditukar di Tetapan → TEMA)
  if (P.get('mig_theme_spy') !== '1') { P.set('mig_theme_spy', '1'); if (!P.get('theme')) P.set('theme', 'spy'); }
  applyTheme(P.get('theme'));
  PVIEW = P.get('pview') || 'list';
  loadLocal();
  document.querySelectorAll('#tabs button').forEach(b => b.onclick = () => { TAB = b.dataset.tab; render(); window.scrollTo(0, 0); });
  $('#btnSync').onclick = () => { sync(true); if (N && P.get('imap_host')) scanEmail(false); };
  $('#btnShare').onclick = openShare;
  $('#btnSettings').onclick = openSettings;
  $('#btnMic').onclick = () => startVoice(null);
  $('#fab').onclick = openAddMenu;
  const ls = +P.get('last_sync'); if (ls) setSyncLine(P.get('last_sync_err') ? 'err' : '', P.get('last_sync_err') ? '☁ Sync gagal: ' + P.get('last_sync_err') : `☁ Sync OK ${hm(ls)}`);
  absorbPending();
  render();
  scheduleNative();
  setTimeout(() => { if (calOn()) syncCalendar(); }, 3000);
  setTimeout(() => checkUpdate(false), 5000);
  setTimeout(() => { if (P.get('imap_host')) syncMailBox(); }, 8000);
  // v5.5: kumpulan ditentukan dari SELURUH emel (pengirim, Kepada/Sk, rantaian, folder) — kelas semula sekali
  if (N && P.get('mig_6mo') === '1' && P.get('mig_rules3') !== '1') {
    P.set('mig_rules3', '1');
    setTimeout(async () => { const r = await nAsync('mailClassify', true); if (r.ok && r.count) { toast(`🏷 ${r.count} emel dikelaskan semula (semak pengirim, penerima & folder)`, 4000); loadMails(true); if (TAB === 'emel') render(); syncMailBox(); } }, 3000);
  }
  // v5.4: semua emel 6 bulan + kumpulan Bank / HP / Canon + kandungan emel dipindah ke Box
  // v5.11: semak semua emel untuk scam / phishing sekali (padam kekal), kemudian setiap imbasan
  setTimeout(() => runScamScan(false), 15000);
  if (N && N.getPref('scam_new') && +N.getPref('scam_new') > 0) { toast(`🛡 ${N.getPref('scam_new')} emel scam dipadam kekal semasa imbasan latar`, 5000); P.set('scam_new', ''); }
  if (N && P.get('mig_6mo') !== '1') {
    P.set('mig_6mo', '1'); P.set('mig_rules1', '1'); P.set('mig_rules3', '1');
    if ((+P.get('imap_days') || 0) < 180) P.set('imap_days', '180');
    setTimeout(async () => {
      const r = await nAsync('mailClassify', true);
      if (r.ok && r.count) { toast(`🏷 ${r.count} emel dikelaskan semula (Bank, HP, Canon ditambah)`, 4000); loadMails(true); if (TAB === 'emel') render(); }
      if (P.get('imap_host')) setTimeout(() => scanEmail(false), 4000);
    }, 3000);
  }
  // v5.3: kelaskan semula semua emel dengan peraturan kata kunci & domain
  if (N && P.get('mig_rules1') !== '1' && N.mailClassify) {
    P.set('mig_rules1', '1');
    setTimeout(async () => { const r = await nAsync('mailClassify', true); if (r.ok && r.count) { toast(`🏷 ${r.count} emel dikelaskan semula ikut kata kunci & domain`, 4000); loadMails(true); if (TAB === 'emel') render(); syncMailBox(); } }, 3000);
  }
  // v5.2: imbas semua folder emel masuk (bukan INBOX sahaja) + rekod lampiran
  if (N && P.get('mig_allfolders') !== '1') {
    P.set('mig_allfolders', '1');
    if (!P.get('imap_folder') || P.get('imap_folder').toUpperCase() === 'INBOX') P.set('imap_folder', '*');
    if (P.get('mig_inbox30') === '1' && P.get('imap_host')) { N.resetEmailSeen(); setTimeout(() => scanEmail(false), 6000); }
  }
  if (N && P.get('mig_inbox30') !== '1') {
    P.set('mig_inbox30', '1');
    if ((+P.get('imap_days') || 0) < 30) P.set('imap_days', '30');
    if (P.get('imap_host')) { N.resetEmailSeen(); setTimeout(() => scanEmail(false), 6000); }
  }
  window.__onIntent();
  sync();
  setTimeout(maybeAutoScan, 4000);
  // v5.19: WhatsApp automatik — kata kunci nama projek, popup sambung sekali tekan, makluman group baharu
  // v5.20: mod automatik untuk semua (Manual -> Group kerja sekali), sambung semula pendengar WhatsApp
  if (P.get('mig_wa_auto') !== '1') { P.set('mig_wa_auto', '1'); if (!P.get('wa_auto_mode') || P.get('wa_auto_mode') === 'manual') P.set('wa_auto_mode', 'kerja'); }
  waPushProjectKw();
  waEnsureConnected();
  // v5.20: analisis semula mesej WhatsApp yang disimpan dengan arahan baharu (peringatan berbilang, pindaan & pembatalan)
  if (N && N.waMarkFresh && P.get('mig_wa_reanalyze') !== '1') {
    P.set('mig_wa_reanalyze', '1');
    setTimeout(async () => {
      if (!N.waMarkFresh()) return;
      const r = await nAsync('waAnalyze'); absorbPending(); render();
      if (r && !r.err) toast(`💬 Mesej WhatsApp dianalisis semula · ${r.found || 0} mesyuarat dikesan`, 5000);
    }, 12000);
  }
  setTimeout(() => { if (N && N.waAutoSelect && N.waAccess && N.waAccess()) { const n = N.waAutoSelect(); if (n) toast(`💬 ${n} group WhatsApp kerja dipilih automatik`, 4000); } }, 3000);
  setTimeout(() => { waSetupPopup(false); waAutoNotice(); }, 7000);
  setInterval(() => { waPushProjectKw(); waAutoNotice(); }, 5 * 60e3);
  setTimeout(checkReminders, 1200);
  setInterval(checkReminders, 30e3);
  setInterval(() => { if (TAB === 'dashboard' || TAB === 'analisis') render(); }, 60e3);
  setInterval(() => sync(), 5 * 60e3);
}
init();
