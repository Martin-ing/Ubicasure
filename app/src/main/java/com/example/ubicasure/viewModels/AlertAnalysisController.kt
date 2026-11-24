package com.example.ubicasure.viewModels

import com.example.ubicasure.api.AlertHttpException
import com.example.ubicasure.models.AlertAnalysisResponse
import com.example.ubicasure.models.AlertResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

sealed class AlertAnalysisState {
    object NotRequired : AlertAnalysisState()
    object Queued : AlertAnalysisState()
    object Running : AlertAnalysisState()
    data class Complete(val result: AlertAnalysisResponse) : AlertAnalysisState()
    data class Unavailable(val message: String) : AlertAnalysisState()
}

data class AlertResultState(val receipt: AlertResponse, val analysis: AlertAnalysisState)

/** El análisis tiene su propio ciclo. Nunca cambia el éxito del registro de la alerta. */
class AlertAnalysisController(
    private val scope: CoroutineScope,
    private val analyze: suspend (Long) -> AlertAnalysisResponse
) {
    private val _state = MutableStateFlow<AlertResultState?>(null)
    val state: StateFlow<AlertResultState?> = _state
    private val phases = mutableMapOf<Long, AlertAnalysisState>()
    private val started = mutableSetOf<Long>()

    fun onAlertRegistered(receipt: AlertResponse) {
        val id = receipt.alertId?.takeIf { it > 0 }
        val initial = id?.let { phases[it] } ?: when {
            receipt.hasAnalysis -> AlertAnalysisState.Complete(AlertAnalysisResponse(id, receipt.analysis))
            receipt.analysisRequired == true && id != null -> AlertAnalysisState.Queued
            receipt.analysisRequired == true -> AlertAnalysisState.Unavailable(
                "La alerta fue registrada, pero falta su identificador para iniciar el análisis."
            )
            receipt.analysisRequired == false || (!receipt.imageWasAttached && receipt.images.isEmpty()) ->
                AlertAnalysisState.NotRequired
            else -> AlertAnalysisState.Unavailable(
                "La alerta fue registrada, pero la respuesta no indicó cómo iniciar su análisis."
            )
        }
        _state.value = AlertResultState(receipt, initial)
        if (id != null) phases[id] = initial
        if (id == null || initial !is AlertAnalysisState.Queued || !started.add(id)) return

        scope.launch {
            // Publicar la confirmación antes de iniciar la segunda solicitud.
            yield()
            update(id, AlertAnalysisState.Running)
            try {
                update(id, AlertAnalysisState.Complete(analyze(id)))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = when ((error as? AlertHttpException)?.statusCode) {
                    401, 403 -> "Tu alerta ya está registrada. No se pudo autorizar la consulta del análisis."
                    404 -> "Tu alerta ya está registrada. El servicio no encontró la alerta para analizarla."
                    409 -> "Tu alerta ya está registrada y está desactivada. No se puede analizar."
                    400 -> "Tu alerta ya está registrada. El servicio no pudo aceptar las imágenes para el análisis."
                    else -> "Tu alerta ya está registrada. No se pudo obtener el análisis y los consejos."
                }
                update(id, AlertAnalysisState.Unavailable(message))
            }
        }
    }

    private fun update(id: Long, phase: AlertAnalysisState) {
        phases[id] = phase
        val current = _state.value ?: return
        // Un resultado anterior no debe reemplazar una alerta enviada después.
        if (current.receipt.alertId == id) _state.value = current.copy(analysis = phase)
    }
}
