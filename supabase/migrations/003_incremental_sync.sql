-- =====================================================================
-- GoodMood — миграция 003: синхронизация по изменениям.
-- Безопасно для существующих данных, можно запускать повторно.
-- Нужна миграция 002 (или свежая schema.sql).
--
-- Телефон хранит дневник у себя (зашифрованным) и скачивает только
-- новое/изменённое. Об удалениях узнаёт по «надгробиям» — в них только
-- id удалённой строки, никакого содержимого. Хранятся 90 дней.
-- Плюс ежедневная самоочистка служебного мусора (см. конец файла).
-- =====================================================================

create table if not exists public.tombstones (
  id         bigserial primary key,
  tbl        text not null,          -- entries | entry_details | reactions | daily_answers
  row_id     uuid not null,          -- id удалённой строки (для entry_details — entry_id)
  user_id    uuid not null,          -- владелец строки (для RLS)
  deleted_at timestamptz not null default now()
);
create index if not exists tombstones_deleted_at on public.tombstones (deleted_at);

alter table public.tombstones enable row level security;
drop policy if exists tombstones_select on public.tombstones;
create policy tombstones_select on public.tombstones
  for select using (user_id = auth.uid() or public.is_partner(user_id));
revoke insert, update, delete on public.tombstones from anon, authenticated;

create or replace function public.goodmood_tombstone() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if tg_op = 'DELETE' then
    insert into tombstones (tbl, row_id, user_id)
    values (tg_table_name,
            (to_jsonb(old) ->> case when tg_table_name = 'entry_details' then 'entry_id' else 'id' end)::uuid,
            old.user_id);
    -- изредка чистим старые надгробия (старше 90 дней)
    if random() < 0.02 then delete from tombstones where deleted_at < now() - interval '90 days'; end if;
    return old;
  end if;
  -- Смена видимости записи: партнёр должен выкинуть её из кэша
  -- (если она ему всё ещё видна, она придёт заново как изменённая)
  if new.visibility is distinct from old.visibility then
    insert into tombstones (tbl, row_id, user_id) values ('entries', new.id, new.user_id), ('entry_details', new.id, new.user_id);
  end if;
  return new;
end $$;

drop trigger if exists goodmood_tombstone on public.entries;
drop trigger if exists goodmood_tombstone_upd on public.entries;
drop trigger if exists goodmood_tombstone on public.entry_details;
drop trigger if exists goodmood_tombstone on public.reactions;
drop trigger if exists goodmood_tombstone on public.daily_answers;
create trigger goodmood_tombstone after delete on public.entries for each row execute function public.goodmood_tombstone();
create trigger goodmood_tombstone_upd after update of visibility on public.entries for each row execute function public.goodmood_tombstone();
create trigger goodmood_tombstone after delete on public.entry_details for each row execute function public.goodmood_tombstone();
create trigger goodmood_tombstone after delete on public.reactions for each row execute function public.goodmood_tombstone();
create trigger goodmood_tombstone after delete on public.daily_answers for each row execute function public.goodmood_tombstone();

create index if not exists entries_updated_at on public.entries (updated_at);
create index if not exists entry_details_updated_at on public.entry_details (updated_at);
create index if not exists daily_answers_updated_at on public.daily_answers (updated_at);
create index if not exists reactions_created_at on public.reactions (created_at);

-- ---------------------------------------------------------------------
-- Самоочистка сервера: раз в сутки удаляем служебный мусор.
-- Сами записи дневника НЕ трогаются.
-- ---------------------------------------------------------------------
alter table public.couples add column if not exists invite_created_at timestamptz default now();

create or replace function public.goodmood_set_invite_time() returns trigger
language plpgsql as $$
begin
  if new.invite_code is distinct from old.invite_code then new.invite_created_at := now(); end if;
  return new;
end $$;
drop trigger if exists goodmood_invite_time on public.couples;
create trigger goodmood_invite_time before update of invite_code on public.couples
  for each row execute function public.goodmood_set_invite_time();

create or replace function public.goodmood_cleanup() returns json
language plpgsql security definer set search_path = public as $$
declare
  t int; r int; c int; i int;
begin
  delete from tombstones where deleted_at < now() - interval '90 days';
  get diagnostics t = row_count;
  delete from account_recovery where expires_at < now();
  get diagnostics r = row_count;
  delete from couples cp where not exists (select 1 from profiles p where p.couple_id = cp.id);
  get diagnostics c = row_count;
  update couples set invite_code = null, invite_key_enc = null
   where invite_code is not null and invite_created_at < now() - interval '14 days';
  get diagnostics i = row_count;
  return json_build_object('tombstones', t, 'recovery', r, 'empty_couples', c, 'stale_invites', i);
end $$;
revoke execute on function public.goodmood_cleanup() from public, anon, authenticated;

-- Расписание: каждый день в 04:00 UTC (если pg_cron недоступен — пропускаем без ошибки)
do $do$
begin
  create extension if not exists pg_cron;
  perform cron.unschedule('goodmood-cleanup') where exists (select 1 from cron.job where jobname = 'goodmood-cleanup');
  perform cron.schedule('goodmood-cleanup', '0 4 * * *', 'select public.goodmood_cleanup()');
exception when others then
  raise notice 'pg_cron недоступен, самоочистка по расписанию не включена: %', sqlerrm;
end
$do$;
