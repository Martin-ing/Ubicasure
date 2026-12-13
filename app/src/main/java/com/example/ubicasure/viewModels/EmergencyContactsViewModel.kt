package com.example.ubicasure.viewModels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ubicasure.api.LocalEmergencyContactsStore
import com.example.ubicasure.models.LocalEmergencyContact
import com.example.ubicasure.models.normalizeContactNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

data class LocalContactsState(
    val contacts: List<LocalEmergencyContact> = emptyList(),
    val loading: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null
)

class EmergencyContactsViewModel(application: Application) : AndroidViewModel(application) {
    private val store = LocalEmergencyContactsStore(application)
    private val _state = MutableStateFlow(LocalContactsState())
    val state: StateFlow<LocalContactsState> = _state

    init { loadContacts() }

    fun loadContacts() {
        if (_state.value.saving) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val contacts = withContext(Dispatchers.IO) { store.read() }
                _state.value = LocalContactsState(contacts = contacts, loading = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = _state.value.copy(loading = false,
                    error = "No se pudieron cargar tus contactos. Intenta de nuevo.")
            }
        }
    }

    fun saveContact(
        id: String?, name: String, number: String,
        onSuccess: () -> Unit, onError: (String) -> Unit
    ) {
        val cleanedName = name.trim()
        val cleanedNumber = normalizeContactNumber(number)
        if (cleanedName.isBlank() || cleanedName.length > 100 || cleanedNumber == null) {
            onError("Ingresa un nombre y un número de teléfono válido.")
            return
        }
        val current = _state.value
        if (id != null && current.contacts.none { it.id == id }) {
            onError("El contacto ya no está disponible.")
            return
        }
        val contact = LocalEmergencyContact(id ?: UUID.randomUUID().toString(), cleanedName, cleanedNumber)
        val updated = if (id == null) current.contacts + contact
            else current.contacts.map { if (it.id == id) contact else it }
        persist(updated, onSuccess, onError)
    }

    fun deleteContact(id: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        persist(_state.value.contacts.filterNot { it.id == id }, onSuccess, onError)
    }

    private fun persist(
        contacts: List<LocalEmergencyContact>,
        onSuccess: () -> Unit, onError: (String) -> Unit
    ) {
        val current = _state.value
        if (current.loading || current.saving || current.error != null) return
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            try {
                val sorted = contacts.sortedBy { it.name.lowercase(Locale.ROOT) }
                withContext(Dispatchers.IO) { store.write(sorted) }
                _state.value = current.copy(contacts = sorted, saving = false)
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = current.copy(saving = false)
                onError("No se pudieron guardar los cambios. Intenta de nuevo.")
            }
        }
    }
}
