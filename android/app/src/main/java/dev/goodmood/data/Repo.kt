package dev.goodmood.data

import android.content.Context
import dev.goodmood.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

data class CoupleState(val me: Profile, val partner: Profile?, val couple: Couple?)

data class DiaryData(
    val entries: List<Entry>, val answers: List<Answer>, val failed: Int = 0,
    val sleep: List<SleepReport> = emptyList(),
)

/**
 * Высокоуровневые операции над теми же таблицами, что и веб-версия.
 * Всё личное шифруется/расшифровывается здесь, на устройстве.
 */
class Repo(context: Context, val sb: Supabase) {
    val vault = KeyVault(context)
    val cache = SyncCache(context, sb)
    private val invites = context.getSharedPreferences("invites", Context.MODE_PRIVATE)

    @Volatile
    var keys: KeyRing? = null
        private set
    private var escrowChecked = false

    /** Крошечная «версия дневника»: меняется при любой правке. null — функции нет (старая база) */
    suspend fun diaryVersion(): String? = runCatching { sb.rpc("diary_version").trim() }.getOrNull()

    private val domain get() = BuildConfig.LOGIN_DOMAIN

    // ---------- Вход ----------

    suspend fun signIn(username: String, password: String) {
        Crypto.usernameError(username)?.let { throw ApiException(it) }
        val d = Crypto.deriveFromPassword(username, password)
        sb.signIn(Crypto.usernameToEmail(username, domain), d.authPassword)
        vault.saveMaster(sb.userId!!, d.masterRaw)
    }

    suspend fun signUp(username: String, password: String, name: String) {
        Crypto.usernameError(username)?.let { throw ApiException(it) }
        val d = Crypto.deriveFromPassword(username, password)
        if (!sb.signUp(Crypto.usernameToEmail(username, domain), d.authPassword, name)) {
            throw ApiException("В Supabase включено подтверждение email. Выключи: Authentication → Providers → Email → Confirm email")
        }
        vault.saveMaster(sb.userId!!, d.masterRaw)
    }

    suspend fun unlock(password: String) {
        val uid = sb.userId ?: throw ApiException("Нужно войти", 401)
        val d = Crypto.deriveFromPassword(username(), password)
        val me = sb.select("profiles", mapOf("id" to "eq.$uid")).objects().first()
        val wrapped = me.optStringOrNull("wrapped_personal_key")
        if (wrapped != null && runCatching { Crypto.openBytes(d.masterRaw, wrapped) }.isFailure) throw ApiException("Неверный пароль")
        vault.saveMaster(uid, d.masterRaw)
    }

    fun username(): String = Crypto.emailToUsername(sb.session?.email.orEmpty())

    fun signOutLocal() {
        vault.clear()
        cache.clear()
        keys = null
        escrowChecked = false
        invites.edit().clear().apply()
    }

    // ---------- Ключи ----------

    private suspend fun loadKeys(me: JSONObject): KeyRing {
        val uid = me.getString("id")
        val master = vault.loadMaster(uid) ?: throw NeedsUnlockException()
        val personal = me.optStringOrNull("wrapped_personal_key")?.let {
            runCatching { Crypto.openBytes(master, it) }.getOrElse { vault.clear(); throw NeedsUnlockException() }
        } ?: Crypto.randomBytes().also {
            sb.update("profiles", mapOf("id" to "eq.$uid"), JSONObject().put("wrapped_personal_key", Crypto.seal(master, it)))
        }
        val couple = me.optStringOrNull("wrapped_couple_key")?.let { Crypto.openBytes(master, it) }
        if (couple != null && !escrowChecked) {
            if (sb.select("key_escrow", mapOf("user_id" to "eq.$uid")).length() == 0) {
                sb.insert("key_escrow", JSONObject().put("blob", Crypto.sealEscrow(couple, personal)), upsertOn = "user_id")
            }
            escrowChecked = true
        }
        val archive = me.optStringOrNull("wrapped_key_archive")?.let { enc ->
            runCatching {
                val arr = JSONArray(Crypto.openText(master, enc))
                (0 until arr.length()).map { java.util.Base64.getDecoder().decode(arr.getString(it)) }
            }.getOrNull()
        }.orEmpty()
        return KeyRing(master, personal, couple, archive)
    }

