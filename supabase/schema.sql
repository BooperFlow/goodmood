-- =====================================================================
-- GoodMood — схема базы данных.
-- Выполнить ЦЕЛИКОМ один раз: Supabase → SQL Editor → New query → Run.
--
-- Главный принцип: доступ проверяет сама база (Row Level Security),
-- а не приложение. Приватные записи партнёру физически не отдаются.
-- =====================================================================

create extension if not exists pgcrypto with schema extensions;

-- ---------------------------------------------------------------------
-- Таблицы
-- ---------------------------------------------------------------------

create table public.couples (
  id          uuid primary key default gen_random_uuid(),
  invite_code text unique,                       -- null, когда пара собрана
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
  created_at         timestamptz not null default now()
);

-- Запись: только настроение и видимость. Всё личное — в entry_details.
create table public.entries (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users on delete cascade,
  day        date not null,
  created_at timestamptz not null default now(),
  mood       smallint not null check (mood between 1 and 5),
  visibility text not null default 'shared'
             check (visibility in ('shared', 'mood_only', 'private'))
);
create index entries_user_day on public.entries (user_id, day);

-- Детали записи. Партнёр видит их только при visibility = 'shared'.
create table public.entry_details (
  entry_id    uuid primary key references public.entries on delete cascade,
  user_id     uuid not null default auth.uid() references auth.users on delete cascade,
  emotions    text[] not null default '{}',
  tags        text[] not null default '{}',
  intensity   smallint check (intensity between 1 and 10),
  sleep_hours numeric(3, 1) check (sleep_hours between 0 and 24),
  note        text check (char_length(note) <= 5000)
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
  answer     text not null check (char_length(answer) between 1 and 2000),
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

create or replace function public.create_couple() returns text
language plpgsql security definer set search_path = public as $$
declare
  code text;
  cid uuid;
begin
  if auth.uid() is null then raise exception 'Нужно войти'; end if;
  if (select couple_id from profiles where id = auth.uid()) is not null then
    raise exception 'Ты уже в паре';
  end if;
  code := public.gen_invite_code();
  insert into couples (invite_code, created_by) values (code, auth.uid()) returning id into cid;
  update profiles set couple_id = cid where id = auth.uid();
  return code;
end $$;

create or replace function public.join_couple(code text) returns uuid
language plpgsql security definer set search_path = public as $$
declare
  cid uuid;
  members int;
begin
  if auth.uid() is null then raise exception 'Нужно войти'; end if;
  if (select couple_id from profiles where id = auth.uid()) is not null then
    raise exception 'Ты уже в паре — сначала выйди из текущей';
  end if;
  select id into cid from couples where invite_code = upper(trim(code)) for update;
  if cid is null then raise exception 'Код не найден'; end if;
  select count(*) into members from profiles where couple_id = cid;
  if members >= 2 then raise exception 'В этой паре уже двое'; end if;
  update profiles set couple_id = cid where id = auth.uid();
  update couples set invite_code = null where id = cid;  -- код одноразовый
  return cid;
end $$;

create or replace function public.leave_couple() returns void
language plpgsql security definer set search_path = public as $$
declare
  cid uuid;
begin
  select couple_id into cid from profiles where id = auth.uid();
  if cid is null then return; end if;
  update profiles set couple_id = null where id = auth.uid();
  if exists (select 1 from profiles where couple_id = cid) then
    update couples set invite_code = public.gen_invite_code() where id = cid;
  else
    delete from couples where id = cid;
  end if;
end $$;

revoke execute on function public.create_couple(), public.join_couple(text),
  public.leave_couple(), public.partner_answered(date), public.gen_invite_code()
  from public, anon;
grant execute on function public.create_couple(), public.join_couple(text),
  public.leave_couple(), public.partner_answered(date)
  to authenticated;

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
              notify_reactions, notify_entries, notify_answers, reminder_time, tz)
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

-- push_subscriptions: только свои
create policy push_all on public.push_subscriptions
  for all using (user_id = auth.uid()) with check (user_id = auth.uid());

-- ---------------------------------------------------------------------
-- Realtime: изменения прилетают сразу (с учётом тех же правил RLS)
-- ---------------------------------------------------------------------
alter publication supabase_realtime add table
  public.entries, public.entry_details, public.reactions,
  public.daily_answers, public.profiles, public.couples;
