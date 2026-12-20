package dev.goodmood

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.goodmood.data.Answer
import dev.goodmood.data.CoupleState
import dev.goodmood.data.Details
import dev.goodmood.data.DiaryData
import dev.goodmood.data.Entry
import dev.goodmood.data.SleepSync
import dev.goodmood.update.UpdateInfo
import dev.goodmood.update.Updater
import dev.goodmood.work.SyncWorker
import dev.goodmood.widget.WidgetData
import dev.goodmood.ui.reactionEmoji
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.ZoneId

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val g = app as GoodMoodApp
    private val sb = g.supabase
    private val repo = g.repo

    val configured = sb.configured
    var signedIn by mutableStateOf(sb.session != null); private set
    var couple by mutableStateOf<CoupleState?>(null); private set
    var diary by mutableStateOf(DiaryData(emptyList(), emptyList())); private set
    var loading by mutableStateOf(true); private set
    var loadError by mutableStateOf<String?>(null); private set
    var update by mutableStateOf<UpdateInfo?>(null); private set
    var updateProgress by mutableStateOf<Float?>(null); private set
    var needsUnlock by mutableStateOf(false); private set
    var recoveryCode by mutableStateOf<String?>(null); private set
    private val uiPrefs = app.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
    var theme by mutableStateOf(uiPrefs.getString("theme", "system") ?: "system"); private set

    /** Что открыто в «Итогах»: calendar | stats */
    var statsView: String
        get() = statsViewState
        set(v) { statsViewState = v; uiPrefs.edit().putString("stats_view", v).apply() }
    private var statsViewState by mutableStateOf(uiPrefs.getString("stats_view", "calendar") ?: "calendar")

    fun setThemeMode(t: String) { theme = t; uiPrefs.edit().putString("theme", t).apply() }

    private val messages = Channel<String>(Channel.BUFFERED)
    val messageFlow = messages.receiveAsFlow()
    fun toast(text: String) { messages.trySend(text) }

    val userId get() = sb.userId.orEmpty()
    val username get() = repo.username()
    fun savedInvite(code: String?) = repo.savedInvite(code)
    val entries: List<Entry> get() = diary.entries
    val answers: List<Answer> get() = diary.answers
    val sleep: List<dev.goodmood.data.SleepReport> get() = diary.sleep

    private var knownIds: Set<String>? = null
    private var lastVersion: String? = null

    /** Обновить всё. silent — без индикатора загрузки (фоновый опрос). */
    fun refresh(silent: Boolean = false) {
        if (!signedIn) return
        viewModelScope.launch {
            if (!silent) loading = true
            try {
                // Экономно: сначала спрашиваем версию (несколько байт); если ничего не менялось — не качаем дневник
                val sentSleep = if (repo.keys != null) checkSleep() else false
                val version = repo.diaryVersion()
                if (silent && !sentSleep && version != null && version == lastVersion && couple != null) return@launch
                val c = repo.loadCouple()
                couple = c
                syncTimezone(c)
                if (repo.keys != null && !sentSleep) checkSleep()
                if (c.me.coupleId != null) {
                    val d = repo.loadDiary()
                    announceRemote(d, c)
                    diary = d
                }
                WidgetData.save(g, c, diary)
                WidgetData.updateAll(g)
                lastVersion = version
                loadError = null
            } catch (e: dev.goodmood.data.NeedsUnlockException) {
                needsUnlock = true
            } catch (e: Exception) {
                if (sb.session == null) signedIn = false
                else if (!silent) loadError = e.message
            } finally {
                loading = false
            }
        }
    }

    private var lastSleepCheck = 0L

    /** Сон из Health Connect: не чаще раза в 10 минут; true — отправлен новый отчёт */
    private suspend fun checkSleep(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastSleepCheck < 10 * 60 * 1000) return false
        lastSleepCheck = now
        return runCatching { SleepSync.run(g, repo) }.getOrNull() != null
    }

    private fun announceRemote(d: DiaryData, c: CoupleState) {
        val p = c.partner ?: return
        val ids = d.entries.map { it.id }.toSet() + d.entries.flatMap { e -> e.reactions.map { it.id } } +
            d.answers.map { it.id } + d.sleep.mapNotNull { it.id }
        val prev = knownIds
        knownIds = ids
        if (prev == null) return
        d.entries.filter { it.userId == p.id && it.id !in prev }.forEach { _ -> toast("${p.displayName}: новая запись") }
        d.entries.flatMap { it.reactions }.filter { it.userId == p.id && it.id !in prev }
            .forEach { toast("${p.displayName} ${reactionEmoji(it.kind)}") }
        d.sleep.filter { it.userId == p.id && it.id !in prev }
            .forEach { toast("${p.displayName} поспал(а) ${dev.goodmood.data.fmtMinutes(it.asleepMin)} 😴") }
    }

    private suspend fun syncTimezone(c: CoupleState) {
        val tz = ZoneId.systemDefault().id
        if (c.me.tz != tz) runCatching { repo.updateProfile(JSONObject().put("tz", tz)) }
    }

    private fun act(success: String? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                success?.let(::toast)
                refresh(silent = true)
            } catch (e: Exception) {
                toast(e.message ?: "Ошибка")
            }
        }
    }

    // ---------- Auth ----------

    // PBKDF2 на 600 000 итераций — считаем в фоне, чтобы не подвисал интерфейс
    private suspend fun <T> bg(block: suspend () -> T): T = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { block() }

    suspend fun signIn(username: String, password: String) {
        bg { repo.signIn(username, password) }
        onSignedIn()
    }

    suspend fun signUp(username: String, password: String, name: String) {
        bg { repo.signUp(username, password, name.trim()) }
        onSignedIn()
    }

    suspend fun unlock(password: String) {
        bg { repo.unlock(password) }
        needsUnlock = false
        refresh()
    }

    /** @return true, если восстановлены и записи «Только мне» */
    suspend fun recover(username: String, code: String, newPassword: String): Boolean {
        val full = bg { repo.recover(username, code, newPassword) }
        onSignedIn()
        return full
    }

    private fun onSignedIn() {
        needsUnlock = false
        signedIn = true
        knownIds = null
        SyncWorker.schedule(g)
        refresh()
    }

    fun signOut() {
        viewModelScope.launch {
            SyncWorker.cancel(g)
            sb.signOut()
            repo.signOutLocal()
            SleepSync.clear(g)
            dev.goodmood.data.SleepAnalysis.clear(g)
            lastVersion = null
            needsUnlock = false
            WidgetData.clear(g)
            WidgetData.updateAll(g)
            signedIn = false
            couple = null
            diary = DiaryData(emptyList(), emptyList())
        }
    }

    // ---------- Пара ----------

    fun createCouple() = act { repo.createCouple() }
    fun newInvite() = act { repo.newInvite() }
    fun joinCouple(code: String) = act("Вы теперь вместе 💞") { repo.joinCouple(code) }
    fun leaveCouple() = act("Ты вышел(ла) из пары") { repo.leaveCouple() }
    fun helpPartnerRecover() = act { recoveryCode = repo.helpPartnerRecover() }

    // ---------- Записи ----------

    fun saveEntry(id: String?, day: String, mood: Int, visibility: String, details: Details, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                repo.saveEntry(id, day, mood, visibility, details, couple?.me?.shareLowAlerts == true)
                toast(if (id != null) "Запись обновлена" else "Записано 🌿")
                onResult(true)
                refresh(silent = true)
            } catch (e: Exception) {
                toast(e.message ?: "Ошибка")
                onResult(false)
            }
        }
    }

    fun deleteEntry(id: String, onDone: () -> Unit) = act("Запись удалена") { repo.deleteEntry(id); onDone() }
    fun toggleReaction(entry: Entry, kind: String) = act { repo.toggleReaction(entry, kind) }
    fun saveAnswer(day: String, text: String, existingId: String?) = act { repo.saveAnswer(day, text, existingId) }
    suspend fun partnerAnswered(day: String) = runCatching { repo.partnerAnswered(day) }.getOrDefault(false)

    fun updateProfile(vararg pairs: Pair<String, Any?>) = act {
        val o = JSONObject()
        pairs.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        repo.updateProfile(o)
    }

    // ---------- Сон ----------

    fun setSleepSharing(on: Boolean) {
        SleepSync.setEnabled(g, on)
        if (on) sendSleepNow(quietIfEmpty = true)
    }

    fun sendSleepNow(quietIfEmpty: Boolean = false) = act {
        val r = SleepSync.sendNow(g, repo)
        when {
            r != null -> toast("Отчёт о сне отправлен: ${dev.goodmood.data.fmtMinutes(r.asleepMin)}")
            !quietIfEmpty -> toast("За эту ночь сна в Health Connect пока нет. Проверь, что приложение часов передаёт туда сон")
        }
    }

    var sleepImport by mutableStateOf<String?>(null); private set

    /** Загрузить ночи (из архива Samsung Health или истории Health Connect) */
    private fun importNights(read: suspend () -> List<dev.goodmood.data.SleepReport>) {
        if (sleepImport != null) return
        viewModelScope.launch {
            try {
                sleepImport = "Читаю данные…"
                val nights = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { read() }
                if (nights.isEmpty()) { toast("Ночей не нашлось"); return@launch }
                repo.saveSleepMany(nights) { sleepImport = "Загружаю… $it из ${nights.size}" }
                toast("Загружено ночей: ${nights.size} (с ${dev.goodmood.data.Dates.short(nights.first().day)} по ${dev.goodmood.data.Dates.short(nights.last().day)}) 😴")
                refresh(silent = true)
            } catch (e: Exception) {
                toast(e.message ?: "Не получилось загрузить")
            } finally {
                sleepImport = null
            }
        }
    }

    fun importHealthFile(uri: android.net.Uri) = importNights {
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { dev.goodmood.data.HealthImport.nightsFromFile(it) }
            ?: throw dev.goodmood.data.ApiException("Не получилось открыть файл")
    }

    fun importHealthConnect(days: Long) = importNights { dev.goodmood.data.HealthSleep.readNights(g, days) }

    // ---------- Обновления ----------

    fun checkUpdate(manual: Boolean = false) {
        viewModelScope.launch {
            val info = Updater.check()
            update = info
            if (manual && info == null) toast("У тебя последняя версия")
        }
    }

    fun shareBackup() = act {
        val text = dev.goodmood.data.Backup.make(repo)
        dev.goodmood.data.Backup.share(getApplication(), text)
    }

    fun restoreBackup(uri: android.net.Uri) = act {
        val r = dev.goodmood.data.Backup.restore(getApplication(), repo, uri)
        toast(if (r.entries + r.answers > 0) "Восстановлено: записей ${r.entries}, ответов ${r.answers}" else "Всё уже на месте, восстанавливать нечего")
    }

    fun dismissUpdate() { update = null }

    fun installUpdate() {
        val info = update ?: return
        val ctx = getApplication<Application>()
        if (!Updater.canInstall(ctx)) {
            toast("Разреши GoodMood устанавливать обновления и нажми ещё раз")
            Updater.openInstallPermission(ctx)
            return
        }
        viewModelScope.launch {
            try {
                updateProgress = 0f
                Updater.downloadAndInstall(ctx, info) { updateProgress = it }
            } catch (e: Exception) {
                toast(e.message ?: "Не удалось обновиться")
            } finally {
                updateProgress = null
            }
        }
    }
}
