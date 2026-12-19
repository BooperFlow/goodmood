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

    private val messages = Channel<String>(Channel.BUFFERED)
    val messageFlow = messages.receiveAsFlow()
    fun toast(text: String) { messages.trySend(text) }

    val userId get() = sb.userId.orEmpty()
    val email get() = sb.session?.email.orEmpty()
    val entries: List<Entry> get() = diary.entries
    val answers: List<Answer> get() = diary.answers

    private var knownIds: Set<String>? = null

    /** Обновить всё. silent — без индикатора загрузки (фоновый опрос). */
    fun refresh(silent: Boolean = false) {
        if (!signedIn) return
        viewModelScope.launch {
            if (!silent) loading = true
            try {
                val c = repo.loadCouple()
                couple = c
                syncTimezone(c)
                if (c.me.coupleId != null) {
                    val d = repo.loadDiary()
                    announceRemote(d, c)
                    diary = d
                }
                WidgetData.save(g, c, diary)
                WidgetData.updateAll(g)
                loadError = null
            } catch (e: Exception) {
                if (sb.session == null) signedIn = false
                else if (!silent) loadError = e.message
            } finally {
                loading = false
            }
        }
    }

    private fun announceRemote(d: DiaryData, c: CoupleState) {
        val p = c.partner ?: return
        val ids = d.entries.map { it.id }.toSet() + d.entries.flatMap { e -> e.reactions.map { it.id } } +
            d.answers.map { it.id }
        val prev = knownIds
        knownIds = ids
        if (prev == null) return
        d.entries.filter { it.userId == p.id && it.id !in prev }.forEach { _ -> toast("${p.displayName}: новая запись") }
        d.entries.flatMap { it.reactions }.filter { it.userId == p.id && it.id !in prev }
            .forEach { toast("${p.displayName} ${reactionEmoji(it.kind)}") }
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

    suspend fun signIn(email: String, password: String) {
        sb.signIn(email.trim(), password)
        onSignedIn()
    }

    suspend fun signUp(email: String, password: String, name: String): Boolean {
        val ok = sb.signUp(email.trim(), password, name.trim())
        if (ok) onSignedIn()
        return ok
    }

    suspend fun resetPassword(email: String) = sb.resetPassword(email.trim())

    private fun onSignedIn() {
        signedIn = true
        knownIds = null
        SyncWorker.schedule(g)
        refresh()
    }

    fun signOut() {
        viewModelScope.launch {
            SyncWorker.cancel(g)
            sb.signOut()
            WidgetData.clear(g)
            WidgetData.updateAll(g)
            signedIn = false
            couple = null
            diary = DiaryData(emptyList(), emptyList())
        }
    }

    // ---------- Пара ----------

    fun createCouple() = act { repo.createCouple() }
    fun joinCouple(code: String) = act("Вы теперь вместе 💞") { repo.joinCouple(code.trim().uppercase()) }
    fun leaveCouple() = act("Ты вышел(ла) из пары") { repo.leaveCouple() }

    // ---------- Записи ----------

    fun saveEntry(id: String?, day: String, mood: Int, visibility: String, details: Details, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                repo.saveEntry(id, day, mood, visibility, details)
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

    // ---------- Обновления ----------

    fun checkUpdate(manual: Boolean = false) {
        viewModelScope.launch {
            val info = Updater.check()
            update = info
            if (manual && info == null) toast("У тебя последняя версия")
        }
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
