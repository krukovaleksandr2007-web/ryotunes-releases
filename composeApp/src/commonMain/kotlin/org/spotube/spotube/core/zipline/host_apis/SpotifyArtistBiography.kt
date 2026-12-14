package org.spotube.spotube.core.zipline.host_apis

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Spotify may return null for this optional field; the current catalog plugin expects a String.
 * Leave other fields, missing nodes, error responses and existing biographies unchanged.
 */
internal fun normalizeSpotifyArtistBiography(body: String): String {
    if (body.length > 2_000_000 || !body.contains("\"biography\"")) return body
    val root = try { Json.parseToJsonElement(body) as? JsonObject }
        catch (_: SerializationException) { null } ?: return body
    val data = root["data"] as? JsonObject ?: return body
    val artist = data["artistUnion"] as? JsonObject ?: return body
    val profile = artist["profile"] as? JsonObject ?: return body
    val bio = profile["biography"] as? JsonObject ?: return body
    if (bio["text"] != JsonNull) return body
    val corrected = JsonObject(bio + ("text" to JsonPrimitive("")))
    val profileWithBio = JsonObject(profile + ("biography" to corrected))
    val updatedArtist = JsonObject(artist + ("profile" to profileWithBio))
    return JsonObject(root + ("data" to JsonObject(data + ("artistUnion" to updatedArtist)))).toString()
}
