package dev.goodmood.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.goodmood.AppViewModel
import dev.goodmood.data.Dates
import dev.goodmood.data.SleepStats
import dev.goodmood.data.Stats
import dev.goodmood.data.fmtMinutes

/** Вкладка «Сон»: прошлая ночь, статистика «сон и настроение», загрузка данных */
@Composable
fun SleepScreen(vm: AppViewModel) {
    val c = vm.couple ?: return
    var who by rememberSaveable { mutableStateOf("me") }
    val uid = if (who == "me") vm.userId else c.partner?.id ?: vm.userId
    val pname = c.partner?.displayName ?: "Партнёр"
    val st = SleepStats.compute(vm.sleep, vm.entries, uid)

    H1("Сон")
    LastNight(vm)
    if (c.partner != null) Segmented(who, listOf("me" to "Я", "partner" to pname)) { who = it }

    if (who == "me") SleepAnalysisCard(vm)

    if (st.count == 0) EmptyText(
        if (who == "me") "Данных о сне пока нет. Загрузи архив Samsung Health: «Ещё» → «Данные о сне»."
        else "$pname пока не делился(ась) сном."
    ) else SleepStatsView(st)

}

@Composable
private fun LastNight(vm: AppViewModel) {
    val c = vm.couple ?: return
    val today = Dates.today()
    val yesterday = Dates.addDays(today, -1)
    fun last(u: String?) = u?.let { id -> vm.sleep.firstOrNull { it.userId == id && it.day == today } ?: vm.sleep.firstOrNull { it.userId == id && it.day == yesterday } }
    val mine = last(vm.userId)
    val theirs = last(c.partner?.id)
    if (mine == null && theirs == null) return
    GmCard {
        H2("Прошлая ночь")
        mine?.let { SleepRow("Я", c.me.color, it) }
        theirs?.let { SleepRow(c.partner!!.displayName, c.partner.color, it) }
    }
}

@Composable
private fun SleepStatsView(st: SleepStats.Result) {
    GmCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            Stat(st.avg7?.let { fmtMinutes(Math.round(it).toInt()) } ?: "—", "в среднем за 7 дн")
            Stat(SleepStats.fmtClock(st.bedtime), "отбой")
            Stat(SleepStats.fmtClock(st.wake), "подъём")
        }
    }

    GmCard {
        H2("Последние 2 недели")
        val max = maxOf(600, st.last14.maxOf { it.min ?: 0 })
        val ex = LocalExtra.current
        Row(Modifier.fillMaxWidth().height(130.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            st.last14.forEach { n ->
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f, fill = true).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        val f = (n.min ?: 0).toFloat() / max
                        Box(Modifier.fillMaxWidth().fillMaxHeight(f.coerceIn(0.015f, 1f))
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                            .background(if (n.min == null) ex.empty else n.mood?.let { moodColor(it) } ?: ex.muted))
                    }
                    Text(n.day.takeLast(2).trimStart('0'), fontSize = 11.sp, color = ex.muted)
                }
            }
        }
        Muted("Высота — сколько спал(а), цвет — настроение в тот день. Серый — настроение не отмечено.", size = 12)
    }

    GmCard {
        H2("Сон и настроение")
        val buckets = st.buckets.filter { it.n > 0 }
        if (buckets.isEmpty()) Muted("Отмечай настроение днём: когда наберётся несколько ночей с отметками, здесь будет видно, как сон влияет на настроение.", size = 13)
        buckets.forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(b.label, Modifier.width(110.dp), fontSize = 14.sp)
                Bar((b.avg!! / 5).toFloat(), moodColor(b.avg), Modifier.weight(1f))
                Text("${Stats.r1(b.avg)} · ${b.n}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        insights(st).forEach { Text(it) }
        if (buckets.isNotEmpty()) Muted("Ночей с отметками настроения: ${st.paired} из ${st.count}. Это связь, а не причина.", size = 12)
    }
}

private fun insights(st: SleepStats.Result): List<String> = buildList {
    if (st.shortN >= 2 && st.enoughN >= 2) {
        val diff = st.enoughAvg!! - st.shortAvg!!
        add(when {
            diff >= 0.3 -> "После ночей меньше 7 ч настроение в среднем на ${Stats.r1(diff)} ниже (${Stats.r1(st.shortAvg)} против ${Stats.r1(st.enoughAvg)})."
            diff <= -0.3 -> "Интересно: после коротких ночей настроение даже выше на ${Stats.r1(-diff)}."
            else -> "Длина сна пока почти не влияет на настроение."
        })
    }
    st.best?.let { add("Лучшее настроение — после сна ${it.label} (${Stats.r1(it.avg)} из 5).") }
    if (st.deepLow != null && st.deepHigh != null && st.deepHigh - st.deepLow >= 0.3)
        add("Когда глубокого сна больше обычного, настроение выше на ${Stats.r1(st.deepHigh - st.deepLow)}.")
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Muted(label, size = 12)
    }
}

@Composable
fun SamsungImportCard(vm: AppViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importHealthFile) }
    GmCard {
        H2("Данные о сне 😴")
        Muted("Загрузи выгрузку из приложения часов — сон появится во вкладке «Сон» вместе со статистикой.", size = 13)
        Text("Samsung Health", fontWeight = FontWeight.SemiBold)
        Muted("1. Samsung Health → ☰ или ⋮ → Настройки → Скачать персональные данные.\n" +
            "2. Мои файлы → Загрузки → папка «Samsung Health»: долгое нажатие → ⋮ → Сжать (ZIP).", size = 13)
        Text("Zepp Life", fontWeight = FontWeight.SemiBold)
        Muted("1. Zepp Life → Профиль → Настройки → Аккаунт → Экспорт данных, отметь «Сон».\n" +
            "2. Скачай архив. Если он под паролем — распакуй (пароль покажет Zepp Life) и выбери файл SLEEP_….csv из папки SLEEP.", size = 13)
        val busy = vm.sleepImport
        if (busy != null) {
            Muted(busy, size = 13)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else Button(onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream",
            "text/csv", "text/comma-separated-values", "text/plain")) },
            modifier = Modifier.fillMaxWidth()) { Text("Выбрать ZIP или CSV") }
        Muted("Архив читается на телефоне, на сервер уходят только зашифрованные отчёты о сне. Повторная загрузка ничего не задвоит.", size = 12)
    }
}
