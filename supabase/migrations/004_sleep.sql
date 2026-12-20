-- =====================================================================
-- GoodMood — миграция 004: отчёты о сне (из Health Connect на Android:
-- Mi Fitness, Samsung Health, Zepp и др. передают туда сон с часов).
-- Безопасно для существующих данных, можно запускать повторно.
-- Нужны миграции 002 и 003 (или свежая schema.sql).
--
-- Отчёт шифруется на телефоне ключом пары, сервер видит только шифротекст.
-- Один отчёт на человека в день (день = дата пробуждения).
-- =====================================================================

create table if not exists public.sleep_reports (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users on delete cascade,
  day        date not null,
  data_enc   text not null check (char_length(data_enc) < 4000),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (user_id, day)
);
create index if not exists sleep_reports_updated_at on public.sleep_reports (updated_at);

alter table public.sleep_reports enable row level security;
drop policy if exists sleep_select on public.sleep_reports;
drop policy if exists sleep_insert on public.sleep_reports;
drop policy if exists sleep_update on public.sleep_reports;
drop policy if exists sleep_delete on public.sleep_reports;
create policy sleep_select on public.sleep_reports
  for select using (user_id = auth.uid() or public.is_partner(user_id));
create policy sleep_insert on public.sleep_reports
  for insert with check (user_id = auth.uid());
create policy sleep_update on public.sleep_reports
  for update using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy sleep_delete on public.sleep_reports
  for delete using (user_id = auth.uid());

drop trigger if exists touch_updated_at on public.sleep_reports;
create trigger touch_updated_at before update on public.sleep_reports
  for each row execute function public.touch_updated_at();
drop trigger if exists goodmood_tombstone on public.sleep_reports;
create trigger goodmood_tombstone after delete on public.sleep_reports
  for each row execute function public.goodmood_tombstone();

do $do$
begin
  alter publication supabase_realtime add table public.sleep_reports;
exception when duplicate_object then null;
end
$do$;

-- Версия дневника теперь учитывает и сон
create or replace function public.diary_version() returns text
language sql stable security invoker set search_path = public as $$
  select concat_ws('|',
    (select count(*) || '/' || coalesce(max(updated_at)::text, '') from entries),
    (select count(*) || '/' || coalesce(max(updated_at)::text, '') from entry_details),
    (select count(*) || '/' || coalesce(max(created_at)::text, '') from reactions),
    (select count(*) || '/' || coalesce(max(updated_at)::text, '') from daily_answers),
    (select md5(coalesce(string_agg(p::text, ',' order by p.id), '')) from profiles p),
    (select md5(coalesce(string_agg(c::text, ',' order by c.id), '')) from couples c),
    (select count(*) || '/' || coalesce(max(updated_at)::text, '') from sleep_reports)
  )
$$;
revoke execute on function public.diary_version() from public, anon;
grant execute on function public.diary_version() to authenticated;
