package dev.goodmood.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.goodmood.AppViewModel
import dev.goodmood.Tab
import dev.goodmood.data.Dates
import dev.goodmood.data.Entry
import dev.goodmood.data.Stats
import java.time.LocalTime

@Composable
fun TodayScreen(vm: AppViewModel, openForm: (FormArgs) -> Unit, openTab: (Tab) -> Unit) {
    val c = vm.couple ?: return
    val me = c.me
    val partner = c.partner
    val today = Dates.today()
    val todays = vm.entries.filter { it.day == today }.sortedByDescending { it.createdAt }
    val partnerToday = partner?.let { p -> todays.filter { it.userId == p.id } }.orEmpty()
    val answered = vm.answers.any { it.userId == vm.userId && it.day == today }
    val ex = LocalExtra.current
    val ctx = LocalContext.current
    val h = LocalTime.now().hour
    val greeting = when { h < 5 -> "Доброй ночи"; h < 12 -> "Доброе утро"; h < 18 -> "Добрый день"; else -> "Добрый вечер" }

    Muted(Dates.long(today))
    H1(greeting + if (me.name.isNotBlank()) ", ${me.name}" else "")

    if (partner == null && c.couple?.inviteCode != null) {
        GmCard(color = ex.accentSoft) {
            Text("Ждём партнёра 💌 Отправь код приглашения:")
            Text(c.couple.inviteCode, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 6.sp)
            OutlinedButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("GoodMood", c.couple.inviteCode))
                vm.toast("Код скопирован")
            }) { Text("Скопировать") }
        }
    }

    GmCard {
        H2("Как ты сейчас?")
        MoodRow(null) { openForm(FormArgs(day = today, mood = it)) }
    }

    if (partner != null) GmCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PersonDot(partner.color, 12)
            Text(partner.displayName, fontWeight = FontWeight.Bold)
            if (partnerToday.isEmpty()) Muted("сегодня ещё ничего не отметил(а)")
            else {
                partnerToday.take(4).forEach { e -> Box(Modifier.size(14.dp).clip(CircleShape).background(moodColor(e.mood))) }
                Muted("${moodOf(partnerToday[0].mood.toDouble()).label.lowercase()}, в ${Dates.time(partnerToday[0].createdAt)}")
            }
        }
    }

    if (Stats.needsSupport(vm.entries, vm.userId)) GmCard(color = ex.cool) {
        Text("Похоже, последние дни даются тяжело 🫂", fontWeight = FontWeight.Bold)
        Text("Ты не обязан(а) справляться в одиночку. Поговори с близким человеком или со специалистом. Если совсем тяжело, позвони на телефон доверия в своей стране: там помогают бесплатно и анонимно.")
    }

    GmCard(onClick = { openTab(Tab.Question) }) {
        Muted("Вопрос дня")
        Text(Dates.question(today), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Muted(if (answered) "Ты уже ответил(а) ✓" else "Ответить →")
    }

    H2("Сегодня", Modifier)
    if (todays.isEmpty()) EmptyText("Пока нет записей. Начни с одного нажатия выше 👆")
    todays.forEach { EntryItem(vm, it, openForm) }

    val week = Stats.inPeriod(vm.entries.filter { it.userId == vm.userId }, 7)
    if (week.size >= 3) GmCard {
        H2("Твоя неделя")
        Text("Среднее настроение: ${Stats.r1(Stats.avg(week.map { it.mood }))} из 5 · записей: ${week.size} · дней с записями за месяц: ${Stats.activeDays(vm.entries, vm.userId)}")
        val emo = Stats.topCounts(week.map { it.details?.emotions.orEmpty() }, 3)
        if (emo.isNotEmpty()) Muted("Чаще всего: " + emo.joinToString { it.first.lowercase() })
    }
}

@Composable
fun EntryItem(vm: AppViewModel, e: Entry, openForm: (FormArgs) -> Unit) {
    val c = vm.couple ?: return
    EntryCard(e, vm.userId, c.me, c.partner, onEdit = { openForm(FormArgs(entry = it)) }, onReact = vm::toggleReaction)
}
