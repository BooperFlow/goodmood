import { useMemo, useState } from 'react';
import { COUPLE_TAGS, EMOTIONS, MOODS, TAGS, VISIBILITY } from '../lib/constants.js';
import { todayStr } from '../lib/dates.js';
import { deleteEntry, saveEntry } from '../lib/data.js';
import { humanError } from '../lib/supabase.js';
import { Chip, Sheet, useApp } from '../components/ui.jsx';

const toggle = (list, x) => (list.includes(x) ? list.filter((y) => y !== x) : [...list, x]);

export default function EntryForm({ entry, day, mood: initialMood, onClose }) {
  const { profile, entries, toast, keys } = useApp();
  const d = entry?.details;
  const [form, setForm] = useState({
    day: entry?.day ?? day ?? todayStr(),
    mood: entry?.mood ?? initialMood ?? null,
    emotions: d?.emotions ?? [],
    tags: d?.tags ?? [],
    intensity: d?.intensity ?? null,
    sleep: d?.sleep_hours != null ? Number(d.sleep_hours) : null,
    note: d?.note ?? '',
    visibility: entry?.visibility ?? profile.default_visibility ?? 'shared',
  });
  const [customTag, setCustomTag] = useState('');
  const [more, setMore] = useState(Boolean(entry));
  const [busy, setBusy] = useState(false);
  const set = (patch) => setForm((f) => ({ ...f, ...patch }));

  const customTags = useMemo(() => {
    const known = new Set([...TAGS, ...COUPLE_TAGS]);
    const used = new Set();
    for (const e of entries) for (const t of e.details?.tags ?? []) if (!known.has(t)) used.add(t);
    for (const t of form.tags) if (!known.has(t)) used.add(t);
    return [...used];
  }, [entries, form.tags]);

  function addCustom(e) {
    e.preventDefault();
    const t = customTag.trim().slice(0, 30);
    if (t && !form.tags.includes(t)) set({ tags: [...form.tags, t] });
    setCustomTag('');
  }

  async function save() {
    if (!form.mood) return;
    setBusy(true);
    try {
      await saveEntry(keys, profile, {
        id: entry?.id,
        day: form.day,
        mood: form.mood,
        visibility: form.visibility,
        details: {
          emotions: form.emotions,
          tags: form.tags,
          intensity: form.intensity,
          sleep_hours: form.sleep,
          note: form.note.trim() || null,
        },
      });
      toast(entry ? 'Запись обновлена' : 'Записано 🌿');
      onClose();
    } catch (e) {
      toast(humanError(e), 'error');
      setBusy(false);
    }
  }

  async function remove() {
    if (!confirm('Удалить эту запись?')) return;
    setBusy(true);
    try {
      await deleteEntry(entry.id);
      toast('Запись удалена');
      onClose();
    } catch (e) {
      toast(humanError(e), 'error');
      setBusy(false);
    }
  }

  return (
    <Sheet
      title={entry ? 'Изменить запись' : 'Как ты сейчас?'}
      onClose={onClose}
      footer={
        <>
          {entry && <button className="btn danger ghost" onClick={remove} disabled={busy}>Удалить</button>}
          <button className="btn primary grow" onClick={save} disabled={busy || !form.mood}>
            {busy ? 'Сохраняю…' : 'Сохранить'}
          </button>
        </>
      }
    >
      <div className="mood-picker">
        {MOODS.map((m) => (
          <button
            key={m.v}
            type="button"
            className={`mood-option ${form.mood === m.v ? 'active' : ''}`}
            style={{ '--c': m.color }}
            onClick={() => set({ mood: m.v })}
          >
            <span className="mood-circle" />
            <span>{m.label}</span>
          </button>
        ))}
      </div>

      <section className="form-section">
        <h3>Что чувствуешь?</h3>
        <div className="chips">
          {EMOTIONS.pleasant.map((x) => (
            <Chip key={x} tone="warm" active={form.emotions.includes(x)} onClick={() => set({ emotions: toggle(form.emotions, x) })}>{x}</Chip>
          ))}
        </div>
        <div className="chips">
          {EMOTIONS.unpleasant.map((x) => (
            <Chip key={x} tone="cool" active={form.emotions.includes(x)} onClick={() => set({ emotions: toggle(form.emotions, x) })}>{x}</Chip>
          ))}
        </div>
      </section>

      <section className="form-section">
        <h3>Кто видит запись</h3>
        <div className="visibility">
          {VISIBILITY.map((v) => (
            <button key={v.k} type="button" className={form.visibility === v.k ? 'active' : ''} onClick={() => set({ visibility: v.k })}>
              <span>{v.icon}</span>{v.label}
            </button>
          ))}
        </div>
        <p className="hint">{VISIBILITY.find((v) => v.k === form.visibility).hint}</p>
      </section>

      {!more ? (
        <button className="btn ghost wide" onClick={() => setMore(true)}>+ Теги, сон, заметка</button>
      ) : (
        <>
          <section className="form-section">
            <h3>Что повлияло?</h3>
            <div className="chips">
              {TAGS.map((x) => (
                <Chip key={x} active={form.tags.includes(x)} onClick={() => set({ tags: toggle(form.tags, x) })}>#{x}</Chip>
              ))}
            </div>
            <div className="chips">
              {COUPLE_TAGS.map((x) => (
                <Chip key={x} tone="pink" active={form.tags.includes(x)} onClick={() => set({ tags: toggle(form.tags, x) })}>💞 {x}</Chip>
              ))}
              {customTags.map((x) => (
                <Chip key={x} active={form.tags.includes(x)} onClick={() => set({ tags: toggle(form.tags, x) })}>#{x}</Chip>
              ))}
            </div>
            <form className="inline-form" onSubmit={addCustom}>
              <input value={customTag} onChange={(e) => setCustomTag(e.target.value)} placeholder="Свой тег" maxLength={30} />
              <button className="btn small" disabled={!customTag.trim()}>Добавить</button>
            </form>
          </section>

          <section className="form-section row-2">
            <label>
              <span className="label-row">Сила эмоций {form.intensity ? <b>{form.intensity}/10</b> : <i>не указано</i>}</span>
              <input type="range" min="1" max="10" value={form.intensity ?? 5}
                onChange={(e) => set({ intensity: Number(e.target.value) })} />
            </label>
            <label>
              <span className="label-row">Сон, часов</span>
              <div className="stepper">
                <button type="button" onClick={() => set({ sleep: Math.max(0, (form.sleep ?? 7.5) - 0.5) })}>−</button>
                <span>{form.sleep ?? '—'}</span>
                <button type="button" onClick={() => set({ sleep: Math.min(24, (form.sleep ?? 7) + 0.5) })}>+</button>
                {form.sleep != null && <button type="button" className="link" onClick={() => set({ sleep: null })}>сброс</button>}
              </div>
            </label>
          </section>

          <section className="form-section">
            <h3>Заметка</h3>
            <textarea rows={4} value={form.note} onChange={(e) => set({ note: e.target.value })} maxLength={5000}
              placeholder="Что произошло? Что повлияло на настроение?" />
          </section>

          <section className="form-section">
            <label>Дата
              <input type="date" value={form.day} max={todayStr()} onChange={(e) => e.target.value && set({ day: e.target.value })} />
            </label>
          </section>
        </>
      )}
    </Sheet>
  );
}
