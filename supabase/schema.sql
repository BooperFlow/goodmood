-- =====================================================================
-- GoodMood — схема базы данных.
-- Выполнить ЦЕЛИКОМ один раз: Supabase → SQL Editor → New query → Run.
--
-- Два уровня защиты:
--  1) Сквозное шифрование: настроение, эмоции, заметки и ответы шифруются
--     на устройстве (AES-256-GCM). Сервер хранит только шифротекст и не
--     знает ключей. Поля *_enc / wrapped_* — зашифрованные данные.
--  2) Row Level Security: даже шифротекст отдаётся только тем, кому можно.
-- =====================================================================

create extension if not exists pgcrypto with schema extensions;

-- ---------------------------------------------------------------------
-- Таблицы
-- ---------------------------------------------------------------------

create table public.couples (
  id          uuid primary key default gen_random_uuid(),
  invite_code text unique,                       -- null, когда пара собрана
  invite_key_enc text,                           -- ключ пары, зашифрованный секретом из кода приглашения
  created_by  uuid references auth.users on delete set null,
  created_at  timestamptz not null default now()
);

create table public.profiles (
  id                 uuid primary key references auth.users on delete cascade,
  name               text not null default '' check (char_length(name) <= 40),
  color              text not null default '#8B7CF6' check (color ~ '^#[0-9a-fA-F]{6}$'),
  couple_id          uuid references public.couples on delete set null,
  default_visibility text not null default 'shared'
                     check (default_visibility in ('shared', 'mood_only', 'private')),
  share_low_alerts   boolean not null default true,  -- сообщать партнёру, когда мне тяжело
  notify_partner_low boolean not null default true,  -- получать, когда партнёру тяжело
  notify_reactions   boolean not null default true,
  notify_entries     boolean not null default false,
  notify_answers     boolean not null default true,
  reminder_time      text check (reminder_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
  tz                 text not null default 'UTC',
  -- Ключи, зашифрованные мастер-ключом пользователя (он есть только на устройстве)
  wrapped_personal_key text check (char_length(wrapped_personal_key) < 200),
  wrapped_couple_key   text check (char_length(wrapped_couple_key) < 200),
  -- Прошлые ключи пары (после выхода из пары), чтобы своя история оставалась читаемой
  wrapped_key_archive  text check (char_length(wrapped_key_archive) < 5000),
  created_at         timestamptz not null default now()
);

-- Запись: зашифрованное настроение и видимость. Детали — в entry_details.
-- low_alert = true только если автор сам включил «сообщать партнёру, когда мне тяжело»
create table public.entries (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users on delete cascade,
  day        date not null,
  created_at timestamptz not null default now(),
  mood_enc   text not null check (char_length(mood_enc) < 200),
  low_alert  boolean not null default false,
  visibility text not null default 'shared'
             check (visibility in ('shared', 'mood_only', 'private'))
);
create index entries_user_day on public.entries (user_id, day);

-- Детали записи (эмоции, теги, сила, сон, заметка) — одним зашифрованным блоком.
-- Партнёр получает шифротекст только при visibility = 'shared'.
create table public.entry_details (
  entry_id    uuid primary key references public.entries on delete cascade,
  user_id     uuid not null default auth.uid() references auth.users on delete cascade,
  data_enc    text not null check (char_length(data_enc) < 30000)
);

create table public.reactions (
  id         uuid primary key default gen_random_uuid(),
  entry_id   uuid not null references public.entries on delete cascade,
  user_id    uuid not null default auth.uid() references auth.users on delete cascade,
  kind       text not null check (kind in ('hug', 'heart', 'talk', 'proud', 'tea')),
  created_at timestamptz not null default now(),
  unique (entry_id, user_id, kind)
);

create table public.daily_answers (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users on delete cascade,
  day        date not null,
  answer_enc text not null check (char_length(answer_enc) between 1 and 12000),
  created_at timestamptz not null default now(),
  unique (user_id, day)
);

create table public.push_subscriptions (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users on delete cascade,
  endpoint   text not null,
  p256dh     text not null,
  auth       text not null,
  created_at timestamptz not null default now(),
  unique (user_id, endpoint)
);

-- ---------------------------------------------------------------------
-- Вспомогательные функции (security definer — обходят RLS внутри себя,
-- чтобы правила не зацикливались; наружу отдают только boolean/uuid)
-- ---------------------------------------------------------------------

create or replace function public.my_couple_id() returns uuid
language sql stable security definer set search_path = public as $$
  select couple_id from profiles where id = auth.uid()
$$;

create or replace function public.is_partner(other uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select other is not null
     and other <> auth.uid()
     and exists (
       select 1 from profiles p
       where p.id = other
         and p.couple_id is not null
         and p.couple_id = public.my_couple_id()
     )
$$;

create or replace function public.i_answered(d date) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from daily_answers where user_id = auth.uid() and day = d)
$$;

-- Ответил ли партнёр на вопрос дня (без раскрытия текста ответа)
create or replace function public.partner_answered(d date) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (
    select 1 from daily_answers a
    where a.day = d and public.is_partner(a.user_id)
  )
$$;

create or replace function public.gen_invite_code() returns text
language plpgsql volatile security definer set search_path = public, extensions as $$
declare
  alphabet constant text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  code text;
begin
  loop
    code := '';
    for i in 1..6 loop
      code := code || substr(alphabet, 1 + (get_byte(gen_random_bytes(1), 0) % length(alphabet)), 1);
    end loop;
    exit when not exists (select 1 from couples where invite_code = code);
  end loop;
  return code;
end $$;

-- ---------------------------------------------------------------------
-- Пара: создать / присоединиться / выйти
-- ---------------------------------------------------------------------

create or replace function public.create_couple(invite_key_enc text, wrapped_key text) returns text
language plpgsql security definer set search_path = public as $$
declare
  code text;
  cid uuid;
begin
  if auth.uid() is null then raise exception 'Нужно войти'; end if;
  if (select couple_id from profiles where id = auth.uid()) is not null then
    raise exception 'Ты уже в паре';
  end if;
  if char_length(invite_key_enc) > 200 or char_length(wrapped_key) > 200 then raise exception 'Слишком длинный ключ'; end if;
  code := public.gen_invite_code();
  insert into couples (invite_code, invite_key_enc, created_by)
    values (code, invite_key_enc, auth.uid()) returning id into cid;
  update profiles set couple_id = cid, wrapped_couple_key = wrapped_key where id = auth.uid();
  return code;
end $$;

-- Новый код приглашения (когда в паре пока один человек)
create or replace function public.set_invite(invite_key_enc text) returns text
language plpgsql security definer set search_path = public as $$
declare
  cid uuid;
  code text;
begin
  select couple_id into cid from profiles where id = auth.uid();
  if cid is null then raise exception 'Сначала создай пару'; end if;
  if (select count(*) from profiles where couple_id = cid) >= 2 then raise exception 'В паре уже двое'; end if;
  if char_length(invite_key_enc) > 200 then raise exception 'Слишком длинный ключ'; end if;
  code := public.gen_invite_code();
  update couples set invite_code = code, invite_key_enc = set_invite.invite_key_enc where id = cid;
  return code;
end $$;

-- Получить зашифрованный ключ пары по коду. Расшифровать его можно только
-- секретной частью кода приглашения, которой у сервера нет.
create or replace function public.peek_invite(code text) returns text
language sql stable security definer set search_path = public as $$
  select invite_key_enc from couples where invite_code = upper(trim(code)) and auth.uid() is not null
$$;

create or replace function public.join_couple(code text, wrapped_key text) returns uuid
language plpgsql security definer set search_path = public as $$
declare
  cid uuid;
  members int;
begin
  if auth.uid() is null then raise exception 'Нужно войти'; end if;
  if (select couple_id from profiles where id = auth.uid()) is not null then
    raise exception 'Ты уже в паре — сначала выйди из текущей';
  end if;
  if char_length(wrapped_key) > 200 then raise exception 'Слишком длинный ключ'; end if;
  select id into cid from couples where invite_code = upper(trim(code)) for update;
  if cid is null then raise exception 'Код не найден'; end if;
  select count(*) into members from profiles where couple_id = cid;
  if members >= 2 then raise exception 'В этой паре уже двое'; end if;
  update profiles set couple_id = cid, wrapped_couple_key = wrapped_key where id = auth.uid();
  update couples set invite_code = null, invite_key_enc = null where id = cid;  -- код одноразовый
  return cid;
end $$;

create or replace function public.leave_couple() returns void
language plpgsql security definer set search_path = public as $$
declare
  cid uuid;
begin
  select couple_id into cid from profiles where id = auth.uid();
  if cid is null then return; end if;
  update profiles set couple_id = null, wrapped_couple_key = null where id = auth.uid();
  if exists (select 1 from profiles where couple_id = cid) then
    update couples set invite_code = null, invite_key_enc = null where id = cid;
  else
    delete from couples where id = cid;
  end if;
end $$;

revoke execute on function public.create_couple(text, text), public.join_couple(text, text),
  public.set_invite(text), public.peek_invite(text),
  public.leave_couple(), public.partner_answered(date), public.gen_invite_code()
  from public, anon;
grant execute on function public.create_couple(text, text), public.join_couple(text, text),
  public.set_invite(text), public.peek_invite(text),
  public.leave_couple(), public.partner_answered(date)
  to authenticated;

-- ---------------------------------------------------------------------
-- Восстановление доступа через партнёра
--
-- key_escrow: личный ключ, зашифрованный ключом ПАРЫ. Читать его может только
--   владелец (RLS) — партнёру сервер его не отдаёт. Поэтому прочитать записи
--   «Только мне» не может ни партнёр в одиночку (нет шифротекста), ни сервер
--   в одиночку (нет ключа пары).
-- account_recovery: одноразовый запрос от партнёра. Сервер хранит только хэш
--   токена и ключ пары, зашифрованный секретом, который знают лишь партнёры.
-- ---------------------------------------------------------------------

create table public.key_escrow (
  user_id    uuid primary key default auth.uid() references auth.users on delete cascade,
  blob       text not null check (char_length(blob) < 200),
  updated_at timestamptz not null default now()
);

create table public.account_recovery (
  user_id     uuid primary key references auth.users on delete cascade,  -- кого восстанавливаем
  helper_id   uuid not null references auth.users on delete cascade,     -- партнёр, выдавший код
  token_hash  text not null,
  payload_enc text not null check (char_length(payload_enc) < 300),
  expires_at  timestamptz not null,
  attempts    int not null default 0
);

-- Партнёр создаёт одноразовый код восстановления (действует 30 минут)
create or replace function public.start_partner_recovery(token_hash text, payload_enc text) returns void
language plpgsql security definer set search_path = public as $$
declare
  partner uuid;
begin
  if auth.uid() is null then raise exception 'Нужно войти'; end if;
  select p.id into partner from profiles p
   where p.couple_id = public.my_couple_id() and p.id <> auth.uid();
  if partner is null then raise exception 'В паре пока нет партнёра'; end if;
  if token_hash !~ '^[0-9a-f]{64}$' then raise exception 'Неверный токен'; end if;
  insert into account_recovery (user_id, helper_id, token_hash, payload_enc, expires_at)
  values (partner, auth.uid(), token_hash, payload_enc, now() + interval '30 minutes')
  on conflict (user_id) do update
    set helper_id = excluded.helper_id, token_hash = excluded.token_hash,
        payload_enc = excluded.payload_enc, expires_at = excluded.expires_at, attempts = 0;
end $$;

-- Вызывается БЕЗ входа: логин + токен из кода партнёра + новый пароль входа.
-- Меняет пароль, завершает все старые сессии и отдаёт зашифрованные ключи.
create or replace function public.recover_account(login_email text, auth_token text, new_password text) returns json
language plpgsql security definer set search_path = public, extensions as $$
declare
  uid uuid;
  rec account_recovery%rowtype;
  escrow text;
begin
  select id into uid from auth.users where email = lower(trim(login_email));
  if uid is null then raise exception 'Код недействителен или устарел'; end if;
  select * into rec from account_recovery where user_id = uid for update;
  if rec.user_id is null or rec.expires_at < now() or rec.attempts >= 5 then
    raise exception 'Код недействителен или устарел';
  end if;
  if encode(digest(auth_token, 'sha256'), 'hex') <> rec.token_hash then
    update account_recovery set attempts = attempts + 1 where user_id = uid;
    raise exception 'Неверный код восстановления';
  end if;
  if char_length(new_password) < 20 then raise exception 'Слишком короткий пароль'; end if;

  update auth.users set encrypted_password = crypt(new_password, gen_salt('bf')), updated_at = now()
   where id = uid;
  delete from auth.refresh_tokens where user_id = uid::text;
  delete from auth.sessions where user_id = uid;
  delete from account_recovery where user_id = uid;
  select blob into escrow from key_escrow where user_id = uid;
  return json_build_object('payload', rec.payload_enc, 'escrow', escrow);
end $$;

-- После восстановления: сохранить ключ пары, зашифрованный новым мастер-ключом
create or replace function public.rewrap_couple_key(wrapped_key text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if char_length(wrapped_key) > 200 then raise exception 'Слишком длинный ключ'; end if;
  update profiles set wrapped_couple_key = wrapped_key where id = auth.uid() and couple_id is not null;
end $$;

revoke execute on function public.start_partner_recovery(text, text), public.recover_account(text, text, text),
  public.rewrap_couple_key(text) from public;
grant execute on function public.rewrap_couple_key(text) to authenticated;
grant execute on function public.start_partner_recovery(text, text) to authenticated;
grant execute on function public.recover_account(text, text, text) to anon, authenticated;

-- Профиль создаётся автоматически при регистрации
create or replace function public.handle_new_user() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into profiles (id, name)
  values (new.id, coalesce(left(new.raw_user_meta_data ->> 'name', 40), ''));
  return new;
end $$;

create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- ---------------------------------------------------------------------
-- Row Level Security
-- ---------------------------------------------------------------------

alter table public.couples            enable row level security;
alter table public.profiles           enable row level security;
alter table public.entries            enable row level security;
alter table public.entry_details      enable row level security;
alter table public.reactions          enable row level security;
alter table public.daily_answers      enable row level security;
alter table public.push_subscriptions enable row level security;
alter table public.key_escrow         enable row level security;
alter table public.account_recovery   enable row level security;  -- без политик: только через функции

-- couples: видишь только свою пару; менять — только через функции выше
create policy couples_select on public.couples
  for select using (id = public.my_couple_id());

-- profiles: свой и партнёра; менять — только свой и только разрешённые поля
create policy profiles_select on public.profiles
  for select using (id = auth.uid() or public.is_partner(id));
create policy profiles_update on public.profiles
  for update using (id = auth.uid()) with check (id = auth.uid());
revoke insert, update, delete on public.profiles from anon, authenticated;
grant update (name, color, default_visibility, share_low_alerts, notify_partner_low,
              notify_reactions, notify_entries, notify_answers, reminder_time, tz,
              wrapped_personal_key, wrapped_key_archive)
  on public.profiles to authenticated;

-- entries: свои — всегда; партнёра — если не private
create policy entries_select on public.entries
  for select using (
    user_id = auth.uid()
    or (visibility <> 'private' and public.is_partner(user_id))
  );
create policy entries_insert on public.entries
  for insert with check (user_id = auth.uid());
create policy entries_update on public.entries
  for update using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy entries_delete on public.entries
  for delete using (user_id = auth.uid());

-- entry_details: свои — всегда; партнёра — только если запись 'shared'
create policy details_select on public.entry_details
  for select using (
    user_id = auth.uid()
    or exists (
      select 1 from public.entries e
      where e.id = entry_id and e.visibility = 'shared' and public.is_partner(e.user_id)
    )
  );
create policy details_insert on public.entry_details
  for insert with check (
    user_id = auth.uid()
    and exists (select 1 from public.entries e where e.id = entry_id and e.user_id = auth.uid())
  );
create policy details_update on public.entry_details
  for update using (user_id = auth.uid())
  with check (
    user_id = auth.uid()
    and exists (select 1 from public.entries e where e.id = entry_id and e.user_id = auth.uid())
  );
create policy details_delete on public.entry_details
  for delete using (user_id = auth.uid());

-- reactions: видны обоим в паре; ставить — только на видимые записи партнёра
create policy reactions_select on public.reactions
  for select using (user_id = auth.uid() or public.is_partner(user_id));
create policy reactions_insert on public.reactions
  for insert with check (
    user_id = auth.uid()
    and exists (
      select 1 from public.entries e
      where e.id = entry_id and e.visibility <> 'private' and public.is_partner(e.user_id)
    )
  );
create policy reactions_delete on public.reactions
  for delete using (user_id = auth.uid());

-- daily_answers: ответ партнёра виден только после своего ответа за тот же день
create policy answers_select on public.daily_answers
  for select using (
    user_id = auth.uid()
    or (public.is_partner(user_id) and public.i_answered(day))
  );
create policy answers_insert on public.daily_answers
  for insert with check (user_id = auth.uid());
create policy answers_update on public.daily_answers
  for update using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy answers_delete on public.daily_answers
  for delete using (user_id = auth.uid());

-- key_escrow: только владелец (партнёру — никогда)
create policy escrow_all on public.key_escrow
  for all using (user_id = auth.uid()) with check (user_id = auth.uid());

-- push_subscriptions: только свои
create policy push_all on public.push_subscriptions
  for all using (user_id = auth.uid()) with check (user_id = auth.uid());

-- ---------------------------------------------------------------------
-- Realtime: изменения прилетают сразу (с учётом тех же правил RLS)
-- ---------------------------------------------------------------------
alter publication supabase_realtime add table
  public.entries, public.entry_details, public.reactions,
  public.daily_answers, public.profiles, public.couples;

-- ---------------------------------------------------------------------
-- Версия дневника для экономной синхронизации (= migrations/002_sync_version.sql)
-- ---------------------------------------------------------------------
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

-- ---------------------------------------------------------------------
-- Синхронизация по изменениям (= migrations/003_incremental_sync.sql)
-- ---------------------------------------------------------------------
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

-- ---------------------------------------------------------------------
-- Отчёты о сне (= migrations/004_sleep.sql)
-- ---------------------------------------------------------------------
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
