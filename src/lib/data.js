import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { supabase } from './supabase.js';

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
export function useDiary(userId, { onRemoteEvent, onProfilesChange } = {}) {
  const [raw, setRaw] = useState({ entries: [], details: [], reactions: [], answers: [] });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const timer = useRef(null);
  const cbs = useRef({});
  cbs.current = { onRemoteEvent, onProfilesChange };

  const reload = useCallback(async () => {
    try {
      const [entries, details, reactions, answers] = await Promise.all([
        fetchAll('entries', 'id'),
        fetchAll('entry_details', 'entry_id'),
        fetchAll('reactions', 'id'),
        fetchAll('daily_answers', 'id'),
      ]);
      setRaw({ entries, details, reactions, answers });
      setError(null);
    } catch (e) {
      setError(e);
    } finally {
      setLoading(false);
    }
  }, []);

  const scheduleReload = useCallback(() => {
    clearTimeout(timer.current);
    timer.current = setTimeout(reload, 250);
  }, [reload]);

  useEffect(() => {
    if (!userId) return;
    reload();
    const channel = supabase.channel('goodmood-' + userId);
    for (const table of ['entries', 'entry_details', 'reactions', 'daily_answers']) {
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
        scheduleReload();
        cbs.current.onProfilesChange?.();
      }
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      document.removeEventListener('visibilitychange', onVisible);
      supabase.removeChannel(channel);
      clearTimeout(timer.current);
    };
  }, [userId, reload, scheduleReload]);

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

  return { entries, answers: raw.answers, loading, error, reload };
}

export async function saveEntry({ id, day, mood, visibility, details }) {
  let entryId = id;
  if (id) {
    const { error } = await supabase.from('entries').update({ day, mood, visibility }).eq('id', id);
    if (error) throw error;
  } else {
    const { data, error } = await supabase
      .from('entries').insert({ day, mood, visibility }).select('id').single();
    if (error) throw error;
    entryId = data.id;
  }
  const { error } = await supabase
    .from('entry_details')
    .upsert({ entry_id: entryId, ...details }, { onConflict: 'entry_id' });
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

export async function saveAnswer(day, answer, existingId) {
  const { error } = existingId
    ? await supabase.from('daily_answers').update({ answer }).eq('id', existingId)
    : await supabase.from('daily_answers').insert({ day, answer });
  if (error) throw error;
}

export async function updateProfile(userId, patch) {
  const { error } = await supabase.from('profiles').update(patch).eq('id', userId);
  if (error) throw error;
}
