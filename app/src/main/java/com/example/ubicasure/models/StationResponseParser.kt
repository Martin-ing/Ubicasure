package com.example.ubicasure.models

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject

object StationResponseParser {
    private val gson = Gson()

    fun parseRegistration(body: String): StationRegistration {
        val root = objectBody(body)
        val available = root.get("canStartChat")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
            ?: throw IllegalArgumentException("Respuesta de disponibilidad no válida.")
        val value = root.get("stationId")
        val stationId = value?.takeUnless { it.isJsonNull }
            ?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.matches(Regex("[1-9][0-9]*")) }
            ?.toLongOrNull()?.takeIf { it in 1L..4294967295L }
        require(if (available) stationId != null else value == null || value.isJsonNull) {
            "Respuesta de disponibilidad no válida."
        }
        return StationRegistration(stationId, available)
    }

    fun parseNearby(body: String): List<Station> {
        val root = objectBody(body)
        require(root.get("fire_stations")?.isJsonArray == true ||
            root.get("police_stations")?.isJsonArray == true) { "Respuesta de estaciones no válida." }
        return parseMarkers(root.get("fire_stations"), "fire_station") +
            parseMarkers(root.get("police_stations"), "police")
    }

    fun parseDetails(body: String, marker: Station): Station {
        val root = objectBody(body)
        val placeId = root.text("place_id")
        require(placeId != null && placeId == marker.place_id) { "Los detalles no corresponden a la estación seleccionada." }
        return marker.copy(
            name = root.text("name") ?: marker.name,
            type = root.text("type") ?: marker.type,
            location = location(root.get("location")) ?: marker.location,
            address = root.text("address"),
            phone = root.text("phone"),
            international_phone = root.text("international_phone"),
            opening_hours = root.strings("opening_hours"),
            open_now = root.get("open_now")
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean,
            website = root.text("website"),
            maps_url = root.text("maps_url"),
            business_status = root.text("business_status"),
            attributions = root.strings("attributions")
        )
    }

    private fun parseMarkers(value: JsonElement?, type: String): List<Station> =
        value?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { entry ->
            val item = entry.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = item.text("name") ?: return@mapNotNull null
            val position = location(item.get("location")) ?: return@mapNotNull null
            val stationId = item.get("stationId")
                ?.takeIf { it.isJsonPrimitive }?.asString?.toLongOrNull()
                ?.takeIf { it in 1L..4294967295L }
            Station(name = name, location = position, type = item.text("type") ?: type,
                place_id = item.text("place_id"), stationId = stationId,
                canStartChat = item.get("canStartChat")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean)
        }.orEmpty()

    private fun location(value: JsonElement?): Location? {
        val obj = value?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val lat = obj.number("lat")?.takeIf { it in -90.0..90.0 } ?: return null
        val lng = obj.number("lng")?.takeIf { it in -180.0..180.0 } ?: return null
        return Location(lat, lng)
    }

    private fun objectBody(body: String): JsonObject = runCatching {
        gson.fromJson(body, JsonElement::class.java)?.takeIf { it.isJsonObject }?.asJsonObject
    }.getOrNull() ?: throw IllegalArgumentException("Respuesta de estaciones no válida.")

    private fun JsonObject.text(name: String): String? = get(name)
        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        ?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.number(name: String): Double? = get(name)
        ?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun JsonObject.strings(name: String): List<String> = get(name)
        ?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull {
            it.takeIf { v -> v.isJsonPrimitive && v.asJsonPrimitive.isString }
                ?.asString?.trim()?.takeIf { v -> v.isNotEmpty() }
        }.orEmpty()
}
