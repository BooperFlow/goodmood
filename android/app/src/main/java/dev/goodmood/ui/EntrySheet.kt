package dev.goodmood.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.goodmood.data.Details
import dev.goodmood.data.Entry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** full = сразу показать все разделы (теги, сон, заметку) — для окна из виджета */
data class FormArgs(val entry: Entry? = null, val day: String? = null, val mood: Int? = null, val full: Boolean = false)

private fun <T> List<T>.toggle(x: T) = if (x in this) this - x else this + x

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(vm: AppViewModel, args: FormArgs, onClose: () -> Unit) {
    val me = vm.couple?.me ?: return
    val e = args.entry
    val d = e?.details
    val ex = LocalExtra.current
    var day by remember { mutableStateOf(e?.day ?: args.day ?: Dates.today()) }
    var mood by remember { mutableStateOf(e?.mood ?: args.mood) }
    var emotions by remember { mutableStateOf(d?.emotions.orEmpty()) }
    var tags by remember { mutableStateOf(d?.tags.orEmpty()) }
    var intensity by remember { mutableStateOf(d?.intensity) }
    var sleep by remember { mutableStateOf(d?.sleepHours) }
    var note by remember { mutableStateOf(d?.note.orEmpty()) }
    var visibility by remember { mutableStateOf(e?.visibility ?: me.defaultVisibility) }
    var more by remember { mutableStateOf(e != null || args.full) }
    var customTag by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }

    val known = (TAGS + COUPLE_TAGS).toSet()
    val custom = (vm.entries.flatMap { it.details?.tags.orEmpty() } + tags).filter { it !in known }.distinct()

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                H2(if (e != null) "Изменить запись" else "Как ты сейчас?")
                MoodRow(mood) { mood = it }

                Text("Что чувствуешь?", fontWeight = FontWeight.SemiBold)
                Flow { EMOTIONS_PLEASANT.forEach { x -> GmChip(x, x in emotions, ex.warm, Color(0xFFE9735A)) { emotions = emotions.toggle(x) } } }
                Flow { EMOTIONS_UNPLEASANT.forEach { x -> GmChip(x, x in emotions, ex.cool, Color(0xFF6E7FB8)) { emotions = emotions.toggle(x) } } }

                Text("Кто видит запись", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VISIBILITY.forEach { v ->
                        val active = v.k == visibility
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) ex.accentSoft else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else ex.line),
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { visibility = v.k },
                        ) {
                            Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(v.icon, fontSize = 20.sp)
                                Text(v.label, fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
                Muted(VISIBILITY.first { it.k == visibility }.hint, size = 13)

                if (!more) {
                    OutlinedButton(onClick = { more = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Теги, сон, заметка") }
                } else {
                    Text("Что повлияло?", fontWeight = FontWeight.SemiBold)
                    Flow { TAGS.forEach { x -> GmChip("#$x", x in tags) { tags = tags.toggle(x) } } }
                    Flow {
                        COUPLE_TAGS.forEach { x -> GmChip("💞 $x", x in tags, ex.pink, Color(0xFFE8618C)) { tags = tags.toggle(x) } }
                        custom.forEach { x -> GmChip("#$x", x in tags) { tags = tags.toggle(x) } }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(customTag, { customTag = it.take(30) }, placeholder = { Text("Свой тег") },
                            singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedButton(enabled = customTag.isNotBlank(), onClick = {
                            val t = customTag.trim(); if (t !in tags) tags = tags + t; customTag = ""
                        }) { Text("Добавить") }
                    }

                    Text("Сила эмоций: " + (intensity?.let { "$it/10" } ?: "не указано"), fontWeight = FontWeight.SemiBold)
                    Slider(value = (intensity ?: 5).toFloat(), onValueChange = { intensity = it.toInt() }, valueRange = 1f..10f, steps = 8)

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Сон, часов", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { sleep = ((sleep ?: 7.5) - 0.5).coerceAtLeast(0.0) }) { Text("−") }
                        Text(sleep?.let(::fmtHours) ?: "—", fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { sleep = ((sleep ?: 7.0) + 0.5).coerceAtMost(24.0) }) { Text("+") }
                        if (sleep != null) TextButton({ sleep = null }) { Text("сброс") }
                    }

                    OutlinedTextField(note, { note = it.take(5000) }, label = { Text("Заметка") },
                        placeholder = { Text("Что произошло? Что повлияло на настроение?") },
                        minLines = 3, modifier = Modifier.fillMaxWidth())

                    OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) { Text("Дата: ${Dates.long(day)}") }
                }
                Spacer(Modifier.height(4.dp))
            }
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (e != null) TextButton(onClick = { confirmDelete = true }, enabled = !busy) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = {
                        busy = true
                        vm.saveEntry(e?.id, day, mood!!, visibility,
                            Details(emotions, tags, intensity, sleep, note.trim().ifBlank { null })) { ok -> if (ok) onClose() else busy = false }
                    },
                    enabled = mood != null && !busy,
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) "Сохраняю…" else "Сохранить") }
            }
        }
    }

    if (confirmDelete && e != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Удалить эту запись?") },
        confirmButton = { TextButton({ confirmDelete = false; vm.deleteEntry(e.id, onClose) }) { Text("Удалить") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Отмена") } },
    )

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let {
                        val picked = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        if (!picked.isAfter(LocalDate.now())) day = picked.toString()
                    }
                    pickDate = false
                }) { Text("Готово") }
            },
        ) { DatePicker(state) }
    }
}
