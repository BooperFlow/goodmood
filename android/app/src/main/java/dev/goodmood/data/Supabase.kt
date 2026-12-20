package dev.goodmood.data

import android.content.Context
import dev.goodmood.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ApiException(message: String, val code: Int = 0) : Exception(message)

data class Session(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long, // секунды
    val userId: String,
    val email: String,
)

/**
 * Минимальный клиент Supabase поверх REST (Auth + PostgREST).
 * Ключ anon — публичный по задумке: всё защищено правилами RLS в базе.
 * Сессия хранится в приватных настройках приложения (недоступны другим приложениям,
 * исключены из бэкапов — см. AndroidManifest).
 */
class Supabase(context: Context) {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val key = BuildConfig.SUPABASE_KEY
    val configured = baseUrl.startsWith("https://") && key.isNotBlank()

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private val refreshLock = Mutex()
    private val json = "application/json; charset=utf-8".toMediaType()

    @Volatile
    var session: Session? = loadSession()
        private set

    val userId: String? get() = session?.userId

    private fun loadSession(): Session? {
        val access = prefs.getString("access", null) ?: return null
        return Session(
            access,
            prefs.getString("refresh", "")!!,
            prefs.getLong("expires", 0),
            prefs.getString("uid", "")!!,
            prefs.getString("email", "")!!,
        )
    }

    private fun saveSession(s: Session?) {
        session = s
        prefs.edit().apply {
            if (s == null) clear() else {
                putString("access", s.accessToken)
                putString("refresh", s.refreshToken)
                putLong("expires", s.expiresAt)
                putString("uid", s.userId)
                putString("email", s.email)
            }
        }.apply()
    }

    private fun parseSession(o: JSONObject): Session {
        val user = o.getJSONObject("user")
        val expiresAt = o.optLong("expires_at", 0).takeIf { it > 0 }
            ?: (System.currentTimeMillis() / 1000 + o.optLong("expires_in", 3600))
        return Session(
            o.getString("access_token"),
            o.getString("refresh_token"),
            expiresAt,
            user.getString("id"),
            user.optString("email"),
        )
    }

    // ---------- Низкий уровень ----------

    private suspend fun execute(req: Request): String = withContext(Dispatchers.IO) {
        val resp = try {
            http.newCall(req).execute()
        } catch (e: java.io.IOException) {
            throw ApiException(if (e is java.net.SocketTimeoutException) "Сервер не отвечает. Проверь интернет и что проект Supabase не на паузе" else "Нет связи с сервером. Проверь интернет")
        }
        resp.use {
            val body = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw ApiException(errorMessage(body, it.code), it.code)
            body
        }
    }

    private fun errorMessage(body: String, code: Int): String {
        val raw = runCatching {
            val o = JSONObject(body)
            o.optString("msg").ifBlank { o.optString("error_description") }
                .ifBlank { o.optString("message") }.ifBlank { o.optString("error") }
        }.getOrNull().orEmpty().ifBlank { "Ошибка сервера ($code)" }
        val confirm = "В Supabase включено подтверждение почты. Выключи: Authentication → Sign In / Providers → Email → Confirm email → Save"
        return when {
            listOf("sending confirmation", "confirmation email", "not authorized", "Email not confirmed").any { raw.contains(it, true) } -> confirm
            raw.contains("email rate limit", true) -> "$confirm (а пока Supabase временно ограничил регистрации — подожди час)"
            raw.contains("does not exist", true) || raw.contains("Could not find", true) || raw.contains("schema cache", true) ->
                "База данных устарела: выполни в Supabase supabase/reset.sql, затем supabase/schema.sql"
            raw.contains("Signups not allowed", true) -> "Регистрация выключена в Supabase"
            raw.contains("Invalid login credentials", true) -> "Неверный логин или пароль"
            raw.contains("already registered", true) || raw.contains("already exists", true) -> "Такой логин уже занят"
            raw.contains("Password should be", true) -> "Пароль слишком короткий (минимум 6 символов)"
            raw.contains("rate limit", true) -> "Слишком много попыток, подожди немного"
            else -> raw
        }
    }

    private fun base(path: String) = Request.Builder()
        .url("$baseUrl$path")
        .header("apikey", key)

    private suspend fun authed(build: (Request.Builder) -> Request.Builder): String {
        val token = freshToken()
        return try {
            execute(build(Request.Builder().header("apikey", key).header("Authorization", "Bearer $token")).build())
        } catch (e: ApiException) {
            if (e.code == 401) {
                val newToken = refresh(force = true)
                execute(build(Request.Builder().header("apikey", key).header("Authorization", "Bearer $newToken")).build())
            } else throw e
        }
    }

    private suspend fun freshToken(): String {
        val s = session ?: throw ApiException("Нужно войти", 401)
        return if (s.expiresAt - System.currentTimeMillis() / 1000 < 60) refresh(force = false) else s.accessToken
    }

