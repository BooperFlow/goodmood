package dev.goodmood.data

import org.json.JSONObject

data class CoupleState(val me: Profile, val partner: Profile?, val couple: Couple?)

data class DiaryData(val entries: List<Entry>, val answers: List<Answer>)

/** Высокоуровневые операции над теми же таблицами, что и веб-версия. */
class Repo(val sb: Supabase) {

    suspend fun loadCouple(): CoupleState {
        val uid = sb.userId ?: throw ApiException("Нужно войти", 401)
        val profiles = sb.select("profiles").objects().map { it.toProfile() } // RLS: я и партнёр
        val me = profiles.firstOrNull { it.id == uid } ?: throw ApiException("Профиль не найден")
        val partner = profiles.firstOrNull { it.id != uid && it.coupleId != null && it.coupleId == me.coupleId }
        val couple = if (me.coupleId != null) sb.select("couples").objects().firstOrNull()?.toCouple() else null
        return CoupleState(me, partner, couple)
    }

    suspend fun loadDiary(): DiaryData {
        val entries = sb.select("entries", mapOf("order" to "id")).objects().map { it.toEntry() }
        val details = sb.select("entry_details", mapOf("order" to "entry_id")).objects()
            .associate { it.getString("entry_id") to it.toDetails() }
        val reactions = sb.select("reactions", mapOf("order" to "id")).objects().map { it.toReaction() }
            .groupBy { it.entryId }
        val answers = sb.select("daily_answers", mapOf("order" to "id")).objects().map { it.toAnswer() }
        val merged = entries.map { it.copy(details = details[it.id], reactions = reactions[it.id].orEmpty()) }
            .sortedWith(compareBy({ it.day }, { it.createdAt }))
        return DiaryData(merged, answers)
    }

    suspend fun saveEntry(id: String?, day: String, mood: Int, visibility: String, details: Details) {
        val row = JSONObject().put("day", day).put("mood", mood).put("visibility", visibility)
        val entryId = if (id != null) {
            sb.update("entries", mapOf("id" to "eq.$id"), row); id
        } else {
            sb.insert("entries", row).getJSONObject(0).getString("id")
        }
        sb.insert("entry_details", details.toJson(entryId), upsertOn = "entry_id")
    }

    suspend fun deleteEntry(id: String) = sb.delete("entries", mapOf("id" to "eq.$id"))

    suspend fun toggleReaction(entry: Entry, kind: String) {
        val uid = sb.userId ?: return
        val mine = entry.reactions.firstOrNull { it.userId == uid && it.kind == kind }
        if (mine != null) sb.delete("reactions", mapOf("id" to "eq.${mine.id}"))
        else sb.insert("reactions", JSONObject().put("entry_id", entry.id).put("kind", kind))
    }

    suspend fun saveAnswer(day: String, text: String, existingId: String?) {
        if (existingId != null) sb.update("daily_answers", mapOf("id" to "eq.$existingId"), JSONObject().put("answer", text))
        else sb.insert("daily_answers", JSONObject().put("day", day).put("answer", text))
    }

    suspend fun partnerAnswered(day: String): Boolean =
        sb.rpc("partner_answered", JSONObject().put("d", day)).trim() == "true"

    suspend fun updateProfile(patch: JSONObject) {
        val uid = sb.userId ?: return
        sb.update("profiles", mapOf("id" to "eq.$uid"), patch)
    }

    suspend fun createCouple() { sb.rpc("create_couple") }
    suspend fun joinCouple(code: String) { sb.rpc("join_couple", JSONObject().put("code", code)) }
    suspend fun leaveCouple() { sb.rpc("leave_couple") }
}
