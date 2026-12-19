package dev.goodmood.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.goodmood.AppViewModel
import dev.goodmood.data.Dates

@Composable
fun QuestionScreen(vm: AppViewModel) {
    val c = vm.couple ?: return
    val today = Dates.today()
    val mine = vm.answers.firstOrNull { it.userId == vm.userId && it.day == today }
    val theirs = c.partner?.let { p -> vm.answers.firstOrNull { it.userId == p.id && it.day == today } }
    var text by remember(mine?.id) { mutableStateOf(mine?.answer.orEmpty()) }
    var editing by remember(mine?.id) { mutableStateOf(mine == null) }
    var partnerDone by remember { mutableStateOf(false) }
    val pname = c.partner?.displayName ?: "Партнёр"

    LaunchedEffect(theirs, vm.answers.size) {
        if (c.partner != null && theirs == null) partnerDone = vm.partnerAnswered(today)
    }

    H1("Вопрос дня")
    GmCard {
        Text(Dates.question(today), fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
        if (editing) {
            OutlinedTextField(text, { text = it.take(2000) }, placeholder = { Text("Твой ответ…") }, minLines = 3,
                modifier = Modifier.fillMaxWidth())
            Button(onClick = { vm.saveAnswer(today, text.trim(), mine?.id); editing = false }, enabled = text.isNotBlank(),
                modifier = Modifier.fillMaxWidth()) { Text("Ответить") }
        } else {
            HorizontalDivider()
            Text("Я: ${mine?.answer ?: text}")
            TextButton({ editing = true }) { Text("изменить") }
        }
        if (c.partner != null) {
            HorizontalDivider()
            when {
                theirs != null -> Text("$pname: ${theirs.answer}")
                partnerDone -> Muted("🔒 $pname уже ответил(а). Ответь сам(а), чтобы увидеть ответ.")
                else -> Muted("$pname ещё не ответил(а)")
            }
        }
    }

    H2("Раньше")
    val days = vm.answers.map { it.day }.filter { it != today }.distinct().sortedDescending()
    if (days.isEmpty()) EmptyText("Здесь будут ваши прошлые ответы")
    days.forEach { d ->
        GmCard {
            Muted("${Dates.short(d)} · ${Dates.question(d)}")
            vm.answers.firstOrNull { it.day == d && it.userId == vm.userId }?.let { Text("Я: ${it.answer}") }
            c.partner?.let { p -> vm.answers.firstOrNull { it.day == d && it.userId == p.id } }?.let { Text("$pname: ${it.answer}") }
        }
    }
}
