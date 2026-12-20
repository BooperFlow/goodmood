package dev.goodmood

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.goodmood.ui.AuthScreen
import dev.goodmood.ui.SleepScreen
import dev.goodmood.ui.DaySheet
import dev.goodmood.ui.EntrySheet
import dev.goodmood.ui.FormArgs
import dev.goodmood.ui.GoodMoodTheme
import dev.goodmood.ui.LocalExtra
import dev.goodmood.ui.Muted
import dev.goodmood.ui.NotConfiguredScreen
import dev.goodmood.ui.PairingScreen
import dev.goodmood.ui.QuestionScreen
import dev.goodmood.ui.SettingsScreen
import dev.goodmood.ui.StatsScreen
import dev.goodmood.ui.TodayScreen
import dev.goodmood.ui.UnlockScreen
import kotlinx.coroutines.delay

enum class Tab(val icon: String, val label: String) {
    Today("☀️", "Сегодня"), Sleep("😴", "Сон"), Question("💬", "Вопрос"), Stats("📊", "Итоги"), Settings("⚙️", "Ещё")
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val pendingIntent = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingIntent.value = intent
        setContent {
            val dark = when (vm.theme) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (dark) androidx.activity.SystemBarStyle.dark(t) else androidx.activity.SystemBarStyle.light(t, t)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            GoodMoodTheme(vm.theme) { Root(vm, pendingIntent) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingIntent.value = intent
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val EXTRA_MOOD = "mood"
        const val EXTRA_PARTNER_HISTORY = "partner_history"
        const val EXTRA_OPEN_FORM = "open_form"
    }
}

@Composable
private fun Root(vm: AppViewModel, pendingIntent: androidx.compose.runtime.MutableState<Intent?>) {
    when {
        !vm.configured -> NotConfiguredScreen()
        !vm.signedIn -> AuthScreen(vm)
        vm.needsUnlock -> UnlockScreen(vm)
        else -> SignedIn(vm, pendingIntent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignedIn(vm: AppViewModel, pendingIntent: androidx.compose.runtime.MutableState<Intent?>) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    var form by remember { mutableStateOf<FormArgs?>(null) }
    var day by remember { mutableStateOf<String?>(null) }
    var agreement by remember { mutableStateOf(false) }
    var partnerHistory by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }

    // Пока приложение на экране — обновляем данные каждые 30 секунд
    LaunchedEffect(Unit) {
        vm.refresh()
        vm.checkUpdate()
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refresh(silent = true)
                delay(30_000)
            }
        }
    }
    LaunchedEffect(Unit) { vm.messageFlow.collect { snack.showSnackbar(it) } }

    // Открытие из виджета/уведомления: нужная вкладка или форма с настроением
    LaunchedEffect(pendingIntent.value, vm.couple?.me?.coupleId) {
        val i = pendingIntent.value ?: return@LaunchedEffect
        if (vm.couple?.me?.coupleId == null) return@LaunchedEffect
        i.getStringExtra(MainActivity.EXTRA_TAB)?.let { t ->
            // Календарь теперь внутри «Итогов» (виджет «Месяц» открывает его)
            if (t == "Calendar") { vm.statsView = "calendar"; tab = Tab.Stats }
            else Tab.entries.firstOrNull { it.name == t }?.let { tab = it }
        }
        i.getIntExtra(MainActivity.EXTRA_MOOD, 0).takeIf { it in 1..5 }?.let { form = FormArgs(day = dev.goodmood.data.Dates.today(), mood = it) }
        if (i.getBooleanExtra(MainActivity.EXTRA_OPEN_FORM, false)) form = FormArgs(day = dev.goodmood.data.Dates.today())
        if (i.getBooleanExtra(MainActivity.EXTRA_PARTNER_HISTORY, false)) { tab = Tab.Today; partnerHistory = true }
        pendingIntent.value = null
    }

    val c = vm.couple
    LaunchedEffect(c?.couple?.id, c?.partner?.id) {
        val id = c?.couple?.id
        if (id != null && c.partner != null && !prefs.getBoolean("agreed-$id", false)) agreement = true
    }

    if (c == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (vm.loadError != null) Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("Не удалось загрузить: ${vm.loadError}", color = MaterialTheme.colorScheme.error)
                Button(onClick = { vm.refresh() }) { Text("Повторить") }
                TextButton(onClick = vm::signOut) { Text("Выйти") }
            } else Text("🌤️", fontSize = 56.sp)
        }
        return
    }
    if (c.me.coupleId == null) { PairingScreen(vm); return }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = { Text(t.icon, fontSize = 20.sp) },
                        label = { Text(t.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = LocalExtra.current.accentSoft),
                    )
                }
            }
        },
    ) { pad ->
        PullToRefreshBox(isRefreshing = false, onRefresh = { vm.refresh() }, modifier = Modifier.padding(pad)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (tab) {
                    Tab.Today -> TodayScreen(vm, { form = it }, { tab = it })
                    Tab.Sleep -> SleepScreen(vm)
                    Tab.Question -> QuestionScreen(vm)
                    Tab.Stats -> StatsScreen(vm) { day = it }
                    Tab.Settings -> SettingsScreen(vm) { agreement = true }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    day?.let { d -> DaySheet(vm, d, openForm = { form = it }, onClose = { day = null }) }
    if (partnerHistory) dev.goodmood.ui.PartnerHistorySheet(vm, openForm = { form = it }) { partnerHistory = false }
    form?.let { f -> EntrySheet(vm, f) { form = null } }

    if (agreement) AlertDialog(
        onDismissRequest = {},
        title = { Text("Наши договорённости") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Дневник работает, только когда в нём можно быть честными. Поэтому мы договариваемся:")
                Text("1. Не используем записи как аргумент в споре.")
                Text("2. Никакого давления: не отметил(а) настроение — ничего страшного.")
                Text("3. Не сравниваем, кому хуже.")
                Text("4. Уважаем приватность: «Только мне» — это нормально.")
                Text("5. Реагируем бережно: лучше обнять, чем расспрашивать.")
            }
        },
        confirmButton = {
            TextButton({
                c.couple?.id?.let { prefs.edit().putBoolean("agreed-$it", true).apply() }
                agreement = false
            }) { Text("Договорились 🤝") }
        },
    )

    vm.update?.let { u ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Вышло обновление") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(u.name.ifBlank { "Новая версия GoodMood" })
                    if (u.notes.isNotBlank()) Muted(u.notes.take(500))
                    vm.updateProgress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                }
            },
            confirmButton = { TextButton(onClick = vm::installUpdate, enabled = vm.updateProgress == null) { Text("Обновить") } },
            dismissButton = { TextButton(onClick = vm::dismissUpdate) { Text("Позже") } },
        )
    }
}
