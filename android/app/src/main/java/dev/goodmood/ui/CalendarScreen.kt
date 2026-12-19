package dev.goodmood.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.goodmood.AppViewModel
import dev.goodmood.data.Dates
import dev.goodmood.data.Stats
import java.time.LocalDate
import java.time.YearMonth

/** Цвета клетки: (я, партнёр) — смесь всех настроений за день. null — нет записи. */
fun cellColors(moods: Map<String, List<Int>>?, meId: String, partnerId: String?, who: String): Pair<Color?, Color?> {
    val a = moods?.get(meId)?.let(::blendMoods)
    val b = partnerId?.let { moods?.get(it) }?.let(::blendMoods)
    return when (who) {
        "me" -> a to a
        "partner" -> b to b
        else -> if (partnerId == null) a to a else a to b
    }
}

/** Клетка, разделённая по диагонали: левый верх — я, правый низ — партнёр */
@Composable
fun SplitCell(colors: Pair<Color?, Color?>, empty: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val (a, b) = colors
        drawRect(a ?: empty)
        if (b != a) {
            val p = Path().apply {
                moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
            }
            drawPath(p, b ?: empty)
        }
    }
}

@Composable
fun CalendarScreen(vm: AppViewModel, openDay: (String) -> Unit) {
    val c = vm.couple ?: return
    val ex = LocalExtra.current
    var ym by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var view by rememberSaveable { mutableStateOf("month") }
    var who by rememberSaveable { mutableStateOf("both") }
    val avgs = remember(vm.entries) { vm.entries.groupBy { it.day }.mapValues { (_, l) -> l.groupBy { it.userId }.mapValues { (_, es) -> es.map { it.mood } } } }
    val month = YearMonth.parse(ym)
    val today = LocalDate.now()
    val pid = c.partner?.id

    Row(verticalAlignment = Alignment.CenterVertically) {
        H1("Календарь")
        Spacer(Modifier.weight(1f))
        Box(Modifier.width(170.dp)) { Segmented(view, listOf("month" to "Месяц", "year" to "Год")) { view = it } }
    }
    if (c.partner != null) Segmented(who, listOf("both" to "Оба", "me" to "Я", "partner" to c.partner.displayName)) { who = it }

    if (view == "month") GmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ ym = month.minusMonths(1).toString() }) { Text("‹", fontSize = 22.sp) }
            H2("${Dates.MONTHS[month.monthValue - 1]} ${month.year}", Modifier.weight(1f).padding(top = 8.dp))
            TextButton({ ym = month.plusMonths(1).toString() }) { Text("›", fontSize = 22.sp) }
        }
        Row(Modifier.fillMaxWidth()) {
            Dates.WEEKDAYS.forEach { Muted(it, Modifier.weight(1f), size = 12, center = true) }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        val cells = List(offset) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (i in 0 until 7) {
                    val day = week.getOrNull(i)
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (day != null) {
                            val s = day.toString()
                            val future = day.isAfter(today)
                            Box(
                                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                                    .let { if (day == today) it.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else it }
                                    .alpha(if (future) 0.35f else 1f)
                                    .clickable(enabled = !future) { openDay(s) },
                            ) {
                                SplitCell(cellColors(avgs[s], vm.userId, pid, who), ex.empty, Modifier.fillMaxSize())
                                Text("${day.dayOfMonth}", Modifier.padding(5.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    color = if (avgs[s] != null) Color(0xFF2A2630) else ex.muted)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.padding(top = 1.dp))
        }
    } else GmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ ym = month.minusYears(1).toString() }) { Text("‹", fontSize = 22.sp) }
            H2("${month.year}", Modifier.weight(1f).padding(top = 8.dp))
            TextButton({ ym = month.plusYears(1).toString() }) { Text("›", fontSize = 22.sp) }
        }
        for (m in 1..12) {
            val ymm = YearMonth.of(month.year, m)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Muted(Dates.MONTHS_SHORT[m - 1], Modifier.width(30.dp), size = 11)
                for (d in 1..31) {
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (d <= ymm.lengthOfMonth()) {
                            val day = ymm.atDay(d)
                            val s = day.toString()
                            SplitCell(
                                cellColors(avgs[s], vm.userId, pid, who), ex.empty,
                                Modifier.fillMaxSize().clip(RoundedCornerShape(2.dp)).alpha(if (day.isAfter(today)) 0.35f else 1f)
                                    .clickable(enabled = !day.isAfter(today)) { openDay(s) },
                            )
                        }
                    }
                }
            }
        }
    }

    GmCard {
        Flow {
            MOODS.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.width(12.dp).aspectRatio(1f).clip(RoundedCornerShape(4.dp))) {
                        SplitCell(m.color to m.color, m.color, Modifier.fillMaxSize())
                    }
                    Text(m.label, fontSize = 13.sp)
                }
            }
        }
        if (c.partner != null && who == "both") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(14.dp).aspectRatio(1f).clip(RoundedCornerShape(4.dp))) {
                SplitCell(MOODS[4].color to MOODS[0].color, ex.empty, Modifier.fillMaxSize())
            }
            Muted("Левый верх — ты, правый низ — ${c.partner.displayName}", size = 13)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaySheet(vm: AppViewModel, day: String, openForm: (FormArgs) -> Unit, onClose: () -> Unit) {
    val c = vm.couple ?: return
    val list = vm.entries.filter { it.day == day }.sortedBy { it.createdAt }
    val mine = vm.answers.firstOrNull { it.day == day && it.userId == vm.userId }
    val theirs = c.partner?.let { p -> vm.answers.firstOrNull { it.day == day && it.userId == p.id } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.navigationBarsPadding()) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                H2(Dates.long(day))
                if (list.isEmpty()) EmptyText("В этот день записей нет")
                list.forEach { EntryItem(vm, it, openForm) }
                if (mine != null || theirs != null) GmCard {
                    Muted("Вопрос дня: ${Dates.question(day)}")
                    mine?.let { Text("Я: ${it.answer}") }
                    theirs?.let { Text("${c.partner.displayName}: ${it.answer}") }
                }
            }
            Button(onClick = { openForm(FormArgs(day = day)) }, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("+ Запись за этот день")
            }
        }
    }
}
