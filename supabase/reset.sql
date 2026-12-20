-- =====================================================================
-- GoodMood — ПОЛНЫЙ СБРОС базы.
-- ⚠️ Удаляет ВСЕ записи и ВСЕ аккаунты. Нужен только при первой настройке
-- (например, если раньше выполнялась старая версия schema.sql).
-- После него выполни supabase/schema.sql.
-- =====================================================================

drop trigger if exists on_auth_user_created on auth.users;

drop table if exists
  public.sleep_reports, public.tombstones, public.account_recovery, public.key_escrow, public.push_subscriptions,
  public.daily_answers, public.reactions, public.entry_details, public.entries,
  public.profiles, public.couples
  cascade;

drop function if exists
  public.create_couple(), public.create_couple(text, text),
  public.join_couple(text), public.join_couple(text, text),
  public.leave_couple(), public.set_invite(text), public.peek_invite(text),
  public.start_partner_recovery(text, text), public.recover_account(text, text, text),
  public.rewrap_couple_key(text), public.partner_answered(date), public.i_answered(date),
  public.is_partner(uuid), public.my_couple_id(), public.gen_invite_code(),
  public.handle_new_user(), public.goodmood_notify(),
  public.goodmood_push_url(), public.goodmood_push_secret(),
  public.diary_version(), public.touch_updated_at(), public.goodmood_tombstone(),
  public.goodmood_cleanup(), public.goodmood_set_invite_time()
  cascade;

-- Старые тестовые аккаунты (без них не будет «логин уже занят»)
delete from auth.users;
