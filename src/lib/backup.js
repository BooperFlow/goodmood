/**
 * Резервная копия: строки дневника в том виде, как они хранятся на сервере
 * (зашифрованные). Файл можно хранить у себя или отправить партнёру.
 * Восстановление возвращает на сервер ТВОИ записи, которых там нет.
 * Формат общий с Android (data/Backup.kt).
 */
import { supabase } from './supabase.js';
import { syncDiary } from './sync.js';

export async function makeBackup(userId, scope) {
  const raw = await syncDiary(userId, scope);
  return JSON.stringify({
    app: 'goodmood-backup', version: 1, created_at: new Date().toISOString(), made_by: userId,
    rows: { entries: raw.entries, entry_details: raw.details, reactions: raw.reactions, daily_answers: raw.answers },
  });
}

export function backupFileName() {
  return `goodmood-backup-${new Date().toISOString().slice(0, 10)}.json`;
}

const pick = (o, keys) => Object.fromEntries(keys.filter((k) => o[k] !== undefined).map((k) => [k, o[k]]));

/** @returns сколько строк вернулось на сервер */
export async function restoreBackup(userId, text) {
  let data;
  try { data = JSON.parse(text); } catch { throw new Error('Это не файл резервной копии GoodMood'); }
  if (data?.app !== 'goodmood-backup' || !data.rows) throw new Error('Это не файл резервной копии GoodMood');
  const mine = (list) => (list ?? []).filter((r) => r.user_id === userId);

  async function put(table, rows, keys, onConflict) {
    let n = 0;
    for (let i = 0; i < rows.length; i += 500) {
      const chunk = rows.slice(i, i + 500).map((r) => pick(r, keys));
      const { data: ins, error } = await supabase.from(table).upsert(chunk, { onConflict, ignoreDuplicates: true }).select(onConflict.split(',')[0]);
      if (error) throw error;
      n += ins?.length ?? 0;
    }
    return n;
  }

  const entries = await put('entries', mine(data.rows.entries),
    ['id', 'user_id', 'day', 'created_at', 'mood_enc', 'low_alert', 'visibility'], 'id');
  const details = await put('entry_details', mine(data.rows.entry_details), ['entry_id', 'user_id', 'data_enc'], 'entry_id');
  const answers = await put('daily_answers', mine(data.rows.daily_answers),
    ['id', 'user_id', 'day', 'answer_enc', 'created_at'], 'user_id,day');
  return { entries, details, answers };
}
