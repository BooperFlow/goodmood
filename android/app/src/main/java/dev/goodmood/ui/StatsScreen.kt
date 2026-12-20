package dev.goodmood.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.goodmood.AppViewModel
import dev.goodmood.data.Dates
import dev.goodmood.data.Entry
import dev.goodmood.data.Stats

@Composable
fun StatsScreen(vm: AppViewModel, openDay: (String) -> Unit) {
    // «Итоги»: календарь и статистика в одной вкладке
    Segmented(vm.statsView, listOf("calendar" to "📅 Календарь", "stats" to "📊 Статистика")) { vm.statsView = it }
    if (vm.statsView == "calendar") CalendarScreen(vm, openDay) else StatsView(vm)
}

@Composable
private fun StatsView(vm: AppViewModel) {
    val c = vm.couple ?: return
    var who by rememberSaveable { mutableStateOf("me") }
    var period by rememberSaveable { mutableIntStateOf(30) }
    val scoped = Stats.inPeriod(vm.entries, period)
    val pname = c.partner?.displayName ?: "Партнёр"

    H1("Статистика")
    val whoOpts = buildList {
        add("me" to "Я")
        if (c.partner != null) { add("partner" to pname); add("us" to "Мы") }
    }
    Segmented(who, whoOpts) { who = it }
    Segmented(period, listOf(7 to "7 дн", 30 to "30 дн", 90 to "90 дн", 0 to "Всё")) { period = it }

    if (who == "us" && c.partner != null) CoupleStats(scoped, vm.userId, c.partner.id, pname)
    else PersonStats(scoped.filter { it.userId == if (who == "me") vm.userId else c.partner?.id }, who == "me")
}

@Composable
private fun StatRow(label: String, value: String, fraction: Float?, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.width(110.dp), fontSize = 14.sp)
        if (fraction != null) Bar(fraction, color, Modifier.weight(1f)) else Box(Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun PersonStats(entries: List<Entry>, isMe: Boolean) {
    if (entries.size < 2) {
        EmptyText("Пока мало записей для статистики. Отмечай настроение несколько дней, и здесь появятся закономерности.")
        return
    }
    val avg = Stats.avg(entries.map { it.mood })!!
    val withDetails = entries.filter { it.details != null }
    GmCard {
        Row(Modifier.fillMaxWidth()) {
            listOf(Triple(Stats.r1(avg), "среднее", moodColor(avg)), Triple("${entries.size}", "записей", null),
                Triple("${entries.map { it.day }.toSet().size}", "дней", null)).forEach { (v, l, col) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(v, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = col ?: Color.Unspecified)
                    Muted(l, size = 13)
                }
            }
        }
    }
    val dist = Stats.distribution(entries)
    val max = dist.max().coerceAtLeast(1)
    GmCard {
        H2("Распределение")
        MOODS.forEachIndexed { i, m -> StatRow(m.label, "${dist[i]}", dist[i].toFloat() / max, m.color) }
    }
    val emo = Stats.topCounts(withDetails.map { it.details!!.emotions }, 8)
    if (emo.isNotEmpty()) GmCard {
        H2("Частые эмоции")
        Flow { emo.forEach { (e, n) -> Tag("$e · $n", LocalExtra.current.accentSoft) } }
    }
    val tags = Stats.tagImpact(withDetails).take(8)
    GmCard {
        H2("Что влияет на настроение")
        if (tags.isEmpty()) Muted("Отмечай теги в записях. Когда у тега наберётся хотя бы 3 дня, здесь будет видно, как он связан с настроением${if (isMe) "" else " партнёра"}.")
        tags.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("#${t.tag}", Modifier.weight(1f), fontSize = 14.sp)
                Text((if (t.diff > 0) "+" else "") + Stats.r1(t.diff), fontWeight = FontWeight.ExtraBold,
                    color = if (t.diff >= 0) Color(0xFF2E9C6A) else Color(0xFFD2544B))
                Muted("${Stats.r1(t.with)} vs ${Stats.r1(t.without)} · ${t.n} дн", size = 12)
            }
        }
        if (tags.isNotEmpty()) Muted("Это связь, а не причина: просто так совпадало.", size = 13)
    }
    val sleep = Stats.sleepBuckets(withDetails).filter { it.n > 0 }
    if (sleep.isNotEmpty()) GmCard {
        H2("Сон и настроение")
        sleep.forEach { b -> StatRow(b.label, Stats.r1(b.avg), (b.avg!! / 5).toFloat(), moodColor(b.avg)) }
    }
    val wd = Stats.weekdayPattern(entries)
    val ex = LocalExtra.current
    GmCard {
        H2("По дням недели")
        Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            wd.forEachIndexed { i, v ->
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(((v ?: 0.0) / 5).toFloat().coerceAtLeast(0.03f) * 0.85f)
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                        .background(v?.let(::moodColor) ?: ex.empty))
                    Muted(Dates.WEEKDAYS[i], size = 12)
                }
            }
        }
    }
}

@Composable
private fun CoupleStats(entries: List<Entry>, meId: String, partnerId: String, pname: String) {
    val mine = entries.filter { it.userId == meId }.map { it.mood }
    val theirs = entries.filter { it.userId == partnerId }.map { it.mood }
    if (mine.isEmpty() && theirs.isEmpty()) { EmptyText("Пока нет записей за этот период"); return }
    val s = Stats.couple(entries, meId, partnerId)
    GmCard {
        H2("Среднее настроение")
        val a = Stats.avg(mine); val b = Stats.avg(theirs)
        StatRow("Я", Stats.r1(a), ((a ?: 0.0) / 5).toFloat(), a?.let(::moodColor) ?: Color.Gray)
        StatRow(pname, Stats.r1(b), ((b ?: 0.0) / 5).toFloat(), b?.let(::moodColor) ?: Color.Gray)
    }
    GmCard {
        H2("Синхронность")
        val corr = s.correlation
        Text(when {
            corr == null -> "Нужно хотя бы 7 общих дней с записями у обоих"
            corr > 0.5 -> "Ваши настроения сильно связаны: когда одному хорошо, обычно и второму 💞"
            corr > 0.2 -> "Настроения заметно связаны"
            corr > -0.2 -> "Настроения почти независимы: у каждого свой ритм"
            else -> "Интересно: когда одному хуже, другому часто лучше. Может, вы поддерживаете друг друга по очереди"
        })
        if (corr != null) Muted("Коэффициент: ${Stats.r1(corr)} · общих дней: ${s.commonDays}", size = 13)
        Text("☀️ Хороших дней у обоих: ${s.bothGood}")
        Text("🌧 Тяжёлых дней у обоих: ${s.bothLow}")
        if (s.bothLow > 0) Muted("В такие дни особенно важно быть бережными друг к другу", size = 13)
    }
    GmCard {
        H2("Время вместе")
        if (s.me == null && s.partner == null) Muted("Отмечайте тег 💞 «Вместе весь день» или «Свидание», и здесь будет видно, как совместное время влияет на настроение каждого.")
        s.me?.let { Text("Я: вместе ${Stats.r1(it.together)}, порознь ${Stats.r1(it.apart)}") }
        s.partner?.let { Text("$pname: вместе ${Stats.r1(it.together)}, порознь ${Stats.r1(it.apart)}") }
        if (s.me != null || s.partner != null) Muted("«Вместе» — дни с тегами «Вместе весь день», «Свидание», «Поездка», «Близость» (${s.togetherDays} дн)", size = 12)
    }
}
