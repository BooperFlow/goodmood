-- =====================================================================
-- GoodMood — пуш-уведомления и напоминания (необязательный шаг).
-- Выполнять ПОСЛЕ schema.sql и ПОСЛЕ создания функции notify.
--
-- Перед запуском замени два значения ниже:
--   PROJECT_REF     — из адреса проекта https://PROJECT_REF.supabase.co
--   WEBHOOK_SECRET  — то же значение, что в секретах функции
-- =====================================================================

create extension if not exists pg_net;
create extension if not exists pg_cron;

create or replace function public.goodmood_push_url() returns text
language sql immutable as $$ select 'https://PROJECT_REF.supabase.co/functions/v1/notify' $$;

create or replace function public.goodmood_push_secret() returns text
language sql immutable as $$ select 'WEBHOOK_SECRET' $$;

revoke execute on function public.goodmood_push_url(), public.goodmood_push_secret()
  from public, anon, authenticated;

create or replace function public.goodmood_notify() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  perform net.http_post(
    url     := public.goodmood_push_url(),
    headers := jsonb_build_object(
                 'Content-Type', 'application/json',
                 'x-webhook-secret', public.goodmood_push_secret()),
    body    := jsonb_build_object('table', tg_table_name, 'record', to_jsonb(new))
  );
  return new;
end $$;

drop trigger if exists goodmood_push on public.entries;
drop trigger if exists goodmood_push on public.reactions;
drop trigger if exists goodmood_push on public.daily_answers;

create trigger goodmood_push after insert on public.entries
  for each row execute function public.goodmood_notify();
create trigger goodmood_push after insert on public.reactions
  for each row execute function public.goodmood_notify();
create trigger goodmood_push after insert on public.daily_answers
  for each row execute function public.goodmood_notify();

-- Напоминания: каждые 15 минут
select cron.unschedule('goodmood-reminders')
  where exists (select 1 from cron.job where jobname = 'goodmood-reminders');

select cron.schedule(
  'goodmood-reminders',
  '*/15 * * * *',
  $$
  select net.http_post(
    url     := public.goodmood_push_url(),
    headers := jsonb_build_object(
                 'Content-Type', 'application/json',
                 'x-webhook-secret', public.goodmood_push_secret()),
    body    := '{"kind":"reminders"}'::jsonb
  );
  $$
);