    suspend fun loadCouple(): CoupleState {
        val uid = sb.userId ?: throw ApiException("Нужно войти", 401)
        val rows = sb.select("profiles").objects() // RLS: я и партнёр
        val meRow = rows.firstOrNull { it.getString("id") == uid } ?: throw ApiException("Профиль не найден")
        keys = loadKeys(meRow)
        val profiles = rows.map { it.toProfile() }
        val me = profiles.first { it.id == uid }
        val partner = profiles.firstOrNull { it.id != uid && it.coupleId != null && it.coupleId == me.coupleId }
        val couple = if (me.coupleId != null) sb.select("couples").objects().firstOrNull()?.toCouple() else null
        scope = "${me.coupleId}:${partner?.id.orEmpty()}"
        return CoupleState(me, partner, couple)
    }

    private fun tryOpen(keys: List<ByteArray?>, sealed: String): String? {
        for (k in keys) if (k != null) runCatching { return Crypto.openText(k, sealed) }
        return null
    }

    private var scope: String = ""
    fun currentScope() = scope

    suspend fun loadDiary(): DiaryData {
        val k = keys ?: throw NeedsUnlockException()
        val uid = sb.userId ?: throw ApiException("Нужно войти", 401)
        var failed = 0
        val raw = cache.sync(uid, scope)
        val rawEntries = raw.entries
        val vis = rawEntries.associate { it.getString("id") to (it.getString("user_id") to it.getString("visibility")) }
        val entries = rawEntries.mapNotNull { o ->
            val mine = o.getString("user_id") == uid
            val keyList = when {
                o.getString("visibility") == "private" -> listOf(k.personal)
                mine -> k.coupleKeys
                else -> listOf(k.couple)
            }
            val mood = tryOpen(keyList, o.getString("mood_enc"))?.toIntOrNull()
            if (mood == null || mood !in 1..5) { failed++; null } else o.toEntry(mood)
        }
        val details = raw.details.mapNotNull { o ->
            val id = o.getString("entry_id")
            val (owner, visibility) = vis[id] ?: return@mapNotNull null
            val keyList = if (visibility == "shared") (if (owner == uid) k.coupleKeys else listOf(k.couple)) else listOf(k.personal)
            tryOpen(keyList, o.getString("data_enc"))?.let { txt -> runCatching { id to JSONObject(txt).toDetails() }.getOrNull() }
        }.toMap()
        val reactions = raw.reactions.map { it.toReaction() }.groupBy { it.entryId }
        val answers = raw.answers.mapNotNull { o ->
            val keyList = if (o.getString("user_id") == uid) k.coupleKeys else listOf(k.couple)
            tryOpen(keyList, o.getString("answer_enc"))?.let { o.toAnswer(it) }
        }
        val sleep = raw.sleep.mapNotNull(::openSleep)
        val merged = entries.map { it.copy(details = details[it.id], reactions = reactions[it.id].orEmpty()) }
            .sortedWith(compareBy({ it.day }, { it.createdAt }))
        return DiaryData(merged, answers, failed, sleep)
    }

    // ---------- Записи ----------

