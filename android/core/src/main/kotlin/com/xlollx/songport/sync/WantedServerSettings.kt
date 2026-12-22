package com.xlollx.songport.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * What the Trackhop server's settings say about "Missing on my server" (GET /api/v1/settings): the
 * folder where it keeps the list, the formats, one file per sync, and whether the Lidarr send runs
 * after each sync. The Lidarr key is never read, only whether an address is set.
 */
data class WantedServerSettings(
    val folder: String,
    val formats: Set<Wanted.Format>,
    val perSync: Boolean,
    val lidarrAddressSet: Boolean,
    val lidarrAuto: Boolean,
) {
    companion object {
        /**
         * The settings in [e], or null when it is not an answer that says the folder (a server too old
         * for the field, or one that does not share folders with this token).
         */
        fun parse(e: JsonElement?): WantedServerSettings? {
            val o = e as? JsonObject ?: return null
            fun text(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            fun flag(k: String) = (o[k] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
            val folder = text("wantedFolder") ?: return null
            val formats = when (val f = o["wantedFolderFormats"]) {
                is JsonArray -> WantedFolder.parseFormats(f.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(","))
                is JsonPrimitive -> WantedFolder.parseFormats(f.contentOrNull)
                else -> emptySet()
            }
            return WantedServerSettings(
                folder = folder.trim().take(1000),
                formats = formats,
                perSync = flag("wantedFolderPerSync") == true,
                lidarrAddressSet = !text("lidarrUrl").isNullOrBlank(),
                lidarrAuto = flag("lidarrAutoSend") == true,
            )
        }

        /** The PATCH /settings body for a new folder, formats and one file per sync. */
        fun patchBody(folder: String, formats: Collection<Wanted.Format>, perSync: Boolean): JsonObject = buildJsonObject {
            put("wantedFolder", folder.trim())
            put("wantedFolderFormats", buildJsonArray { WantedFolder.FORMATS.filter { it in formats }.forEach { add(JsonPrimitive(it.name.lowercase())) } })
            put("wantedFolderPerSync", perSync)
        }
    }
}
