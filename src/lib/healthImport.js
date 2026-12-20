// Импорт сна из выгрузок приложений здоровья. Всё разбирается на устройстве.
// • Samsung Health (Настройки → Скачать персональные данные → папку в ZIP):
//   com.samsung.shealth.sleep.*.csv (ночи) и com.samsung.health.sleep_stage.*.csv (фазы).
// • Zepp Life / Mi Fit (Профиль → Настройки → Аккаунт → Экспорт данных):
//   SLEEP/SLEEP_*.csv — date,deepSleepTime,shallowSleepTime,wakeTime,start,stop,REMTime,naps
// Тот же разбор на Android: data/SamsungImport.kt
import { unzipSync, strFromU8 } from 'fflate';
import { buildNights } from './sleep.js';

const base = (name) => name.split('/').pop().toLowerCase();
const isSessions = (n) => /^com\.samsung\.(shealth|health)\.sleep\.\d+\.csv$/.test(base(n));
const isStages = (n) => /sleep_stage\.\d+\.csv$/.test(base(n));

/** CSV Samsung: первая строка — служебная, потом заголовок; поля могут быть в кавычках */
export function parseCsv(text, marker = 'start_time') {
  const rows = [];
  let row = [], cur = '', q = false;
  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (q) {
      if (ch === '"' && text[i + 1] === '"') { cur += '"'; i++; } else if (ch === '"') q = false; else cur += ch;
    } else if (ch === '"') q = true;
    else if (ch === ',') { row.push(cur); cur = ''; }
    else if (ch === '\n' || ch === '\r') {
      if (ch === '\r' && text[i + 1] === '\n') i++;
      row.push(cur); rows.push(row); row = []; cur = '';
    } else cur += ch;
  }
  if (cur || row.length) { row.push(cur); rows.push(row); }
  const h = rows.findIndex((r) => r.some((c) => c.trim().endsWith(marker)));
  if (h < 0) return { col: () => -1, rows: [] };
  const header = rows[h].map((c) => c.trim());
  // Колонки бывают с префиксом: com.samsung.health.sleep.start_time
  const col = (name) => header.findIndex((c) => c === name || c.endsWith('.' + name));
  return { col, rows: rows.slice(h + 1).filter((r) => r.length > 1) };
}

/** "2024-01-15 23:40:00.000" — время в UTC; "2023-01-01 07:15:00+0000" — со смещением */
export const parseUtc = (s) => {
  let v = String(s ?? '').trim().replace(' ', 'T');
  if (!v) return null;
  if (/[+-]\d\d\d\d$/.test(v)) v = v.slice(0, -2) + ':' + v.slice(-2);
  else if (!/[zZ]$|[+-]\d\d:\d\d$/.test(v)) v += 'Z';
  const t = Date.parse(v);
  return Number.isFinite(t) ? t : null;
};
/** "UTC+0300" → 180 */
export const parseOffset = (s) => {
  const m = /([+-])(\d\d):?(\d\d)/.exec(String(s ?? ''));
  return m ? (m[1] === '-' ? -1 : 1) * (Number(m[2]) * 60 + Number(m[3])) : null;
};

const STAGE = { 40001: 'awake', 40002: 'light', 40003: 'deep', 40004: 'rem' };

/** Из текстов CSV → ночи (формат отчёта, см. sleep.js) */
export function nightsFromCsv(sessionTexts, stageTexts, fallbackOffset = -new Date().getTimezoneOffset()) {
  const stages = new Map();
  for (const t of stageTexts) {
    const { col, rows } = parseCsv(t);
    const [cs, ce, ct, ci] = [col('start_time'), col('end_time'), col('stage'), col('sleep_id')];
    for (const r of rows) {
      const type = STAGE[Number(r[ct])];
      const start = parseUtc(r[cs]), end = parseUtc(r[ce]);
      if (!type || start == null || end == null) continue;
      const id = r[ci];
      if (!stages.has(id)) stages.set(id, []);
      stages.get(id).push({ start, end, type });
    }
  }
  const sessions = [];
  const seen = new Set();
  for (const t of sessionTexts) {
    const { col, rows } = parseCsv(t);
    const [cs, ce, co, cid, csc] = [col('start_time'), col('end_time'), col('time_offset'), col('datauuid'), col('sleep_score')];
    for (const r of rows) {
      const start = parseUtc(r[cs]), end = parseUtc(r[ce]);
      if (start == null || end == null || end <= start || end - start > 20 * 3600 * 1000) continue;
      const key = `${start}-${end}`;
      if (seen.has(key)) continue; // дубли с разных устройств
      seen.add(key);
      const score = csc >= 0 && r[csc] !== '' ? Number(r[csc]) : null;
      sessions.push({
        start, end, offsetMin: parseOffset(r[co]) ?? fallbackOffset,
        stages: stages.get(r[cid]) ?? [], source: 'Samsung Health',
        score: Number.isFinite(score) && score > 0 ? score : null,
      });
    }
  }
  return buildNights(sessions);
}

