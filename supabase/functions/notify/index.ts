// GoodMood — отправка пуш-уведомлений.
// Вызывается триггерами базы (новая запись / реакция / ответ на вопрос дня)
// и по расписанию (напоминания). Защищена общим секретом WEBHOOK_SECRET.
import webpush from "npm:web-push@3.6.7";
import { createClient } from "npm:@supabase/supabase-js@2";

const supabase = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
);

webpush.setVapidDetails(
  Deno.env.get("VAPID_SUBJECT") ?? "mailto:goodmood@example.com",
  Deno.env.get("VAPID_PUBLIC_KEY")!,
  Deno.env.get("VAPID_PRIVATE_KEY")!,
);

const SECRET = Deno.env.get("WEBHOOK_SECRET")!;

const REACTION_TEXT: Record<string, string> = {
  hug: "🤗 обнимает тебя",
  heart: "❤️ отправляет любовь",
  talk: "💬 хочет поговорить",
  proud: "✨ гордится тобой",
  tea: "☕ предлагает чай",
};

type Profile = {
  id: string;
  name: string;
  couple_id: string | null;
  share_low_alerts: boolean;
  notify_partner_low: boolean;
  notify_reactions: boolean;
  notify_entries: boolean;
  notify_answers: boolean;
  reminder_time: string | null;
  tz: string;
};

async function getProfile(id: string): Promise<Profile | null> {
  const { data } = await supabase.from("profiles").select("*").eq("id", id).maybeSingle();
  return data;
}

async function getPartner(p: Profile): Promise<Profile | null> {
  if (!p.couple_id) return null;
  const { data } = await supabase
    .from("profiles").select("*")
    .eq("couple_id", p.couple_id).neq("id", p.id)
    .maybeSingle();
  return data;
}

async function sendTo(userId: string, payload: Record<string, string>) {
  const { data: subs } = await supabase
    .from("push_subscriptions").select("*").eq("user_id", userId);
  await Promise.all((subs ?? []).map(async (s) => {
    try {
      await webpush.sendNotification(
        { endpoint: s.endpoint, keys: { p256dh: s.p256dh, auth: s.auth } },
        JSON.stringify(payload),
        { TTL: 6 * 3600 },
      );
    } catch (e) {
      const code = (e as { statusCode?: number }).statusCode;
      if (code === 404 || code === 410) {
        await supabase.from("push_subscriptions").delete().eq("id", s.id);
      } else {
        console.error("push failed", code, e);
      }
    }
  }));
}

const nameOf = (p: Profile) => p.name || "Партнёр";

// Настроение зашифровано — сервер его не знает. low_alert автор ставит сам,
// только если включил «сообщать партнёру, когда мне тяжело».
async function onEntry(rec: { user_id: string; low_alert: boolean; visibility: string }) {
  if (rec.visibility === "private") return;
  const author = await getProfile(rec.user_id);
  if (!author) return;
  const partner = await getPartner(author);
  if (!partner) return;
  if (rec.low_alert && partner.notify_partner_low) {
    await sendTo(partner.id, {
      title: `${nameOf(author)}: непростой момент`,
      body: "Может, написать, обнять или просто побыть рядом?",
      tag: "low-" + author.id,
    });
  } else if (partner.notify_entries) {
    await sendTo(partner.id, {
      title: "GoodMood",
      body: `Новая запись от ${nameOf(author)}`,
      tag: "entry-" + author.id,
    });
  }
}

async function onReaction(rec: { user_id: string; entry_id: string; kind: string }) {
  const { data: entry } = await supabase
    .from("entries").select("user_id").eq("id", rec.entry_id).maybeSingle();
  if (!entry || entry.user_id === rec.user_id) return;
  const [author, owner] = await Promise.all([getProfile(rec.user_id), getProfile(entry.user_id)]);
  if (!author || !owner || !owner.notify_reactions) return;
  if (!author.couple_id || author.couple_id !== owner.couple_id) return;
  await sendTo(owner.id, {
    title: nameOf(author),
    body: REACTION_TEXT[rec.kind] ?? "отреагировал(а) на твою запись",
    tag: "reaction-" + rec.entry_id,
  });
}

async function onAnswer(rec: { user_id: string }) {
  const author = await getProfile(rec.user_id);
  if (!author) return;
  const partner = await getPartner(author);
  if (!partner || !partner.notify_answers) return;
  await sendTo(partner.id, {
    title: "Вопрос дня",
    body: `${nameOf(author)} уже ответил(а). Ответь, чтобы увидеть ответ`,
    tag: "answer",
    url: "/?tab=question",
  });
}

function localNow(tz: string) {
  const fmt = (zone: string) => {
    const parts = new Intl.DateTimeFormat("en-CA", {
      timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit",
      hour: "2-digit", minute: "2-digit", hourCycle: "h23",
    }).formatToParts(new Date());
    const get = (t: string) => parts.find((p) => p.type === t)!.value;
    return {
      day: `${get("year")}-${get("month")}-${get("day")}`,
      minutes: Number(get("hour")) * 60 + Number(get("minute")),
    };
  };
  try { return fmt(tz); } catch { return fmt("UTC"); }
}

// Запускается каждые 15 минут: напоминает тем, у кого настало время
// и кто сегодня ещё ничего не записал.
async function reminders() {
  const { data: profiles } = await supabase
    .from("profiles").select("*").not("reminder_time", "is", null);
  for (const p of (profiles ?? []) as Profile[]) {
    const [h, m] = p.reminder_time!.split(":").map(Number);
    const now = localNow(p.tz);
    const diff = (now.minutes - (h * 60 + m) + 1440) % 1440;
    if (diff >= 15) continue;
    const { count } = await supabase
      .from("entries").select("id", { count: "exact", head: true })
      .eq("user_id", p.id).eq("day", now.day);
    if (count) continue;
    await sendTo(p.id, {
      title: "Как ты сейчас?",
      body: "Пара секунд, чтобы отметить настроение 🌿",
      tag: "reminder",
    });
  }
}

Deno.serve(async (req) => {
  if (!SECRET || req.headers.get("x-webhook-secret") !== SECRET) {
    return new Response("forbidden", { status: 403 });
  }
  try {
    const body = await req.json();
    if (body.kind === "reminders") await reminders();
    else if (body.table === "entries") await onEntry(body.record);
    else if (body.table === "reactions") await onReaction(body.record);
    else if (body.table === "daily_answers") await onAnswer(body.record);
    return new Response("ok");
  } catch (e) {
    console.error(e);
    return new Response("error", { status: 500 });
  }
});
