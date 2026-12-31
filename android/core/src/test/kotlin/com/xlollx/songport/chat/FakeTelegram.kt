package com.xlollx.songport.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest

/** Telegram's Bot API as far as Trackhop uses it, for one bot of a test's: its updates stay until they are confirmed, as there. */
class FakeTelegram(val token: String) {
    val updates = ArrayList<JsonObject>()
    /** The bodies of sendMessage, in order. */
    val sent = ArrayList<JsonObject>()
    /** The message and the emoji of each setMessageReaction. */
    val reactions = ArrayList<Pair<Long, String>>()
    val calls = ArrayList<String>()
    /** An answer of the test's for a method, instead of the usual one. */
    var instead: (String, JsonObject) -> MockResponse? = { _, _ -> null }
    var readsAll = true
    var status = "member"
    var members = 2
    private var update = 100L
    private var message = 1000L

    fun texts() = synchronized(this) { sent.map { it["text"]!!.jsonPrimitive.content } }

    /** A message in [chat]; [more] adds to it. Its id. */
    fun says(chat: Long, text: String? = null, kind: String = "message", id: Long = ++message, title: String? = "Songs", more: JsonObjectBuilder.() -> Unit = {}): Long = synchronized(this) {
        updates += buildJsonObject {
            put("update_id", ++update)
            putJsonObject(kind) {
                put("message_id", id); put("date", 1_800_000_000L + update)
                putJsonObject("from") { put("id", 7); put("is_bot", false); put("first_name", "Secretname") }
                putJsonObject("chat") { put("id", chat); if (chat < 0) { put("type", "supergroup"); put("title", title) } else { put("type", "private"); put("first_name", "Secretname") } }
                if (text != null) put("text", text)
                more()
            }
        }
        id
    }

    fun refuse(code: Int, says: String, more: String = ""): MockResponse = MockResponse().setResponseCode(code).setBody("""{"ok":false,"error_code":$code,"description":"$says"$more}""")
    private fun ok(result: String) = MockResponse().setBody("""{"ok":true,"result":$result}""")

    fun answer(r: RecordedRequest): MockResponse = synchronized(this) {
        val path = r.requestUrl!!.pathSegments
        if (path[0] != "bot$token") return refuse(401, "Unauthorized")
        val method = path[1]
        val body = r.body.clone().readUtf8().takeIf { it.isNotEmpty() }?.let { Json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())
        calls += method
        instead(method, body)?.let { return it }
        when (method) {
            "getMe" -> ok("""{"id":555,"is_bot":true,"username":"my_songs_bot","can_read_all_group_messages":$readsAll}""")
            "getUpdates" -> {
                val from = body["offset"]?.jsonPrimitive?.longOrNull ?: 0
                if (from > 0) updates.removeAll { it["update_id"]!!.jsonPrimitive.longOrNull!! < from }
                ok(JsonArray(updates.take(body["limit"]?.jsonPrimitive?.longOrNull?.toInt() ?: 100)).toString())
            }
            "getChat" -> ok("""{"id":${id(body["chat_id"])},"type":"${if (id(body["chat_id"]).startsWith("-")) "supergroup" else "private"}"}""")
            "getChatMemberCount" -> ok("$members")
            "getChatMember" -> ok("""{"status":"$status"}""")
            "sendMessage" -> { sent += body; ok("""{"message_id":${++message}}""") }
            "setMessageReaction" -> {
                reactions += body["message_id"]!!.jsonPrimitive.longOrNull!! to (body["reaction"] as JsonArray)[0].jsonObject["emoji"]!!.jsonPrimitive.content
                ok("true")
            }
            else -> refuse(404, "Not Found")
        }
    }

    private fun id(e: JsonElement?) = (e as? JsonPrimitive)?.contentOrNull.orEmpty()
}
