package com.example.ubicasure.models

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** Respuesta de POST /alerts. Conserva el JSON y expone los resultados por imagen. */
data class AlertResponse(
    val message: String? = null,
    val alertId: Long? = null,
    val images: List<String> = emptyList(),
    val analysis: JsonElement? = null,
    val imageWasAttached: Boolean = false,
    val responseWasReadable: Boolean = true,
    val analysisRequired: Boolean? = null,
    val activeRemainingMillis: Long? = null
) {
    val hasAnalysis: Boolean
        get() = analysis.hasContent()

    val imageAnalyses: List<ImageAnalysisResult>
        get() = ImageAnalysisParser.parse(analysis, images, imageWasAttached)
}

private fun JsonElement?.hasContent(): Boolean = when {
    this == null || isJsonNull -> false
    isJsonArray -> asJsonArray.any { it.hasContent() }
    isJsonObject -> asJsonObject.entrySet().isNotEmpty()
    isJsonPrimitive && asJsonPrimitive.isString -> asString.isNotBlank()
    else -> true
}

object AlertResponseParser {
    private val gson = Gson()

    fun parse(body: String, imageWasAttached: Boolean): AlertResponse {
        val root = runCatching {
            gson.fromJson(body, JsonElement::class.java)
                ?.takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull()

        // Un 2xx confirma el registro aunque la respuesta no sea JSON válido.
        // No convertir ese caso en un error que invite a duplicar la alerta.
        if (root == null) {
            return AlertResponse(
                imageWasAttached = imageWasAttached,
                responseWasReadable = false
            )
        }

        return AlertResponse(
            message = root.stringValue("message"),
            alertId = root.stringValue("alertId")?.toLongOrNull(),
            images = root.get("images")?.takeIf { it.isJsonArray }
                ?.asJsonArray?.mapNotNull {
                    it.takeIf { value ->
                        value.isJsonPrimitive && value.asJsonPrimitive.isString
                    }?.asString
                }.orEmpty(),
            analysis = root.get("analysis")?.takeUnless { it.isJsonNull },
            imageWasAttached = imageWasAttached,
            analysisRequired = root.get("analysisRequired")
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean,
            activeRemainingMillis = root.stringValue("activeRemainingMillis")?.toLongOrNull()
        )
    }

    private fun JsonObject.stringValue(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString
}