// ---------- Zepp Life ----------
const isZeppSleep = (n) => /^sleep_.*\.csv$/.test(base(n)) || /(^|\/)sleep\/[^/]+\.csv$/i.test(n);

/** CSV Zepp Life: одна строка — одна ночь (минуты фаз, время отбоя и подъёма) */
export function nightsFromZeppCsv(texts) {
  const out = new Map();
  for (const t of texts) {
    const { col, rows } = parseCsv(t, 'deepSleepTime');
    const [cd, cdeep, clight, cwake, cs, ce, crem] = ['date', 'deepSleepTime', 'shallowSleepTime', 'wakeTime', 'start', 'stop', 'REMTime'].map(col);
    for (const r of rows) {
      const num = (i) => (i >= 0 && r[i] !== '' && r[i] != null ? Number(r[i]) : null);
      const deep = num(cdeep) ?? 0, light = num(clight) ?? 0, rem = num(crem);
      const asleep = deep + light + (rem ?? 0);
      const start = parseUtc(r[cs]), end = parseUtc(r[ce]);
      const day = /^\d{4}-\d\d-\d\d$/.test(r[cd]?.trim()) ? r[cd].trim() : null;
      if (!day || asleep <= 0 || start == null || end == null || end <= start) continue;
      out.set(day, {
        day, start: new Date(start).toISOString(), end: new Date(end).toISOString(), asleep_min: asleep,
        deep_min: deep, light_min: light, rem_min: crem >= 0 ? rem ?? 0 : null, awake_min: num(cwake),
        source: 'Zepp Life', score: null,
      });
    }
  }
  return [...out.values()].sort((a, b) => a.day.localeCompare(b.day));
}

/** Какой это CSV: по заголовку */
function csvKind(text) {
  const head = text.slice(0, 2000);
  if (/deepSleepTime/.test(head)) return 'zepp';
  if (/sleep_stage/.test(head) && /stage/.test(head)) return 'samsung-stages';
  if (/com\.samsung\.(shealth|health)\.sleep/.test(head)) return 'samsung';
  return null;
}

const NO_SLEEP = 'В файле не нашлось сна. Нужен архив Samsung Health или Zepp Life (или файл SLEEP_….csv из него)';

/** Любой файл: ZIP (Samsung Health / Zepp Life) или CSV. Бросает понятную ошибку. */
export function nightsFromFile(name, buffer) {
  const bytes = new Uint8Array(buffer);
  const isZip = bytes[0] === 0x50 && bytes[1] === 0x4b;
  if (!isZip) {
    const text = strFromU8(bytes);
    const kind = csvKind(text);
    if (kind === 'zepp') return nightsFromZeppCsv([text]);
    if (kind === 'samsung') return nightsFromCsv([text], []);
    throw new Error(NO_SLEEP);
  }
  // Флаг шифрования в первой записи архива (Zepp Life отдаёт архив под паролем)
  if (bytes[6] & 1) throw new Error('Архив под паролем. Распакуй его (пароль Zepp Life показывает при экспорте) и выбери файл SLEEP_….csv из папки SLEEP');
  let files;
  try {
    files = unzipSync(bytes, { filter: (f) => isSessions(f.name) || isStages(f.name) || isZeppSleep(f.name) });
  } catch {
    throw new Error('Не получилось открыть архив');
  }
  const names = Object.keys(files);
  const zepp = names.filter((n) => isZeppSleep(n) && !isSessions(n) && !isStages(n)).map((n) => strFromU8(files[n]));
  const sessions = names.filter(isSessions).map((n) => strFromU8(files[n]));
  const stages = names.filter(isStages).map((n) => strFromU8(files[n]));
  const nights = new Map();
  if (sessions.length) for (const n of nightsFromCsv(sessions, stages)) nights.set(n.day, n);
  if (zepp.length) for (const n of nightsFromZeppCsv(zepp)) nights.set(n.day, n);
  if (!sessions.length && !zepp.length) throw new Error(NO_SLEEP);
  return [...nights.values()].sort((a, b) => a.day.localeCompare(b.day));
}
