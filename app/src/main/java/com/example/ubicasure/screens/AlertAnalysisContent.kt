package com.example.ubicasure.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.example.ubicasure.models.AlertResponse
import com.example.ubicasure.models.AnalysisDetection
import com.example.ubicasure.models.ImageAnalysisResult
import com.example.ubicasure.models.formatAnalysisConfidence

@Composable
internal fun AlertAnalysisContent(response: AlertResponse) {
    val results = remember(response) { response.imageAnalyses }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        results.forEach { result ->
            key(result.imageNumber) { ImageAnalysisContent(result) }
        }
    }
}

@Composable
private fun ImageAnalysisContent(result: ImageAnalysisResult) {
    var showRawJson by remember(result.rawJson) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Imagen ${result.imageNumber}", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)

        result.imageUrl?.let { url ->
            Image(
                painter = rememberAsyncImagePainter(url),
                contentDescription = "Imagen ${result.imageNumber} analizada",
                modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Fit
            )
        }

        when {
            result.rawJson == null -> AnalysisNotice(
                "Análisis no disponible",
                "El servidor no devolvió un resultado para esta imagen. Tu alerta ya está registrada."
            )
            !result.isReadable -> AnalysisNotice(
                "Resultado no reconocido",
                "No se pudo interpretar el análisis. Puedes revisar la respuesta JSON para las pruebas."
            )
            result.success == false -> AnalysisNotice(
                "No se pudo analizar la imagen",
                result.message ?: "El servicio devolvió un error de análisis. Tu alerta ya está registrada."
            )
            else -> {
                when (result.incidentDetected) {
                    true -> AnalysisNotice(
                        "Incidente detectado",
                        "Se encontraron las siguientes evidencias visuales."
                    )
                    false -> AnalysisNotice(
                        "Sin evidencia suficiente de incidente",
                        result.message ?: "La IA no encontró evidencia visual suficiente en esta imagen."
                    )
                    null -> AnalysisNotice(
                        "Resultado parcial",
                        "El servidor no indicó si detectó un incidente. Se muestran los datos recibidos."
                    )
                }

                result.incident?.let { incident ->
                    incident.evidence?.let { evidence ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Evidencia principal", style = MaterialTheme.typography.labelLarge)
                            Text(evidence.displayName, style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold)
                            evidence.type?.takeIf { it != evidence.displayName }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    ConfidenceSummary(incident.confidence)

                    if (incident.detections.all.isNotEmpty()) {
                        DetectionSection(
                            "Evidencias de incidente",
                            incident.detections.all,
                            "No se recibieron evidencias agrupadas."
                        )
                    }
                }

                val details = result.details
                if (details != null) {
                    DetectionSection(
                        "Elementos y señales encontrados",
                        details.detections.objects,
                        "No se reportaron elementos adicionales en el análisis detallado."
                    )
                    DetectionSection(
                        "Daños encontrados",
                        details.detections.damages,
                        "No se reportaron daños en el análisis detallado."
                    )
                    details.rawDetections?.let {
                        Text("Detecciones antes de agrupar: $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Text(
                        if (result.incidentDetected == false)
                            "No se realizó el análisis detallado porque no se encontró evidencia suficiente de incidente."
                        else "No se recibió el análisis detallado de esta imagen.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                result.warning?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        result.rawJson?.let { rawJson ->
            TextButton(onClick = { showRawJson = !showRawJson }) {
                Text(if (showRawJson) "Ocultar respuesta JSON" else "Ver respuesta JSON")
            }
            if (showRawJson) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    SelectionContainer {
                        Text(rawJson, modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalysisNotice(title: String, description: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
private fun ConfidenceSummary(confidence: Double?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Confianza del detector de incidentes", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(formatAnalysisConfidence(confidence), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun DetectionSection(title: String, detections: List<AnalysisDetection>, emptyMessage: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (detections.isEmpty()) {
            Text(emptyMessage, style = MaterialTheme.typography.bodySmall)
        } else {
            detections.forEach { DetectionRow(it) }
        }
    }
}

@Composable
private fun DetectionRow(detection: AnalysisDetection) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(detection.displayName, fontWeight = FontWeight.SemiBold)
            detection.type?.takeIf { it != detection.displayName }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Cantidad: ${detection.count?.toString() ?: "No informada"}",
                style = MaterialTheme.typography.bodySmall)
            Text("Confianza máxima: ${formatAnalysisConfidence(detection.maxConfidence)}",
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            detection.damageLabel?.let {
                Text("Nivel de daño: $it", style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