    suspend fun saveEntry(id: String?, day: String, mood: Int, visibility: String, details: Details, shareLow: Boolean) {
        val k = keys ?: throw NeedsUnlockException()
        if (visibility != "private" && k.couple == null) throw ApiException("Нет ключа пары")
        val moodKey = if (visibility == "private") k.personal else k.couple!!
        val detailsKey = if (visibility == "shared") k.couple!! else k.personal
        val row = JSONObject().put("day", day).put("visibility", visibility)
            .put("mood_enc", Crypto.seal(moodKey, mood.toString()))
            .put("low_alert", shareLow && mood <= 2 && visibility != "private")
        val entryId = if (id != null) {
            sb.update("entries", mapOf("id" to "eq.$id"), row); id
        } else {
            sb.insert("entries", row).getJSONObject(0).getString("id")
        }
        sb.insert(
            "entry_details",
            JSONObject().put("entry_id", entryId).put("data_enc", Crypto.seal(detailsKey, details.toJson().toString())),
            upsertOn = "entry_id",
        )
    }

    suspend fun deleteEntry(id: String) = sb.delete("entries", mapOf("id" to "eq.$id"))

    suspend fun toggleReaction(entry: Entry, kind: String) {
        val uid = sb.userId ?: return
        val mine = entry.reactions.firstOrNull { it.userId == uid && it.kind == kind }
        if (mine != null) sb.delete("reactions", mapOf("id" to "eq.${mine.id}"))
        else sb.insert("reactions", JSONObject().put("entry_id", entry.id).put("kind", kind))
    }

    suspend fun saveAnswer(day: String, text: String, existingId: String?) {
        val enc = Crypto.seal(keys?.couple ?: throw ApiException("Нет ключа пары"), text)
        if (existingId != null) sb.update("daily_answers", mapOf("id" to "eq.$existingId"), JSONObject().put("answer_enc", enc))
        else sb.insert("daily_answers", JSONObject().put("day", day).put("answer_enc", enc))
    }

    // ---------- Сон ----------

    /** Отчёт о сне шифруется ключом пары (виден партнёру); без пары — личным ключом */
    suspend fun saveSleep(r: SleepReport) {
        val k = keys ?: throw NeedsUnlockException()
        val enc = Crypto.seal(k.couple ?: k.personal, r.toJson().toString())
        sb.insert("sleep_reports", JSONObject().put("day", r.day).put("data_enc", enc), upsertOn = "user_id,day")
    }

    /** Импорт многих ночей разом (архив Samsung Health, история Health Connect) */
    suspend fun saveSleepMany(list: List<SleepReport>, onProgress: (Int) -> Unit = {}) {
        val k = keys ?: throw NeedsUnlockException()
        val uid = sb.userId ?: throw ApiException("Нужно войти", 401)
        val key = k.couple ?: k.personal
        var done = 0
        for (chunk in list.chunked(200)) {
            sb.upsertMany("sleep_reports", chunk.map {
                JSONObject().put("user_id", uid).put("day", it.day).put("data_enc", Crypto.seal(key, it.toJson().toString()))
            }, "user_id,day")
            done += chunk.size
            onProgress(done)
        }
    }

    fun openSleep(o: JSONObject): SleepReport? {
        val k = keys ?: return null
        val uid = sb.userId
        val keyList = if (o.getString("user_id") == uid) k.coupleKeys + listOf(k.personal) else listOf(k.couple)
        val txt = tryOpen(keyList, o.getString("data_enc")) ?: return null
        return runCatching { SleepReport.fromJson(JSONObject(txt), o.getString("id"), o.getString("user_id"), o.getString("day")) }.getOrNull()
    }

    suspend fun partnerAnswered(day: String): Boolean =
        sb.rpc("partner_answered", JSONObject().put("d", day)).trim() == "true"

    suspend fun updateProfile(patch: JSONObject) {
        val uid = sb.userId ?: return
        sb.update("profiles", mapOf("id" to "eq.$uid"), patch)
    }

    // ---------- Пара ----------

    fun savedInvite(code: String?): String? = code?.let { invites.getString(it, null) }

    private fun rememberInvite(code: String, secret: String) =
        invites.edit().clear().putString(code, Crypto.formatInvite(code, secret)).apply()

