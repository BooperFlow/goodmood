package dev.goodmood.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.goodmood.AppViewModel
import dev.goodmood.data.Dates

/** История партнёра по дням: смешанный цвет дня и все его записи */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartnerHistorySheet(vm: AppViewModel, openForm: (FormArgs) -> Unit, onClose: () -> Unit) {
    val c = vm.couple ?: return
    val p = c.partner
    val ex = LocalExtra.current
    val days = p?.let { partner ->
        vm.entries.filter { it.userId == partner.id }.groupBy { it.day }.toSortedMap(compareByDescending { it })
    }.orEmpty()

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                p?.let { PersonDot(it.color, 12) }
                H2("История: ${p?.displayName ?: "партнёр"}")
            }
            Muted("Цвет дня — смесь всех настроений за день. Записи «Только мне» сюда не попадают.", size = 12)
            if (days.isEmpty()) EmptyText("Пока нет записей")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                items(days.entries.toList(), key = { it.key }) { (day, list) ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(blendMoods(list.map { it.mood }) ?: ex.empty))
                            Column {
                                Text(Dates.long(day), fontWeight = FontWeight.SemiBold)
                                Muted(if (list.size == 1) moodOf(list[0].mood.toDouble()).label.lowercase() else "смесь из ${list.size}", size = 12)
                            }
                        }
                        list.sortedBy { it.createdAt }.forEach { e ->
                            EntryCard(e, vm.userId, c.me, p, onEdit = { openForm(FormArgs(entry = it)) }, onReact = vm::toggleReaction)
                        }
                    }
                }
                item { Text("", fontSize = 8.sp) }
            }
        }
    }
}
