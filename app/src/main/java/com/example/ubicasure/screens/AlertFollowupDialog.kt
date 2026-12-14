package com.example.ubicasure.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ubicasure.tracking.TrackingViewerState
import com.example.ubicasure.viewModels.AlertAnalysisState
import com.example.ubicasure.viewModels.AlertRecoveryState
import com.example.ubicasure.viewModels.AlertResultState

@Composable
internal fun AlertFollowupDialog(
    tracking: TrackingViewerState,
    result: AlertResultState?,
    recovery: AlertRecoveryState,
    onRefreshAnalysis: () -> Unit,
    initialTab: Int,
    justSent: Boolean,
    onDismiss: () -> Unit,
    onWatch: (String) -> Unit,
    onStop: () -> Unit,
    onRefresh: () -> Unit,
    onCenter: () -> Unit
) {
    var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab.coerceIn(0, 1)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(if (justSent) "Alerta enviada" else "Seguimiento de la alerta", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 },
                        text = { Text("Ubicación") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 },
                        text = { Text("Análisis y consejos") })
                }
                key(selectedTab) {
                    Column(
                        modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (selectedTab == 0) {
                            if (tracking.available.isEmpty() && tracking.selected == null &&
                                tracking.discoveryError == null && !tracking.checking) {
                                Text("Todavía no hay un miembro compartiendo su ubicación para tus alertas.")
                                OutlinedButton(onClick = onRefresh) { Text("Actualizar seguimiento") }
                            } else {
                                TrackingMapPanel(tracking, onWatch, onStop, onRefresh, onCenter)
                            }
                        } else {
                            if (result != null) {
                                AlertResultContent(result)
                            } else {
                                Text(when (recovery) {
                                    AlertRecoveryState.Loading -> "Recuperando el análisis de tu última alerta…"
                                    AlertRecoveryState.Unavailable -> "No se pudo recuperar el análisis. Revisa tu conexión."
                                    AlertRecoveryState.Idle -> "Aquí aparecerán el análisis y los consejos de tu última alerta."
                                })
                            }

                            val analysis = result?.analysis
                            val tipsUnavailable = (analysis as? AlertAnalysisState.Complete)
                                ?.result?.tipsStatus == "unavailable"
                            if (recovery != AlertRecoveryState.Loading &&
                                (result == null || analysis is AlertAnalysisState.Unavailable || tipsUnavailable)) {
                                OutlinedButton(onClick = onRefreshAnalysis) { Text("Volver a consultar") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Volver al mapa") } }
    )
}
