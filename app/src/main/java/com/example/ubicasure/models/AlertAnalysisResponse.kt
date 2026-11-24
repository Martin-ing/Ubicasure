package com.example.ubicasure.models

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject

data class IncidentTipSource(val text: String, val url: String? = null)
data class IncidentTip(
    val id: String,
    val title: String,
    val text: String,
    val priority: Long,
    val matchedTypes: List<String>,
    val sources: List<IncidentTipSource>
)
data class AlertImageAnalysisError(val imageIndex: Int, val error: String)
data class AlertNotificationStatus(val status: String?, val level: Int?)

data class AlertAnalysisResponse(
    val alertId: Long?,
    val analysis: JsonElement?,
    val errors: List<AlertImageAnalysisError> = emptyList(),
    val tips: List<IncidentTip> = emptyList(),
    val tipsStatus: String? = null,
    val notification: AlertNotificationStatus? = null,
    val httpStatus: Int = 200,
    val responseWasReadable: Boolean = true
) {
    val allImagesFailed: Boolean
        get() = analysis?.takeIf { it.isJsonArray }?.asJsonArray?.let { values ->
            values.size() > 0 && values.all { it.isJsonNull }
        } ?: false

    fun forDisplay(receipt: AlertResponse): AlertResponse = receipt.copy(analysis = analysis)
}

object AlertAnalysisResponseParser {
    private val gson = Gson()

    fun parse(body: String, httpStatus: Int = 200): AlertAnalysisResponse {
        val root = runCatching {
            gson.fromJson(body, JsonElement::class.java)?.takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull()
        val values = root?.get("analysis")?.takeIf { it.isJsonArray }
        val id = root?.get("alertId")?.takeIf { it.isJsonPrimitive }?.asString?.toLongOrNull()
        if (root == null || values == null || id == null || id <= 0) {
            return AlertAnalysisResponse(id, values, httpStatus = httpStatus, responseWasReadable = false)
        }
        return AlertAnalysisResponse(
            alertId = id,
            analysis = values,
            errors = root.array("errors").mapNotNull { value ->
                val error = value.obj() ?: return@mapNotNull null
                val index = error.integer("imageIndex")?.takeIf { it >= 0 } ?: return@mapNotNull null
                AlertImageAnalysisError(index, error.text("error") ?: "No fue posible analizar esta imagen.")
            }.sortedBy { it.imageIndex },
            tips = root.array("tips").mapNotNull { value ->
                val tip = value.obj() ?: return@mapNotNull null
                val text = tip.text("text") ?: return@mapNotNull null
                val idValue = tip.text("id") ?: return@mapNotNull null
                IncidentTip(
                    id = idValue, title = tip.text("title") ?: "Consejo", text = text,
                    priority = tip.get("priority")?.takeIf { it.isJsonPrimitive }
                        ?.asString?.toLongOrNull() ?: 0L,
                    matchedTypes = tip.strings("matchedTypes"),
                    sources = tip.array("sources").mapNotNull sourceLoop@ { source ->
                        if (source.isJsonPrimitive && source.asJsonPrimitive.isString) {
                            source.asString.trim().takeIf { it.isNotEmpty() }
                                ?.let { IncidentTipSource(it, it.takeIf(::isWebUrl)) }
                        } else {
                            val obj = source.obj() ?: return@sourceLoop null
                            val url = obj.text("url")?.takeIf(::isWebUrl)
                            val label = obj.text("title") ?: obj.text("name") ?: url
                            label?.let { IncidentTipSource(it, url) }
                        }
                    }
                )
            }.distinctBy { it.id }.sortedWith(compareByDescending<IncidentTip> { it.priority }.thenBy { it.id }),
            tipsStatus = root.text("tipsStatus"),
            notification = root.get("notification")?.obj()?.let {
                AlertNotificationStatus(it.text("status"), it.integer("level"))
            },
            httpStatus = httpStatus
        )
    }

    fun isWebUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme?.lowercase() in listOf("https", "http") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    private fun JsonElement.obj(): JsonObject? = takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.text(name: String): String? = get(name)
        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        ?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.integer(name: String): Int? = get(name)
        ?.takeIf { it.isJsonPrimitive }?.asString?.toIntOrNull()
    private fun JsonObject.array(name: String): List<JsonElement> = get(name)
        ?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()
    private fun JsonObject.strings(name: String): List<String> = array(name).mapNotNull {
        it.takeIf { v -> v.isJsonPrimitive && v.asJsonPrimitive.isString }
            ?.asString?.trim()?.takeIf { v -> v.isNotEmpty() }
    }
}
