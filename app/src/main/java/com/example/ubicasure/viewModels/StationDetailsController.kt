package com.example.ubicasure.viewModels

import com.example.ubicasure.api.StationHttpException
import com.example.ubicasure.models.Station
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed class StationDetailsState {
    object Idle : StationDetailsState()
    data class Loading(val marker: Station) : StationDetailsState()
    data class Loaded(val station: Station) : StationDetailsState()
    data class Error(val marker: Station, val message: String) : StationDetailsState()
}

class StationDetailsController(
    private val scope: CoroutineScope,
    private val load: suspend (Station) -> Station
) {
    private val _state = MutableStateFlow<StationDetailsState>(StationDetailsState.Idle)
    val state: StateFlow<StationDetailsState> = _state
    private var job: Job? = null
    private var generation = 0

    fun select(marker: Station) {
        job?.cancel()
        val current = ++generation
        _state.value = StationDetailsState.Loading(marker)
        job = scope.launch {
            try {
                val station = load(marker)
                if (current == generation) _state.value = StationDetailsState.Loaded(station)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (current == generation) _state.value = StationDetailsState.Error(marker, when {
                    error is StationHttpException && error.statusCode == 404 ->
                        "No se encontraron los detalles de esta estación."
                    error is IllegalArgumentException && marker.place_id.isNullOrBlank() ->
                        "Esta estación no incluye el identificador necesario para consultar sus detalles."
                    else -> "No se pudieron cargar los detalles. Revisa tu conexión e intenta de nuevo."
                })
            }
        }
    }

    fun retry() {
        when (val current = _state.value) {
            is StationDetailsState.Error -> select(current.marker)
            is StationDetailsState.Loaded -> select(current.station)
            else -> Unit
        }
    }

    fun dismiss() {
        generation++
        job?.cancel()
        _state.value = StationDetailsState.Idle
    }
}
