package dev.goodmood.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.goodmood.AppViewModel
import dev.goodmood.data.HealthSleep
import dev.goodmood.data.SleepSync

/** Настройки отчёта о сне: подключение Health Connect, куда пишут Mi Fitness, Samsung Health и др. */
@Composable
fun SleepSettings(vm: AppViewModel) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf(HealthSleep.status(ctx)) }
    var granted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var enabled by remember { mutableStateOf(SleepSync.enabled(ctx)) }
    var notifyPartner by remember { mutableStateOf(SleepSync.notifyPartner(ctx)) }
    var tick by remember { mutableIntStateOf(0) }

    // Перепроверяем после возврата из Health Connect / Play
    LifecycleResumeEffect(Unit) { status = HealthSleep.status(ctx); tick++; onPauseOrDispose { } }
    LaunchedEffect(tick, status) { granted = HealthSleep.granted(ctx) }

    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { res ->
        granted = res
        if (HealthSleep.READ_SLEEP in res) { enabled = true; vm.setSleepSharing(true) }
        else vm.toast("Без доступа ко сну отчёт не получится. Можно разрешить позже в Health Connect")
    }
    val canRead = HealthSleep.READ_SLEEP in granted
    val background = HealthSleep.READ_BACKGROUND in granted

    GmCard {
        H2("Каждое утро сам (Health Connect)")
        Muted("GoodMood берёт прошлую ночь из Health Connect и отправляет отчёт партнёру: сколько спал(а), " +
            "когда лёг(легла) и встал(а), фазы сна. Отчёт шифруется так же, как записи.", size = 13)
        when {
            status == HealthSleep.Status.Unsupported ->
                Muted("На этом телефоне Health Connect недоступен.", size = 13)
            status == HealthSleep.Status.NeedsInstall -> {
                Muted("Нужно приложение Health Connect от Google (на Android 14+ оно встроено в систему).", size = 13)
                Button(onClick = { runCatching { ctx.startActivity(HealthSleep.installIntent()) } }, modifier = Modifier.fillMaxWidth()) {
                    Text("Установить Health Connect")
                }
            }
            !canRead || !enabled -> {
                Button(onClick = {
                    if (canRead) { enabled = true; vm.setSleepSharing(true) } else launcher.launch(HealthSleep.PERMISSIONS)
                }, modifier = Modifier.fillMaxWidth()) { Text("Подключить сон") }
                Muted("Сначала включи передачу сна в Health Connect в приложении часов:\n" +
                    "• Mi Fitness: Профиль → Health Connect → включить, разрешить «Сон»\n" +
                    "• Zepp Life: Профиль → Добавить аккаунты → Health Connect, если такой пункт есть (иначе загружай выгрузку выше)\n" +
                    "• Samsung Health: Настройки → Health Connect → разрешить «Сон»", size = 12)
            }
            else -> {
                Muted(if (background) "✓ Подключено. Отчёт уходит сам, даже если приложение закрыто."
                else "✓ Подключено. Отчёт уходит, когда открываешь приложение. Чтобы он уходил сам, разреши чтение в фоне.", size = 13)
                if (!background) OutlinedButton(onClick = { launcher.launch(HealthSleep.PERMISSIONS) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Разрешить в фоне")
                }
                OutlinedButton(onClick = { vm.sendSleepNow() }, modifier = Modifier.fillMaxWidth()) { Text("Отправить сон за эту ночь") }
                val history = HealthSleep.READ_HISTORY in granted
                OutlinedButton(onClick = { vm.importHealthConnect(if (history) 365 else 30) }, enabled = vm.sleepImport == null,
                    modifier = Modifier.fillMaxWidth()) { Text(if (history) "Загрузить историю за год" else "Загрузить историю за 30 дней") }
                TextButton(onClick = { enabled = false; vm.setSleepSharing(false) }) { Text("Не отправлять мой сон") }
            }
        }
        ToggleRow("Уведомлять, когда партнёр проснулся", "Придёт вместе с его/её отчётом о сне", notifyPartner) {
            notifyPartner = it; SleepSync.setNotifyPartner(ctx, it)
        }
        if (status == HealthSleep.Status.Ready) TextButton(onClick = { runCatching { ctx.startActivity(HealthSleep.settingsIntent()) } }) {
            Text("Открыть Health Connect")
        }
    }
}
