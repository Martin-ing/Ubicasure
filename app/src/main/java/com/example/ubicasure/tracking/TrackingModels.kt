package com.example.ubicasure.tracking

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.net.URI
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class MemberLocation(
    val latitude: Double,
    val longitude: Double,
    val sequence: Long,
    val receivedAtMs: Long,
    val accuracyMeters: Double? = null
)

data class TrackingOffer(
    val trackingId: String,
    val alertId: String,
    val station: String,
    val memberName: String,
    val status: String,
    val location: MemberLocation? = null,
    val stationId: Long? = null
)

enum class ViewingPhase { IDLE, CONNECTING, WAITING_LOCATION, LIVE, CONNECTION_LOST, ENDED }

data class TrackingViewerState(
    val available: List<TrackingOffer> = emptyList(),
    val checking: Boolean = false,
    val discoveryError: String? = null,
    val phase: ViewingPhase = ViewingPhase.IDLE,
    val selected: TrackingOffer? = null,
    val location: MemberLocation? = null,
    val message: String? = null
)

sealed class TrackingEvent {
    data class Ready(val offer: TrackingOffer, val serverTimeMs: Long, val timeoutMs: Long) : TrackingEvent()
    data class Position(val trackingId: String, val location: MemberLocation, val serverTimeMs: Long) : TrackingEvent()
    data class Status(val trackingId: String, val status: String, val message: String?) : TrackingEvent()
    data class Error(val code: String?, val message: String?) : TrackingEvent()
    object Heartbeat : TrackingEvent()
}

object TrackingViewerProtocol {
    const val BASE_URL = "https://ubicasure-back-402661808663.us-central1.run.app/"
    private val gson = Gson()

    private fun JsonObject.text(name: String): String? = get(name)?.takeIf {
        it.isJsonPrimitive && it.asJsonPrimitive.isString
    }?.asString?.takeIf(String::isNotBlank)

    private fun requiredText(json: JsonObject, name: String): String =
        requireNotNull(json.text(name)) { "Falta el campo $name en el seguimiento." }

    private fun number(json: JsonObject, name: String): Double {
        val value = json.get(name)
        require(value != null && value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
        return value.asDouble.also { require(it.isFinite()) }
    }

    fun parseTime(value: String): Long {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }
        val position = ParsePosition(0)
        val result = parser.parse(value, position)
        require(result != null && position.index == value.length) { "Fecha de seguimiento inválida." }
        return result.time
    }

    private fun location(value: JsonElement?): MemberLocation? {
        if (value == null || value.isJsonNull) return null
        require(value.isJsonObject)
        val json = value.asJsonObject
        val latitude = number(json, "latitude")
        val longitude = number(json, "longitude")
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0)
        val sequence = number(json, "sequence")
        require(sequence >= 0 && sequence <= 9_007_199_254_740_991.0 && sequence % 1.0 == 0.0)
        val accuracy = json.get("accuracyMeters")?.takeUnless { it.isJsonNull }?.let { number(json, "accuracyMeters") }
        require(accuracy == null || accuracy in 0.0..100_000.0)
        return MemberLocation(latitude, longitude, sequence.toLong(), parseTime(requiredText(json, "receivedAt")), accuracy)
    }

    private fun offer(json: JsonObject): TrackingOffer {
        val trackingId = requiredText(json, "trackingId")
        require(trackingId.matches(Regex("[A-Za-z0-9-]{1,100}")))
        val alertId = requiredText(json, "alertId")
        require(alertId.matches(Regex("[1-9][0-9]{0,19}")))
        val status = requiredText(json, "status")
        require(status == "sharing" || status == "waiting_location")
        return TrackingOffer(trackingId, alertId, requiredText(json, "station"),
            json.text("memberName") ?: "Miembro de estación", status, location(json.get("location")),
            json.get("stationId")?.takeUnless { it.isJsonNull }?.asString?.toLongOrNull()
                ?.takeIf { it in 1L..4294967295L })
    }

    fun parseOffers(text: String): List<TrackingOffer> {
        val root = gson.fromJson(text, JsonObject::class.java) ?: error("Respuesta de seguimiento vacía.")
        val rows = root.get("trackings")
        require(rows != null && rows.isJsonArray) { "Respuesta de seguimiento inválida." }
        // A malformed row must not become a marker or hide other valid offers.
        return rows.asJsonArray.mapNotNull { row -> runCatching { offer(row.asJsonObject) }.getOrNull() }.distinctBy { it.trackingId }
    }

    fun parseEvent(text: String): TrackingEvent {
        require(text.length <= 65536)
        val root = gson.fromJson(text, JsonObject::class.java) ?: error("Mensaje de seguimiento vacío.")
        return when (requiredText(root, "type")) {
            "tracking.ready" -> {
                require(root.text("role") == "viewer") { "El servidor no confirmó una conexión de observación." }
                val timeout = root.get("locationTimeoutMs")?.asLong ?: 20000L
                require(timeout in 15000L..300000L)
                TrackingEvent.Ready(offer(root), parseTime(requiredText(root, "serverTime")), timeout)
            }
            "tracking.location" -> TrackingEvent.Position(requiredText(root, "trackingId"),
                requireNotNull(location(root.get("location"))), parseTime(requiredText(root, "serverTime")))
            "tracking.status" -> TrackingEvent.Status(requiredText(root, "trackingId"), requiredText(root, "status"), root.text("message"))
            "tracking.error" -> TrackingEvent.Error(root.text("code"), root.text("message"))
            "tracking.heartbeat", "pong" -> TrackingEvent.Heartbeat
            else -> error("Mensaje de seguimiento no reconocido.")
        }
    }

    fun activeUrl(baseUrl: String = BASE_URL): String = normalizedBase(baseUrl) + "alerts/tracking/active"

    fun watchUrl(baseUrl: String = BASE_URL, trackingId: String): String {
        require(trackingId.matches(Regex("[A-Za-z0-9-]{1,100}")))
        val base = normalizedBase(baseUrl)
        val socketBase = if (base.startsWith("https:")) "wss:" + base.removePrefix("https:") else "ws:" + base.removePrefix("http:")
        return socketBase + "alerts/tracking/watch?trackingId=" + trackingId
    }

    private fun normalizedBase(value: String): String {
        val uri = URI(value)
        require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.rawQuery == null && uri.fragment == null)
        return value.trimEnd('/') + "/"
    }

    fun remainingFreshnessMs(point: MemberLocation, serverTimeMs: Long, timeoutMs: Long): Long {
        val age = serverTimeMs - point.receivedAtMs
        if (age < -1000) return 0
        return (timeoutMs - age.coerceAtLeast(0)).coerceIn(0, timeoutMs)
    }
}
