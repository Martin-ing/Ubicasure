package com.example.ubicasure.models

data class Station(
    val name: String,
    val location: Location,
    val type: String,
    val place_id: String? = null,
    val address: String? = null,
    val phone: String? = null,
    val opening_hours: List<String>? = null,
    val international_phone: String? = null,
    val open_now: Boolean? = null,
    val website: String? = null,
    val maps_url: String? = null,
    val business_status: String? = null,
    val attributions: List<String> = emptyList(),
    val stationId: Long? = null,
    val canStartChat: Boolean? = null,
    val chatAvailabilityError: String? = null
) {
    val isRegistered: Boolean
        get() = (stationId ?: 0L) > 0L
}

data class Location(
    val lat: Double,
    val lng: Double
)

data class StationsResponse(
    val fire_stations: List<Station> = emptyList(),
    val police_stations: List<Station> = emptyList()
)