    private fun unquote(s: String) = s.trim().removeSurrounding("\"")

    suspend fun createCouple() {
        val k = keys ?: throw NeedsUnlockException()
        val coupleRaw = Crypto.randomBytes()
        val inv = Crypto.makeInvite(coupleRaw)
        val code = unquote(sb.rpc("create_couple", JSONObject()
            .put("invite_key_enc", inv.inviteKeyEnc).put("wrapped_key", Crypto.seal(k.master, coupleRaw))))
        rememberInvite(code, inv.secret)
    }

    suspend fun newInvite() {
        val couple = keys?.couple ?: throw ApiException("Нет ключа пары")
        val inv = Crypto.makeInvite(couple)
        val code = unquote(sb.rpc("set_invite", JSONObject().put("invite_key_enc", inv.inviteKeyEnc)))
        rememberInvite(code, inv.secret)
    }

    suspend fun joinCouple(text: String) {
        val k = keys ?: throw NeedsUnlockException()
        val (code, secret) = Crypto.parseInvite(text)
            ?: throw ApiException("Код должен состоять из 22 символов, например ABC234-ABCD-EFGH-JKLM-NPQR")
        val enc = sb.rpc("peek_invite", JSONObject().put("code", code)).trim()
        if (enc == "null" || enc.isBlank()) throw ApiException("Код не найден или уже использован")
        val coupleRaw = runCatching { Crypto.openInvite(secret, unquote(enc)) }.getOrElse { throw ApiException("Неверный код приглашения") }
        sb.rpc("join_couple", JSONObject().put("code", code).put("wrapped_key", Crypto.seal(k.master, coupleRaw)))
    }

    suspend fun leaveCouple() {
        val k = keys ?: throw NeedsUnlockException()
        k.couple?.let { current ->
            val list = (k.archive + listOf(current)).takeLast(20).map { java.util.Base64.getEncoder().encodeToString(it) }
            updateProfile(JSONObject().put("wrapped_key_archive", Crypto.seal(k.master, JSONArray(list).toString())))
        }
        sb.rpc("leave_couple")
    }

    // ---------- Восстановление через партнёра ----------

    suspend fun helpPartnerRecover(): String {
        val couple = keys?.couple ?: throw ApiException("Нет ключа пары")
        val r = Crypto.makeRecovery(couple)
        sb.rpc("start_partner_recovery", JSONObject().put("token_hash", r.tokenHash).put("payload_enc", r.payload))
        return r.code
    }

    /** @return true, если восстановлены и записи «Только мне» */
    suspend fun recover(username: String, code: String, newPassword: String): Boolean {
        Crypto.usernameError(username)?.let { throw ApiException(it) }
        val token = Crypto.recoveryToken(code) ?: throw ApiException("Код восстановления — 16 символов, например ABCD-EFGH-JKLM-NPQR")
        val d = Crypto.deriveFromPassword(username, newPassword)
        val email = Crypto.usernameToEmail(username, domain)
        val res = JSONObject(sb.rpcPublic("recover_account", JSONObject()
            .put("login_email", email).put("auth_token", token).put("new_password", d.authPassword)))
        val coupleRaw = Crypto.openRecoveryPayload(code, res.getString("payload"))
        sb.signIn(email, d.authPassword)
        val escrow = res.optStringOrNull("escrow")
        val personal = escrow?.let { Crypto.openEscrow(coupleRaw, it) }
        updateProfile(JSONObject().put("wrapped_personal_key", personal?.let { Crypto.seal(d.masterRaw, it) } ?: JSONObject.NULL))
        sb.rpc("rewrap_couple_key", JSONObject().put("wrapped_key", Crypto.seal(d.masterRaw, coupleRaw)))
        vault.saveMaster(sb.userId!!, d.masterRaw)
        return personal != null
    }
}

fun JSONObject.optStringOrNull(k: String): String? = if (!has(k) || isNull(k)) null else optString(k)
