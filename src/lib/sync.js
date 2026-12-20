/**
 * Синхронизация по изменениям. Дневник хранится в IndexedDB (зашифрованным,
 * как пришёл с сервера); с сервера качается только новое/изменённое,
 * об удалениях сообщают «надгробия» (tombstones). Объём синхронизации не
 * растёт со временем. Та же логика на Android: data/Repo.kt → sync.
 */
import { supabase } from './supabase.js';
import { addDays, todayStr } from './dates.js';

const TABLES = [
  // [таблица, колонка времени, ключ]
  ['entries', 'updated_at', 'id'],
  ['entry_details', 'updated_at', 'entry_id'],
  ['reactions', 'created_at', 'id'],
  ['daily_answers', 'updated_at', 'id'],
  ['sleep_reports', 'updated_at', 'id'],
];
// Таблицы из новых миграций: если на сервере их ещё нет — просто пропускаем
const OPTIONAL = new Set(['sleep_reports']);
const OVERLAP_MS = 2 * 60 * 1000;          // перекрытие окна — чтобы не потерять строки на границе
const MAX_AGE_MS = 60 * 24 * 3600 * 1000;  // надгробия живут 90 дней; после 60 — полная загрузка
const EPOCH = '1970-01-01T00:00:00.000Z';

const minus = (iso) => new Date(new Date(iso).getTime() - OVERLAP_MS).toISOString();
const later = (a, b) => (!a ? b : !b ? a : new Date(a) >= new Date(b) ? a : b);

// ---------- IndexedDB ----------
function idb(mode, fn) {
  return new Promise((resolve, reject) => {
    const open = indexedDB.open('goodmood-cache', 1);
    open.onupgradeneeded = () => open.result.createObjectStore('cache');
    open.onerror = () => reject(open.error);
    open.onsuccess = () => {
      const tx = open.result.transaction('cache', mode);
      const req = fn(tx.objectStore('cache'));
      tx.oncomplete = () => { resolve(req?.result); open.result.close(); };
      tx.onerror = () => reject(tx.error);
    };
  });
}
const loadCache = (uid) => idb('readonly', (s) => s.get(uid)).catch(() => null);
const saveCache = (uid, c) => idb('readwrite', (s) => s.put(c, uid)).catch(() => {});
export const clearCache = () => idb('readwrite', (s) => s.clear()).catch(() => {});

async function fetchRows(table, col, key, { since, extraOr } = {}) {
  const out = [];
  for (let from = 0; ; from += 1000) {
    let q = supabase.from(table).select('*');
    if (since && extraOr) q = q.or(`${col}.gte."${since}",${extraOr}`);
    else if (since) q = q.gte(col, since);
    const { data, error } = await q.order(col).order(key).range(from, from + 999);
    if (error) throw error;
    out.push(...data);
    if (data.length < 1000) break;
  }
  return out;
}

/** @param scope — пара+партнёр: при смене кэш сбрасывается */
export async function syncDiary(uid, scope) {
  const now = Date.now();
  let c = await loadCache(uid);
  const cacheOk = c && c.scope === scope && now - c.syncedAt <= MAX_AGE_MS;
  // Есть ли надгробия на сервере (миграция 003) — проверяем только при полной загрузке
  const latest = cacheOk ? null : await supabase.from('tombstones').select('deleted_at').order('deleted_at', { ascending: false }).limit(1);
  const incremental = cacheOk || !latest.error; // нет миграции 003 — работаем по-старому (полная загрузка)

  if (!cacheOk) {
    c = { scope, rows: {}, cursor: { tombstones: latest.data?.[0]?.deleted_at ?? EPOCH }, syncedAt: now };
    for (const [t, col, key] of TABLES) {
      const rows = await fetchRows(t, col, key).catch((e) => { if (OPTIONAL.has(t)) return []; throw e; });
      c.rows[t] = Object.fromEntries(rows.map((r) => [r[key], r]));
      c.cursor[t] = rows.reduce((m, r) => later(m, r[col]), null);
    }
  } else {
    // 1) удаления и скрытия
    const tombs = await fetchRows('tombstones', 'deleted_at', 'id', { since: minus(c.cursor.tombstones) });
    for (const tb of tombs) {
      delete c.rows[tb.tbl]?.[tb.row_id];
      if (tb.tbl === 'entries') {
        delete c.rows.entry_details[tb.row_id];
        for (const [id, r] of Object.entries(c.rows.reactions)) if (r.entry_id === tb.row_id) delete c.rows.reactions[id];
      }
      c.cursor.tombstones = later(c.cursor.tombstones, tb.deleted_at);
    }
    // 2) новое и изменённое
    for (const [t, col, key] of TABLES) {
      const since = c.cursor[t] ? minus(c.cursor[t]) : EPOCH;
      // Ответ партнёра становится виден только после своего — поэтому последние дни перепроверяем всегда
      const extraOr = t === 'daily_answers' ? `day.gte."${addDays(todayStr(), -2)}"` : undefined;
      const rows = await fetchRows(t, col, key, { since, extraOr })
        .catch((e) => { if (OPTIONAL.has(t)) return []; throw e; });
      c.rows[t] ??= {}; // кэш от старой версии приложения
      for (const r of rows) { c.rows[t][r[key]] = r; c.cursor[t] = later(c.cursor[t], r[col]); }
    }
  }
  c.syncedAt = now;
  if (incremental) await saveCache(uid, c);
  return {
    entries: Object.values(c.rows.entries),
    details: Object.values(c.rows.entry_details),
    reactions: Object.values(c.rows.reactions),
    answers: Object.values(c.rows.daily_answers),
    sleep: Object.values(c.rows.sleep_reports ?? {}),
  };
}
