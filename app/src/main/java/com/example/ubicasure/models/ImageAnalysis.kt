package com.example.ubicasure.models

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.util.Locale

data class AnalysisEvidence(val type: String?, val label: String) {
    val displayName: String
        get() = label.ifBlank { type ?: "Sin etiqueta" }
}

data class AnalysisDetection(
    val type: String?,
    val label: String,
    val count: Int?,
    val maxConfidence: Double?,
    val damageLevel: String?
) {
    val displayName: String
        get() = label.ifBlank { type ?: "Sin etiqueta" }

    val damageLabel: String?
        get() = when (damageLevel) {
            "visible" -> "Visible"
            "severo" -> "Severo"
            else -> damageLevel
        }
}

data class AnalysisDetectionGroups(
    val objects: List<AnalysisDetection> = emptyList(),
    val damages: List<AnalysisDetection> = emptyList()
) {
    val all: List<AnalysisDetection>
        get() = objects + damages
}

data class IncidentAnalysis(
    val detected: Boolean?,
    val confidence: Double?,
    val evidence: AnalysisEvidence?,
    val detections: AnalysisDetectionGroups
)

data class DetailedImageAnalysis(
    val detections: AnalysisDetectionGroups,
    val rawDetections: Int?
)

data class ImageAnalysisResult(
    val imageNumber: Int,
    val imageUrl: String?,
    val success: Boolean? = null,
    val incidentDetected: Boolean? = null,
    val incident: IncidentAnalysis? = null,
    val details: DetailedImageAnalysis? = null,
    val message: String? = null,
    val warning: String? = null,
    val isReadable: Boolean = false,
    val rawJson: String? = null
)

/** Usa los índices de images y analysis para conservar incluso los resultados null. */
object ImageAnalysisParser {
    private val gson = Gson()
    private val prettyGson = GsonBuilder().setPrettyPrinting().create()

    fun parse(
        analysis: JsonElement?,
        images: List<String>,
        imageWasAttached: Boolean
    ): List<ImageAnalysisResult> {
        val value = analysis.decodeJsonString()
        val entries = when {
            value == null || value.isJsonNull -> emptyList()
            value.isJsonArray -> value.asJsonArray.toList()
            else -> listOf(value)
        }
        val count = maxOf(entries.size, images.size, if (imageWasAttached) 1 else 0)
        return List(count) { index ->
            parseImage(entries.getOrNull(index), index + 1, images.getOrNull(index))
        }
    }

    private fun parseImage(
        value: JsonElement?,
        imageNumber: Int,
        imageUrl: String?
    ): ImageAnalysisResult {
        val decoded = value.decodeJsonString()
        val root = decoded.objectOrNull()
        val incident = root?.objectValue("incident")?.let {
            IncidentAnalysis(
                detected = it.booleanValue("detected"),
                confidence = it.confidenceValue("confidence"),
                evidence = it.objectValue("evidence")?.let { evidence ->
                    val type = evidence.textValue("type")
                    val label = evidence.textValue("label").orEmpty()
                    if (type == null && label.isBlank()) null else AnalysisEvidence(type, label)
                },
                detections = parseGroups(it.get("detections"))
            )
        }
        val details = root?.objectValue("analysis")?.let {
            DetailedImageAnalysis(
                detections = parseGroups(it.get("detections")),
                rawDetections = it.nonNegativeIntValue("raw_detections")
            )
        }
        val success = root?.booleanValue("success")
        val detected = root?.booleanValue("incident_detected") ?: incident?.detected
        val error = root?.textValue("error")

        return ImageAnalysisResult(
            imageNumber = imageNumber,
            imageUrl = imageUrl,
            success = if (error != null) false else success,
            incidentDetected = detected,
            incident = incident,
            details = details,
            message = root?.textValue("message") ?: error,
            warning = root?.textValue("warning"),
            isReadable = root != null &&
                (detected != null || incident != null || details != null || success == false || error != null),
            rawJson = decoded?.takeUnless { it.isJsonNull }?.let { prettyGson.toJson(it) }
        )
    }

    private fun parseGroups(value: JsonElement?): AnalysisDetectionGroups {
        val groups = value?.takeIf { it.isJsonArray }?.asJsonArray
            ?: return AnalysisDetectionGroups()
        // summarize() devuelve [objetos y señales, daños], no una lista plana.
        return AnalysisDetectionGroups(
            objects = parseDetections(groups.elementAtOrNull(0)),
            damages = parseDetections(groups.elementAtOrNull(1))
        )
    }

    private fun parseDetections(value: JsonElement?): List<AnalysisDetection> =
        value?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { element ->
            val item = element.objectOrNull() ?: return@mapNotNull null
            val type = item.textValue("type")
            val label = item.textValue("label").orEmpty()
            if (type == null && label.isBlank()) return@mapNotNull null
            AnalysisDetection(
                type = type,
                label = label,
                count = item.nonNegativeIntValue("count"),
                maxConfidence = item.confidenceValue("max_confidence"),
                damageLevel = item.textValue("damage_level")
            )
        }.orEmpty()

    private fun JsonElement?.decodeJsonString(): JsonElement? {
        if (this == null || !isJsonPrimitive || !asJsonPrimitive.isString) return this
        return runCatching { gson.fromJson(asString, JsonElement::class.java) }.getOrNull() ?: this
    }

    private fun JsonElement?.objectOrNull(): JsonObject? =
        this?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.objectValue(name: String): JsonObject? = get(name).objectOrNull()

    private fun JsonObject.textValue(name: String): String? = get(name)
        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
        ?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.booleanValue(name: String): Boolean? = get(name)
        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

    private fun JsonObject.confidenceValue(name: String): Double? = get(name)
        ?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it in 0.0..1.0 }

    private fun JsonObject.nonNegativeIntValue(name: String): Int? = get(name)
        ?.takeIf { it.isJsonPrimitive }?.asString?.toIntOrNull()?.takeIf { it >= 0 }
}

/** Ausencia de confianza no equivale a 0 %. Conserva también porcentajes pequeños. */
fun formatAnalysisConfidence(confidence: Double?): String {
    val value = confidence?.takeIf { it.isFinite() && it in 0.0..1.0 }
        ?: return "No informada"
    return String.format(Locale.forLanguageTag("es-GT"), "%.2f %%", value * 100.0)
}
