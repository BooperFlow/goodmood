// Импорт сна из архива Samsung Health
// (Samsung Health → Настройки → Скачать персональные данные → заархивировать папку в ZIP).
// Нужны файлы com.samsung.shealth.sleep.*.csv (ночи) и com.samsung.health.sleep_stage.*.csv (фазы).
// Тот же разбор на Android: data/SamsungImport.kt
import { unzipSync, strFromU8 } from 'fflate';
import { buildNights } from './sleep.js';

const base = (name) => name.split('/').pop().toLowerCase();
const isSessions = (n) => /^com\.samsung\.(shealth|health)\.sleep\.\d+\.csv$/.test(base(n));
const isStages = (n) => /sleep_stage\.\d+\.csv$/.test(base(n));

/** CSV Samsung: первая строка — служебная, потом заголовок; поля могут быть в кавычках */
export function parseCsv(text) {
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
  const h = rows.findIndex((r) => r.some((c) => c.trim().endsWith('start_time')));
  if (h < 0) return { col: () => -1, rows: [] };
  const header = rows[h].map((c) => c.trim());
  // Колонки бывают с префиксом: com.samsung.health.sleep.start_time
  const col = (name) => header.findIndex((c) => c === name || c.endsWith('.' + name));
  return { col, rows: rows.slice(h + 1).filter((r) => r.length > 1) };
}

/** "2024-01-15 23:40:00.000" — время в UTC */
export const parseUtc = (s) => {
  const t = Date.parse(String(s).trim().replace(' ', 'T') + (/[zZ]|[+-]\d\d:?\d\d$/.test(s) ? '' : 'Z'));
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

/** ZIP (ArrayBuffer) → ночи. Бросает понятную ошибку, если сна в архиве нет. */
export function nightsFromSamsungZip(buffer) {
  let files;
  try {
    files = unzipSync(new Uint8Array(buffer), { filter: (f) => isSessions(f.name) || isStages(f.name) });
  } catch {
    throw new Error('Не получилось открыть архив. Нужен ZIP с папкой из Samsung Health');
  }
  const names = Object.keys(files);
  const sessions = names.filter(isSessions).map((n) => strFromU8(files[n]));
  if (!sessions.length) throw new Error('В архиве нет файла со сном (com.samsung.shealth.sleep…csv)');
  const stages = names.filter(isStages).map((n) => strFromU8(files[n]));
  return nightsFromCsv(sessions, stages);
}
