package dev.goodmood.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.goodmood.AppViewModel
import dev.goodmood.BuildConfig
import dev.goodmood.widget.MonthWidgetReceiver
import dev.goodmood.widget.QuestionWidgetReceiver
import dev.goodmood.widget.QuickMoodWidgetReceiver
import dev.goodmood.widget.TodayWidgetReceiver

@Composable
internal fun ToggleRow(label: String, hint: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            hint?.let { Muted(it, size = 12) }
        }
        Switch(checked, onChange)
    }
}

private data class WidgetKind(val title: String, val hint: String, val receiver: Class<*>)

private val WIDGETS = listOf(
    WidgetKind("⚡ Быстрая запись", "Пять кружков: нажал — настроение записано", QuickMoodWidgetReceiver::class.java),
    WidgetKind("💞 Мы сегодня", "Два кружка: нажми на свой — отметить, на партнёра — его история", TodayWidgetReceiver::class.java),
    WidgetKind("📅 Месяц", "Мини-календарь с цветами", MonthWidgetReceiver::class.java),
    WidgetKind("💬 Вопрос дня", "Вопрос и кто уже ответил", QuestionWidgetReceiver::class.java),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, showAgreement: () -> Unit) {
    val c = vm.couple ?: return
    val me = c.me
    val ctx = LocalContext.current
    var name by remember(me.name) { mutableStateOf(me.name) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmRecovery by remember { mutableStateOf(false) }
    var granted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restoreBackup) }

    H1("Настройки")

    GmCard {
        H2("Профиль")
        OutlinedTextField(
            name, { name = it.take(40) }, label = { Text("Имя") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && name.trim() != me.name) vm.updateProfile("name" to name.trim()) },
        )
        Text("Мой цвет", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PROFILE_COLORS.forEach { hex ->
                Box(
                    Modifier.size(34.dp).clip(CircleShape)
                        .let { if (me.color.equals(hex, true)) it.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else it }
                        .clickable { vm.updateProfile("color" to hex) },
                ) { PersonDot(hex, 34) }
            }
        }
        Text("Видимость новых записей", fontWeight = FontWeight.SemiBold)
        Segmented(me.defaultVisibility, VISIBILITY.map { it.k to "${it.icon} ${it.label}" }) { vm.updateProfile("default_visibility" to it) }
        Muted("Логин: ${vm.username}", size = 13)
    }

    GmCard {
        H2("Оформление")
        Segmented(vm.theme, listOf("system" to "Как в системе", "light" to "☀️ Светлая", "dark" to "🌙 Тёмная")) { vm.setThemeMode(it) }
    }

    GmCard {
        H2("Виджеты")
        Muted("Добавь на домашний экран. Или долгое нажатие на экране → Виджеты → GoodMood.", size = 13)
        val awm = AppWidgetManager.getInstance(ctx)
        WIDGETS.forEach { w ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(w.title, fontWeight = FontWeight.SemiBold)
                    Muted(w.hint, size = 12)
                }
                OutlinedButton(onClick = {
                    if (awm.isRequestPinAppWidgetSupported) awm.requestPinAppWidget(ComponentName(ctx, w.receiver), null, null)
                    else vm.toast("Лаунчер не умеет добавлять виджеты из приложения. Добавь вручную")
                }) { Text("Добавить") }
            }
        }
    }

    GmCard {
        H2("Уведомления")
        if (!granted) OutlinedButton(onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth()) {
            Text("Разрешить уведомления")
        }
        Muted("Приложение проверяет новое примерно раз в 15 минут, без сторонних сервисов.", size = 12)
        ToggleRow("Сообщать партнёру, когда мне тяжело", "Если ставишь «Плохо» или «Очень плохо» (кроме «Только мне»)", me.shareLowAlerts) {
            vm.updateProfile("share_low_alerts" to it)
        }
        ToggleRow("Когда партнёру тяжело", checked = me.notifyPartnerLow) { vm.updateProfile("notify_partner_low" to it) }
        ToggleRow("Реакции на мои записи", checked = me.notifyReactions) { vm.updateProfile("notify_reactions" to it) }
        ToggleRow("Любая новая запись партнёра", checked = me.notifyEntries) { vm.updateProfile("notify_entries" to it) }
        ToggleRow("Партнёр ответил на вопрос дня", checked = me.notifyAnswers) { vm.updateProfile("notify_answers" to it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Напоминание", fontSize = 15.sp)
                Muted("Придёт, только если в этот день ещё нет записи", size = 12)
            }
            TextButton({ pickTime = true }) { Text(me.reminderTime ?: "Выкл") }
            if (me.reminderTime != null) TextButton({ vm.updateProfile("reminder_time" to null) }) { Text("✕") }
        }
    }

    GmCard {
        H2("Пара")
        if (c.partner != null) {
            Text("Вы с ${c.partner.displayName} ведёте дневник вместе 💞")
            val rc = vm.recoveryCode
            if (rc != null) {
                Text("Код восстановления для ${c.partner.displayName}, действует 30 минут:")
                Text(rc, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                Muted("Продиктуй его лично или по телефону. Партнёр вводит его на экране входа → «Забыл пароль».", size = 12)
            } else OutlinedButton(onClick = { confirmRecovery = true }, modifier = Modifier.fillMaxWidth()) {
                Text("🛟 Помочь партнёру восстановить доступ")
            }
        } else InviteBox(vm)
        OutlinedButton(onClick = showAgreement, modifier = Modifier.fillMaxWidth()) { Text("Наши договорённости") }
        TextButton(onClick = { confirmLeave = true }) { Text("Выйти из пары", color = MaterialTheme.colorScheme.error) }
    }

    SamsungImportCard(vm)
    SleepSettings(vm)

    GmCard {
        H2("Резервная копия")
        Muted("Файл зашифрован — его можно хранить где угодно и отправлять партнёру. Если твои записи пропадут с сервера, открой свою копию или копию партнёра: твои записи вернутся.", size = 12)
        OutlinedButton(onClick = vm::shareBackup, modifier = Modifier.fillMaxWidth()) { Text("Сохранить или отправить партнёру") }
        OutlinedButton(onClick = { restoreLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) },
            modifier = Modifier.fillMaxWidth()) { Text("Восстановить из копии") }
    }

    GmCard {
        H2("Мои данные")
        OutlinedButton(onClick = {
            val rows = listOf("day,time,mood,visibility,emotions,tags,intensity,sleep_hours,note") +
                vm.entries.filter { it.userId == vm.userId }.map { e ->
                    val d = e.details
                    listOf(e.day, e.createdAt, e.mood, e.visibility, d?.emotions?.joinToString("; "), d?.tags?.joinToString("; "),
                        d?.intensity, d?.sleepHours, d?.note).joinToString(",") { "\"${(it ?: "").toString().replace("\"", "\"\"")}\"" }
                }
            ctx.startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_TEXT, rows.joinToString("\n")), "Экспорт записей"))
        }, modifier = Modifier.fillMaxWidth()) { Text("Экспорт CSV") }
        Muted("Выгружаются только твои записи.", size = 12)
    }

    GmCard {
        H2("Приложение")
        Text("Версия ${BuildConfig.VERSION_NAME}")
        if (BuildConfig.AUTO_UPDATE) OutlinedButton(onClick = { vm.checkUpdate(manual = true) }, modifier = Modifier.fillMaxWidth()) {
            Text("Проверить обновления")
        } else Muted("Отладочная сборка: автообновление выключено", size = 12)
    }

    GmCard {
        H2("Безопасность")
        Muted("🔐 Настроение, эмоции, заметки и ответы шифруются на телефоне. Сервер видит только зашифрованные данные и даты записей.", size = 13)
    }

    TextButton(onClick = vm::signOut, modifier = Modifier.fillMaxWidth()) { Text("Выйти из аккаунта") }

    if (pickTime) {
        val (h, m) = (me.reminderTime ?: "21:00").split(":").map { it.toInt() }
        val state = rememberTimePickerState(h, m, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text("Время напоминания") },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton({
                    vm.updateProfile("reminder_time" to "%02d:%02d".format(state.hour, state.minute))
                    pickTime = false
                }) { Text("Готово") }
            },
            dismissButton = { TextButton({ pickTime = false }) { Text("Отмена") } },
        )
    }

    if (confirmRecovery) AlertDialog(
        onDismissRequest = { confirmRecovery = false },
        title = { Text("Создать код восстановления?") },
        text = { Text("Делай это, только если ${c.partner?.displayName ?: "партнёр"} сам(а) попросил(а): лично или по телефону.") },
        confirmButton = { TextButton({ confirmRecovery = false; vm.helpPartnerRecover() }) { Text("Создать") } },
        dismissButton = { TextButton({ confirmRecovery = false }) { Text("Отмена") } },
    )

    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("Выйти из пары?") },
        text = { Text("Вы перестанете видеть записи друг друга. Твои записи останутся у тебя.") },
        confirmButton = { TextButton({ confirmLeave = false; vm.leaveCouple() }) { Text("Выйти", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmLeave = false }) { Text("Отмена") } },
    )
}
