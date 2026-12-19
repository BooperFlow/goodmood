package dev.goodmood.data

import org.json.JSONArray
import org.json.JSONObject

data class Profile(
    val id: String,
    val name: String,
    val color: String,
    val coupleId: String?,
    val defaultVisibility: String,
    val shareLowAlerts: Boolean,
    val notifyPartnerLow: Boolean,
    val notifyReactions: Boolean,
    val notifyEntries: Boolean,
    val notifyAnswers: Boolean,
    val reminderTime: String?,
    val tz: String,
) {
    val displayName get() = name.ifBlank { "Партнёр" }
}

data class Couple(val id: String, val inviteCode: String?)

data class Details(
    val emotions: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val intensity: Int? = null,
    val sleepHours: Double? = null,
    val note: String? = null,
)

data class Reaction(val id: String, val entryId: String, val userId: String, val kind: String, val createdAt: String)

data class Entry(
    val id: String,
    val userId: String,
    val day: String,
    val createdAt: String,
    val mood: Int,
    val visibility: String,
    val details: Details? = null,
    val reactions: List<Reaction> = emptyList(),
)

data class Answer(val id: String, val userId: String, val day: String, val answer: String)

// ---------- JSON ----------

private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k)
private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { getString(it) }

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

fun JSONObject.toProfile() = Profile(
    id = getString("id"),
    name = optString("name"),
    color = optString("color", "#8B7CF6"),
    coupleId = str("couple_id"),
    defaultVisibility = optString("default_visibility", "shared"),
    shareLowAlerts = optBoolean("share_low_alerts", true),
    notifyPartnerLow = optBoolean("notify_partner_low", true),
    notifyReactions = optBoolean("notify_reactions", true),
    notifyEntries = optBoolean("notify_entries", false),
    notifyAnswers = optBoolean("notify_answers", true),
    reminderTime = str("reminder_time"),
    tz = optString("tz", "UTC"),
)

fun JSONObject.toCouple() = Couple(getString("id"), str("invite_code"))

fun JSONObject.toDetails() = Details(
    emotions = optJSONArray("emotions").strings(),
    tags = optJSONArray("tags").strings(),
    intensity = if (isNull("intensity")) null else optInt("intensity"),
    sleepHours = if (isNull("sleep_hours")) null else optDouble("sleep_hours"),
    note = str("note"),
)

fun JSONObject.toReaction() = Reaction(
    getString("id"), getString("entry_id"), getString("user_id"), getString("kind"), getString("created_at"),
)

fun JSONObject.toEntry(mood: Int) = Entry(
    id = getString("id"),
    userId = getString("user_id"),
    day = getString("day"),
    createdAt = getString("created_at"),
    mood = mood,
    visibility = getString("visibility"),
)

fun JSONObject.toAnswer(text: String) = Answer(getString("id"), getString("user_id"), getString("day"), text)

/** Детали в том же JSON-виде, что и в вебе: {emotions, tags, intensity, sleep_hours, note} */
fun Details.toJson(): JSONObject = JSONObject()
    .put("emotions", JSONArray(emotions))
    .put("tags", JSONArray(tags))
    .put("intensity", intensity ?: JSONObject.NULL)
    .put("sleep_hours", sleepHours ?: JSONObject.NULL)
    .put("note", note?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
