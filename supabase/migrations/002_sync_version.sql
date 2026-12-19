-- =====================================================================
-- GoodMood — миграция 002: «версия дневника» для экономной синхронизации.
-- Безопасно для существующих данных, можно запускать повторно.
-- Supabase → SQL Editor → вставить → Run.
--
-- Приложение раз в 30 секунд спрашивает только diary_version() (несколько
-- байт) и скачивает дневник целиком, лишь когда версия изменилась.
-- =====================================================================

alter table public.entries       add column if not exists updated_at timestamptz not null default now();
alter table public.entry_details add column if not exists updated_at timestamptz not null default now();
alter table public.daily_answers add column if not exists updated_at timestamptz not null default now();

create or replace function public.touch_updated_at() returns trigger
language plpgsql as $$
begin
  new.updated_at := now();
  return new;
end $$;

drop trigger if exists touch_updated_at on public.entries;
drop trigger if exists touch_updated_at on public.entry_details;
drop trigger if exists touch_updated_at on public.daily_answers;
create trigger touch_updated_at before update on public.entries       for each row execute function public.touch_updated_at();
create trigger touch_updated_at before update on public.entry_details for each row execute function public.touch_updated_at();
create trigger touch_updated_at before update on public.daily_answers for each row execute function public.touch_updated_at();

-- security invoker: считает только то, что пользователю и так видно по RLS.
-- Количество строк ловит удаления, max(updated_at) — добавления и правки.
create or replace function public.diary_version() returns text
language sql stable security invoker set search_path = public as $$
  select concat_ws('|',
    (select count(*) || '/' || coalesce(max(updated_at)::text, '') from entries),
    (select count(*) || '/' || coalesce(max(updated_at)::text, '') from entry_details),
    (select count(*) || '/' || coalesce(max(created_at)::text, '') from reactions),
    (select count(*) || '/' || coalesce(max(updated_at)::text, '') from daily_answers),
    (select md5(coalesce(string_agg(p::text, ',' order by p.id), '')) from profiles p),
    (select md5(coalesce(string_agg(c::text, ',' order by c.id), '')) from couples c)
  )
$$;

revoke execute on function public.diary_version() from public, anon;
grant execute on function public.diary_version() to authenticated;
