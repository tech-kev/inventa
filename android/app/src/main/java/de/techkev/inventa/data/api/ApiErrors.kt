package de.techkev.inventa.data.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import java.io.IOException

/** German message for a failed API call: the server's `detail` if there is one. */
fun apiError(e: Throwable): String = when (e) {
    is HttpException -> {
        val detail = runCatching {
            val body = e.response()?.errorBody()?.string().orEmpty()
            (Json.parseToJsonElement(body).jsonObject["detail"] as? JsonPrimitive)?.content
        }.getOrNull()
        detail ?: when (e.code()) {
            401 -> "Bitte neu anmelden."
            403 -> "Dafür fehlen dir die Rechte."
            404 -> "Nicht gefunden. Vielleicht noch nicht synchronisiert."
            else -> "Fehler vom Server (${e.code()})."
        }
    }
    is IOException -> "Keine Verbindung zum Server."
    else -> e.message ?: "Unbekannter Fehler."
}
