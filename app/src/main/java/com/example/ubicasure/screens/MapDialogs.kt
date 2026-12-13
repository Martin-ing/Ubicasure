package com.example.ubicasure.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil.compose.rememberAsyncImagePainter
import com.example.ubicasure.models.Station
import com.example.ubicasure.viewModels.AlertSendState
import com.example.ubicasure.viewModels.AlertResultState
import com.example.ubicasure.viewModels.AlertAnalysisState
import com.example.ubicasure.viewModels.StationDetailsState
import com.example.ubicasure.viewModels.formatAlertCooldown
import com.example.ubicasure.viewModels.UserChatAccessState

@Composable
internal fun StationDetailsDialog(
    state: StationDetailsState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onStartChat: (Station) -> Unit,
    chatStarting: Boolean = false,
    chatAccess: UserChatAccessState = UserChatAccessState.Checking,
    onRetryChatAccess: () -> Unit = {}
) {
    val station = when (state) {
        is StationDetailsState.Loading -> state.marker
        is StationDetailsState.Loaded -> state.station
        is StationDetailsState.Error -> state.marker
        StationDetailsState.Idle -> return
    }
    val context = LocalContext.current
    val isPolice = station.type.equals("police", ignoreCase = true)
    val phoneNumber = (station.phone ?: station.international_phone)?.trim()?.takeIf { it.isNotEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        icon = {
            DialogIcon(if (isPolice) Icons.Default.LocalPolice else Icons.Default.LocalFireDepartment)
        },
        title = { Text(station.name, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    if (isPolice) "Estación de policía" else "Estación de bomberos",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge
                )
                when (state) {
                    is StationDetailsState.Loading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text("Cargando detalles de la estación...")
                    }
                    is StationDetailsState.Error -> {
                        Text(state.message, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = onRetry) { Text("Intentar de nuevo") }
                    }
                    else -> Unit
                }
                if (state is StationDetailsState.Loaded) {
                    StationDetailRow(
                        Icons.Default.LocationOn, "Dirección",
                        station.address.orEmpty().ifBlank { "No disponible" }
                    )
                    phoneNumber?.let { phone ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StationDetailRow(Icons.Default.Phone, "Teléfono", phone)
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(
                                        Intent.ACTION_DIAL,
                                        Uri.fromParts("tel", phone, null)
                                    )
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: ActivityNotFoundException) {
                                        Toast.makeText(
                                            context,
                                            "No hay una aplicación de teléfono disponible.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } catch (_: SecurityException) {
                                        Toast.makeText(
                                            context,
                                            "No se pudo abrir el marcador.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Phone, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Llamar")
                            }
                        }
                    }
                    StationDetailRow(
                        Icons.Default.Schedule,
                        "Horario",
                        station.opening_hours?.filter { it.isNotBlank() }
                            ?.takeIf { it.isNotEmpty() }?.joinToString("\n") ?: "No disponible"
                    )
                    val availability = when (station.business_status) {
                        "CLOSED_PERMANENTLY" -> "Cerrada permanentemente"
                        "CLOSED_TEMPORARILY" -> "Cerrada temporalmente"
                        else -> station.open_now?.let { if (it) "Abierta ahora" else "Cerrada ahora" }
                    }
                    availability?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                    station.website?.let { ExternalWebLink("Sitio web", it) }
                    station.maps_url?.let { ExternalWebLink("Ver en Google Maps", it) }
                    station.attributions.forEach {
                        @Suppress("DEPRECATION")
                        val attribution = android.text.Html.fromHtml(it).toString()
                        Text(attribution, style = MaterialTheme.typography.bodySmall)
                    }
                    when {
                        station.chatAvailabilityError != null -> {
                            Text(station.chatAvailabilityError, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = onRetry, enabled = !chatStarting) { Text("Intentar de nuevo") }
                        }
                        station.canStartChat != true -> Text(
                            "Esta estación todavía no tiene el chat habilitado en Ubicasure.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (station.canStartChat == true) {
                        when (chatAccess) {
                            UserChatAccessState.Checking -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("Comprobando acceso al chat...", style = MaterialTheme.typography.bodySmall)
                            }
                            UserChatAccessState.LowReliability -> Text(
                                "El inicio de chats no está disponible mientras tu confiabilidad sea baja.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            is UserChatAccessState.Unavailable -> {
                                Text(chatAccess.message, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = onRetryChatAccess, enabled = !chatStarting) { Text("Reintentar") }
                            }
                            UserChatAccessState.Allowed -> Unit
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (state is StationDetailsState.Loaded && station.canStartChat == true && station.stationId != null &&
                chatAccess is UserChatAccessState.Allowed) {
                Button(onClick = { onStartChat(station) }, enabled = !chatStarting) {
                    Icon(Icons.Default.ChatBubble, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (chatStarting) "Abriendo chat..." else "Iniciar chat")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

@Composable
private fun StationDetailRow(icon: ImageVector, label: String, value: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
internal fun SendAlertDialog(
    selectedImage: String?,
    state: AlertSendState,
    locationAvailable: Boolean,
    cooldownRemainingMillis: Long,
    onPickImage: () -> Unit,
    onRemoveImage: () -> Unit,
    onDismiss: () -> Unit,
    onSend: () -> Unit
) {
    val sending = state is AlertSendState.Sending
    val error = state as? AlertSendState.Error
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !sending,
            dismissOnClickOutside = !sending
        ),
        shape = RoundedCornerShape(24.dp),
        icon = { DialogIcon(Icons.Default.NotificationsActive) },
        title = { Text(if (sending) "Enviando alerta" else "Enviar alerta", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Se registrará una alerta con tu ubicación. Puedes adjuntar una imagen de manera opcional.")

                if (selectedImage != null) {
                    Image(
                        painter = rememberAsyncImagePainter(selectedImage),
                        contentDescription = "Imagen adjunta a la alerta",
                        modifier = Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                    TextButton(
                        onClick = onRemoveImage,
                        enabled = !sending,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Quitar imagen")
                    }
                }

                OutlinedButton(
                    onClick = onPickImage,
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (selectedImage == null) "Adjuntar imagen (opcional)" else "Cambiar imagen")
                }

                if (cooldownRemainingMillis > 0L && !sending) {
                    Text("Puedes enviar otra alerta en ${formatAlertCooldown(cooldownRemainingMillis)}.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (!locationAvailable && !sending) {
                    Text(
                        "Todavía no se ha obtenido tu ubicación. Cierra este cuadro y pulsa Mi ubicación antes de enviar.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                error?.let {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(it.message, modifier = Modifier.padding(12.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                if (sending) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(if (selectedImage == null) "Enviando tu alerta…"
                             else "Enviando la alerta y la imagen…")
                    }
                }
            }
        },
        confirmButton = {
            // Ante un resultado incierto solo se permite cerrar; no invitar a
            // repetir inmediatamente un POST que pudo insertar la alerta.
            if (error?.deliveryUncertain != true) {
                Button(onClick = onSend, enabled = !sending && locationAvailable && cooldownRemainingMillis <= 0L) {
                    Text(if (sending) "Enviando…" else "Enviar alerta")
                }
            } else {
                Button(onClick = onDismiss) { Text("Entendido") }
            }
        },
        dismissButton = {
            if (error?.deliveryUncertain != true) {
                TextButton(onClick = onDismiss, enabled = !sending) { Text("Cancelar") }
            }
        }
    )
}

@Composable
internal fun AlertResultContent(result: AlertResultState) {
    val response = result.receipt
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Tu alerta fue registrada correctamente.")
        response.alertId?.let { Text("Alerta #$it", style = MaterialTheme.typography.labelMedium) }
        if (!response.responseWasReadable) {
            Text("No pudimos leer el detalle de la confirmación. Tu alerta ya está registrada.")
        }
        when (val phase = result.analysis) {
            AlertAnalysisState.NotRequired -> Text("Esta alerta no requiere análisis de imágenes.")
            AlertAnalysisState.Queued, AlertAnalysisState.Running -> {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text("Analizando la imagen y consultando consejos...")
                }
                Text("Puedes continuar en el mapa y abrir el resultado desde el botón de seguimiento de la alerta.",
                    style = MaterialTheme.typography.bodySmall)
            }
            is AlertAnalysisState.Unavailable -> Text(phase.message)
            is AlertAnalysisState.Complete -> {
                AlertTipsContent(phase.result)
                if (phase.result.allImagesFailed) {
                    Text("No se pudieron analizar las imágenes. Tu alerta sigue registrada.")
                }
                phase.result.errors.forEach { error ->
                    Text("Imagen ${error.imageIndex + 1}: ${error.error}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
                Text("Análisis de las imágenes", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text("Los porcentajes indican la confianza de la IA en cada detección.",
                    style = MaterialTheme.typography.bodySmall)
                AlertAnalysisContent(phase.result.forDisplay(response))
            }
        }
    }
}

@Composable
private fun DialogIcon(icon: ImageVector) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Icon(
            icon, contentDescription = null,
            modifier = Modifier.padding(14.dp).size(28.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}