    private suspend fun refresh(force: Boolean): String = refreshLock.withLock {
        val s = session ?: throw ApiException("Нужно войти", 401)
        if (!force && s.expiresAt - System.currentTimeMillis() / 1000 >= 60) return s.accessToken
        val body = JSONObject().put("refresh_token", s.refreshToken).toString()
        try {
            val res = execute(base("/auth/v1/token?grant_type=refresh_token").post(body.toRequestBody(json)).build())
            val ns = parseSession(JSONObject(res))
            saveSession(ns)
            ns.accessToken
        } catch (e: ApiException) {
            if (e.code in 400..499) saveSession(null) // сессия отозвана — нужно войти заново
            throw e
        }
    }

    // ---------- Auth ----------

    suspend fun signIn(email: String, password: String) {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val res = execute(base("/auth/v1/token?grant_type=password").post(body.toRequestBody(json)).build())
        saveSession(parseSession(JSONObject(res)))
    }

    /** @return true, если сразу вошли; false — нужно подтвердить email */
    suspend fun signUp(email: String, password: String, name: String): Boolean {
        val body = JSONObject().put("email", email).put("password", password)
            .put("data", JSONObject().put("name", name)).toString()
        val res = JSONObject(execute(base("/auth/v1/signup").post(body.toRequestBody(json)).build()))
        return if (res.has("access_token")) {
            saveSession(parseSession(res)); true
        } else false
    }

    suspend fun signOut() {
        runCatching { authed { it.url("$baseUrl/auth/v1/logout").post("{}".toRequestBody(json)) } }
        saveSession(null)
    }

    // ---------- REST ----------

    private fun restUrl(table: String, query: Map<String, String>) =
        "$baseUrl/rest/v1/$table".toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()

    suspend fun select(table: String, query: Map<String, String> = emptyMap()): JSONArray {
        val out = JSONArray()
        var from = 0
        val page = 1000
        while (true) {
            val res = authed {
                it.url(restUrl(table, mapOf("select" to "*") + query)).get()
                    .header("Range-Unit", "items").header("Range", "$from-${from + page - 1}")
            }
            val arr = JSONArray(res)
            for (i in 0 until arr.length()) out.put(arr.get(i))
            if (arr.length() < page) break
            from += page
        }
        return out
    }

    suspend fun insert(table: String, row: JSONObject, upsertOn: String? = null): JSONArray {
        val q = if (upsertOn != null) mapOf("on_conflict" to upsertOn) else emptyMap()
        val prefer = if (upsertOn != null) "return=representation,resolution=merge-duplicates" else "return=representation"
        return JSONArray(authed {
            it.url(restUrl(table, q)).post(row.toString().toRequestBody(json)).header("Prefer", prefer)
        })
    }

    /** Вставить или обновить много строк (по ключу onConflict) */
    suspend fun upsertMany(table: String, rows: List<JSONObject>, onConflict: String) {
        for (chunk in rows.chunked(200)) {
            if (chunk.isEmpty()) continue
            authed {
                it.url(restUrl(table, mapOf("on_conflict" to onConflict)))
                    .post(JSONArray(chunk).toString().toRequestBody(json))
                    .header("Prefer", "return=minimal,resolution=merge-duplicates")
            }
        }
    }

    /** Вставить строки, пропуская уже существующие. @return сколько реально вставлено */
    suspend fun insertIgnoringDuplicates(table: String, rows: List<JSONObject>, onConflict: String): Int {
        var n = 0
        for (chunk in rows.chunked(500)) {
            if (chunk.isEmpty()) continue
            val res = authed {
                it.url(restUrl(table, mapOf("on_conflict" to onConflict, "select" to onConflict.substringBefore(','))))
                    .post(JSONArray(chunk).toString().toRequestBody(json))
                    .header("Prefer", "return=representation,resolution=ignore-duplicates")
            }
            n += JSONArray(res).length()
        }
        return n
    }

    suspend fun update(table: String, filter: Map<String, String>, patch: JSONObject) {
        authed { it.url(restUrl(table, filter)).patch(patch.toString().toRequestBody(json)).header("Prefer", "return=minimal") }
    }

    suspend fun delete(table: String, filter: Map<String, String>) {
        authed { it.url(restUrl(table, filter)).delete() }
    }

    /** Вызов функции без входа (восстановление доступа) */
    suspend fun rpcPublic(fn: String, args: JSONObject): String =
        execute(base("/rest/v1/rpc/$fn").header("Authorization", "Bearer $key").post(args.toString().toRequestBody(json)).build())

    suspend fun rpc(fn: String, args: JSONObject = JSONObject()): String =
        authed { it.url("$baseUrl/rest/v1/rpc/$fn").post(args.toString().toRequestBody(json)) }
}
