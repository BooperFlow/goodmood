package dev.goodmood.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import dev.goodmood.AppViewModel
import dev.goodmood.data.SleepAnalysis
import kotlinx.coroutines.launch

/** «Разбор сна»: правила сразу, поверх — живой текст от Gemini Nano, если он есть на телефоне */
@Composable
fun SleepAnalysisCard(vm: AppViewModel) {
    val ctx = LocalContext.current
    val uid = vm.userId
    val facts = remember(vm.sleep, vm.entries) { SleepAnalysis.facts(vm.sleep, vm.entries, uid) } ?: return
    val rules = remember(facts) { SleepAnalysis.rules(facts) }
    val key = remember(facts) { SleepAnalysis.cacheKey(uid, facts) }
    var nanoText by remember(key) { mutableStateOf(SleepAnalysis.cached(ctx, key)) }
    var status by remember { mutableStateOf<SleepAnalysis.Nano?>(null) }
    var thinking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(key, retry) {
        status = SleepAnalysis.nanoStatus()
        if (nanoText == null && status == SleepAnalysis.Nano.Ready) {
            thinking = true
            SleepAnalysis.nano(facts, vm.couple?.me?.name?.ifBlank { null } ?: "я")?.let {
                nanoText = it; SleepAnalysis.store(ctx, key, it)
            }
            thinking = false
        }
    }

    GmCard {
        H2("Разбор сна ✨")
        nanoText?.let { Text(it) }
        if (thinking) {
            Muted("Gemini Nano думает…", size = 13)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (nanoText != null) Muted("Подробнее:", size = 13)
        rules.forEach { Text("• $it") }
        if (rules.isEmpty() && nanoText == null && !thinking) Muted("Пока мало данных. Через пару ночей здесь появится разбор.", size = 13)

        when (status) {
            SleepAnalysis.Nano.Ready -> Muted("✨ Текст пишет Gemini Nano прямо на телефоне, данные никуда не уходят.", size = 12)
            SleepAnalysis.Nano.Downloadable, SleepAnalysis.Nano.Downloading -> {
                Muted("Телефон умеет Gemini Nano: он напишет живой разбор и совет. Модель скачивается один раз (через Wi-Fi лучше).", size = 12)
                if (downloading || status == SleepAnalysis.Nano.Downloading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else OutlinedButton(onClick = {
                    downloading = true
                    scope.launch {
                        val ok = SleepAnalysis.downloadNano()
                        downloading = false
                        if (ok) retry++ else vm.toast("Не получилось скачать Gemini Nano. Попробуй позже по Wi-Fi")
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Включить Gemini Nano") }
            }
            SleepAnalysis.Nano.Unavailable -> Muted("Разбор по правилам. Gemini Nano на этом телефоне недоступен.", size = 12, )
            null -> {}
        }
        if (nanoText != null && !thinking) TextButton(onClick = { nanoText = null; retry++ }) {
            Text("Написать заново", fontStyle = FontStyle.Normal)
        }
    }
}
