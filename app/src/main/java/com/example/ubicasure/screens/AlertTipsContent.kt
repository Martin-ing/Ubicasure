package com.example.ubicasure.screens

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ubicasure.models.AlertAnalysisResponse
import com.example.ubicasure.models.AlertAnalysisResponseParser

@Composable
internal fun AlertTipsContent(result: AlertAnalysisResponse) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Consejos para esta situación", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
        when {
            result.tips.isNotEmpty() -> result.tips.forEach { tip ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tip.title, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(tip.text, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        tip.sources.forEach { source ->
                            if (source.url != null) ExternalWebLink(source.text, source.url)
                            else Text(source.text, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            result.tipsStatus == "unavailable" -> Text("No se pudieron consultar los consejos en este momento.")
            else -> Text("No se recibieron consejos específicos para las detecciones de esta alerta.")
        }
    }
}

@Composable
internal fun ExternalWebLink(label: String, url: String) {
    if (!AlertAnalysisResponseParser.isWebUrl(url)) return
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    TextButton(onClick = {
        runCatching { handler.openUri(url) }.onFailure {
            Toast.makeText(context, "No se pudo abrir el enlace.", Toast.LENGTH_LONG).show()
        }
    }) { Text(label) }
}
