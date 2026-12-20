import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { supabase } from './supabase.js';
import { openText, seal } from './crypto.js';
import { syncDiary } from './sync.js';

async function fetchAll(table, orderBy) {
  const out = [];
  const size = 1000;
  for (let from = 0; ; from += size) {
    const { data, error } = await supabase
      .from(table).select('*').order(orderBy).range(from, from + size - 1);
    if (error) throw error;
    out.push(...data);
    if (data.length < size) break;
  }
  return out;
}

/**
 * Все данные пары: записи (с деталями, если они видны), реакции, ответы.
 * Объём у пары небольшой (тысячи строк за годы), поэтому грузим целиком
 * и обновляем по realtime-событиям.
 */
/** Попробовать расшифровать текущим ключом, затем ключами из архива */
async function tryOpen(keyList, sealed) {
  for (const k of keyList) {
    if (!k) continue;
    try { return await openText(k, sealed); } catch { /* следующий */ }
  }
  return null;
}

async function decryptAll(raw, keys, userId) {
  const mine = (e) => e.user_id === userId;
  const coupleKeys = [keys.couple, ...(keys.archive ?? [])];
  let failed = 0;
  const entries = (await Promise.all(raw.entries.map(async (e) => {
    const list = e.visibility === 'private' ? [keys.personal] : mine(e) ? coupleKeys : [keys.couple];
    const m = Number(await tryOpen(list, e.mood_enc));
    if (!(m >= 1 && m <= 5)) { failed++; return null; }
    return { ...e, mood: m };
  }))).filter(Boolean);
  const vis = new Map(raw.entries.map((e) => [e.id, e]));
  const details = (await Promise.all(raw.details.map(async (d) => {
    const e = vis.get(d.entry_id);
    if (!e) return null;
    const list = e.visibility === 'shared' ? (mine(e) ? coupleKeys : [keys.couple]) : [keys.personal];
    const txt = await tryOpen(list, d.data_enc);
    if (txt == null) return null;
    try { return { entry_id: d.entry_id, ...JSON.parse(txt) }; } catch { return null; }
  }))).filter(Boolean);
  const answers = (await Promise.all(raw.answers.map(async (a) => {
    const txt = await tryOpen(mine(a) ? coupleKeys : [keys.couple], a.answer_enc);
    return txt == null ? null : { ...a, answer: txt };
  }))).filter(Boolean);
  // Сон: {start, end, asleep_min, deep_min, light_min, rem_min, awake_min, source}
  const sleep = (await Promise.all((raw.sleep ?? []).map(async (r) => {
    const txt = await tryOpen(mine(r) ? [...coupleKeys, keys.personal] : [keys.couple], r.data_enc);
    if (txt == null) return null;
    try { return { id: r.id, user_id: r.user_id, day: r.day, ...JSON.parse(txt) }; } catch { return null; }
  }))).filter(Boolean);
  return { entries, details, reactions: raw.reactions, answers, sleep, failed };
}

export function useDiary(userId, keys, { onRemoteEvent, onProfilesChange, scope } = {}) {
  const [raw, setRaw] = useState({ entries: [], details: [], reactions: [], answers: [], sleep: [], failed: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const timer = useRef(null);
  const cbs = useRef({});
  const keysRef = useRef(keys);
  keysRef.current = keys;
  const scopeRef = useRef(scope);
  scopeRef.current = scope;
  cbs.current = { onRemoteEvent, onProfilesChange };

  const versionRef = useRef(null);

  /** force=false: сначала спросить версию дневника и ничего не качать, если она не менялась */
  const reload = useCallback(async (force = true) => {
    try {
      const { data: version, error: vErr } = await supabase.rpc('diary_version');
      const v = vErr ? null : version;
      if (!force && v && v === versionRef.current) return;
      setRaw(await decryptAll(await syncDiary(userId, scopeRef.current), keysRef.current, userId));
      versionRef.current = v;
      setError(null);
    } catch (e) {
      setError(e);
    } finally {
      setLoading(false);
    }
  }, [userId]);

  const scheduleReload = useCallback(() => {
    clearTimeout(timer.current);
    timer.current = setTimeout(reload, 250);
  }, [reload]);

  useEffect(() => {
    if (!userId || !keys) return;
    reload();
    const channel = supabase.channel('goodmood-' + userId);
    for (const table of ['entries', 'entry_details', 'reactions', 'daily_answers', 'sleep_reports']) {
      channel.on('postgres_changes', { event: '*', schema: 'public', table }, (payload) => {
        scheduleReload();
        const rec = payload.new;
        if (payload.eventType === 'INSERT' && rec?.user_id && rec.user_id !== userId) {
          cbs.current.onRemoteEvent?.(table, rec);
        }
      });
    }
    for (const table of ['profiles', 'couples']) {
      channel.on('postgres_changes', { event: '*', schema: 'public', table }, () => {
        cbs.current.onProfilesChange?.();
        scheduleReload();
      });
    }
    channel.subscribe();

    const onVisible = () => {
      if (document.visibilityState === 'visible') {
        reload(false);
        cbs.current.onProfilesChange?.();
      }
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      document.removeEventListener('visibilitychange', onVisible);
      supabase.removeChannel(channel);
      clearTimeout(timer.current);
    };
  }, [userId, keys, reload, scheduleReload]);

  const entries = useMemo(() => {
    const det = new Map(raw.details.map((d) => [d.entry_id, d]));
    const reac = new Map();
    for (const r of raw.reactions) {
      if (!reac.has(r.entry_id)) reac.set(r.entry_id, []);
      reac.get(r.entry_id).push(r);
    }
    return raw.entries
      .map((e) => ({ ...e, details: det.get(e.id) ?? null, reactions: reac.get(e.id) ?? [] }))
      .sort((a, b) => (a.day === b.day ? a.created_at.localeCompare(b.created_at) : a.day.localeCompare(b.day)));
  }, [raw]);

  return { entries, answers: raw.answers, sleep: raw.sleep, failed: raw.failed, loading, error, reload };
}

/** Сохранить запись. Всё шифруется здесь, до отправки на сервер. */
export async function saveEntry(keys, profile, { id, day, mood, visibility, details }) {
  if (visibility !== 'private' && !keys.couple) throw new Error('Нет ключа пары');
  const moodKey = visibility === 'private' ? keys.personal : keys.couple;
  const detailsKey = visibility === 'shared' ? keys.couple : keys.personal;
  const row = {
    day,
    visibility,
    mood_enc: await seal(moodKey, String(mood)),
    low_alert: Boolean(profile.share_low_alerts && mood <= 2 && visibility !== 'private'),
  };
  let entryId = id;
  if (id) {
    const { error } = await supabase.from('entries').update(row).eq('id', id);
    if (error) throw error;
  } else {
    const { data, error } = await supabase.from('entries').insert(row).select('id').single();
    if (error) throw error;
    entryId = data.id;
  }
  const { error } = await supabase
    .from('entry_details')
    .upsert({ entry_id: entryId, data_enc: await seal(detailsKey, JSON.stringify(details)) }, { onConflict: 'entry_id' });
  if (error) throw error;
  return entryId;
}

export async function deleteEntry(id) {
  const { error } = await supabase.from('entries').delete().eq('id', id);
  if (error) throw error;
}

export async function toggleReaction(entry, userId, kind) {
  const mine = entry.reactions.find((r) => r.user_id === userId && r.kind === kind);
  const { error } = mine
    ? await supabase.from('reactions').delete().eq('id', mine.id)
    : await supabase.from('reactions').insert({ entry_id: entry.id, kind });
  if (error) throw error;
}

export async function saveAnswer(keys, day, answer, existingId) {
  const answer_enc = await seal(keys.couple, answer);
  const { error } = existingId
    ? await supabase.from('daily_answers').update({ answer_enc }).eq('id', existingId)
    : await supabase.from('daily_answers').insert({ day, answer_enc });
  if (error) throw error;
}

export async function updateProfile(userId, patch) {
  const { error } = await supabase.from('profiles').update(patch).eq('id', userId);
  if (error) throw error;
}

/** Сохранить отчёты о сне (импорт). Шифруются ключом пары; один отчёт на день — повтор перезаписывает. */
export async function saveSleepReports(keys, userId, reports, onProgress) {
  const key = keys.couple ?? keys.personal;
  let done = 0;
  for (let i = 0; i < reports.length; i += 200) {
    const chunk = await Promise.all(reports.slice(i, i + 200).map(async ({ day, ...data }) => ({
      user_id: userId, day, data_enc: await seal(key, JSON.stringify(data)),
    })));
    const { error } = await supabase.from('sleep_reports').upsert(chunk, { onConflict: 'user_id,day' });
    if (error) throw error;
    done += chunk.length;
    onProgress?.(done);
  }
  return done;
}
