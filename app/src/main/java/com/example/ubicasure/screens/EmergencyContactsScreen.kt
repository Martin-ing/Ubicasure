package com.example.ubicasure.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.ubicasure.models.LocalEmergencyContact
import com.example.ubicasure.models.normalizeContactNumber
import com.example.ubicasure.viewModels.EmergencyContactsViewModel

// Fuente: https://conred.gob.gt/numeros-de-emergencia/
private val emergencyContacts = listOf(
    LocalEmergencyContact("bomberos_voluntarios", "Bomberos Voluntarios", "122"),
    LocalEmergencyContact("bomberos_municipales", "Bomberos Municipales", "123"),
    LocalEmergencyContact("pnc", "Policía Nacional Civil", "110")
)

@Composable
fun EmergencyContactsScreen(
    navController: NavController,
    viewModel: EmergencyContactsViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val canEdit = !state.loading && !state.saving && state.error == null

    fun showError(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun openDialer(number: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            showError("No hay una aplicación de teléfono disponible.")
        } catch (_: SecurityException) {
            showError("No se pudo abrir el marcador.")
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Regresar al mapa")
                }
                Text("Teléfonos", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Text("Selecciona un contacto para abrir el número en la app de teléfono.",
                style = MaterialTheme.typography.bodyMedium)
        }
        item {
            Text("Emergencias", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
        }
        items(emergencyContacts, key = { "emergency_${it.id}" }) { contact ->
            PhoneContactCard(contact = contact, onDial = { openDialer(contact.number) })
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Mis contactos", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(
                    enabled = canEdit,
                    onClick = { editingId = null; showEditor = true }
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Agregar")
                }
            }
            Text("Se guardan solo en este teléfono.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.loading) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (state.error != null) {
            item {
                Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = viewModel::loadContacts) { Text("Reintentar") }
            }
        } else if (state.contacts.isEmpty()) {
            item { Text("Agrega un nombre y un número para tener tus contactos a mano.") }
        } else {
            items(state.contacts, key = { it.id }) { contact ->
                PhoneContactCard(
                    contact = contact,
                    onDial = { openDialer(contact.number) },
                    editable = true,
                    editingEnabled = canEdit,
                    onEdit = { editingId = contact.id; showEditor = true },
                    onDelete = { deletingId = contact.id }
                )
            }
        }
    }

    if (showEditor && !state.loading && state.error == null) {
        val contact = state.contacts.firstOrNull { it.id == editingId }
        ContactEditorDialog(
            contact = contact,
            saving = state.saving,
            onDismiss = { showEditor = false; editingId = null },
            onSave = { name, number ->
                viewModel.saveContact(editingId, name, number,
                    onSuccess = { showEditor = false; editingId = null },
                    onError = ::showError)
            }
        )
    }

    state.contacts.firstOrNull { it.id == deletingId }?.let { contact ->
        AlertDialog(
            onDismissRequest = { if (!state.saving) deletingId = null },
            title = { Text("Eliminar contacto") },
            text = { Text("¿Quieres eliminar a ${contact.name} de tus contactos?") },
            confirmButton = {
                TextButton(enabled = !state.saving, onClick = {
                    viewModel.deleteContact(contact.id,
                        onSuccess = { deletingId = null }, onError = ::showError)
                }) { Text("Eliminar") }
            },
            dismissButton = {
                TextButton(enabled = !state.saving, onClick = { deletingId = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun PhoneContactCard(
    contact: LocalEmergencyContact,
    onDial: () -> Unit,
    editable: Boolean = false,
    editingEnabled: Boolean = true,
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {}
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(contact.name, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(contact.number, style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onDial) {
                    Icon(Icons.Default.Phone, contentDescription = "Llamar a ${contact.name}",
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (editable) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = editingEnabled, onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Editar")
                    }
                    TextButton(enabled = editingEnabled, onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Eliminar")
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactEditorDialog(
    contact: LocalEmergencyContact?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by rememberSaveable(contact?.id) { mutableStateOf(contact?.name.orEmpty()) }
    var number by rememberSaveable(contact?.id) { mutableStateOf(contact?.number.orEmpty()) }
    var attemptedSave by rememberSaveable(contact?.id) { mutableStateOf(false) }
    val nameInvalid = name.isBlank()
    val numberInvalid = normalizeContactNumber(number) == null
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (contact == null) "Agregar contacto" else "Editar contacto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(100) },
                    label = { Text("Nombre") }, singleLine = true, enabled = !saving,
                    isError = attemptedSave && nameInvalid,
                    supportingText = { if (attemptedSave && nameInvalid) Text("Ingresa el nombre.") }
                )
                OutlinedTextField(
                    value = number, onValueChange = { number = it.take(40) },
                    label = { Text("Número de teléfono") }, singleLine = true, enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    isError = attemptedSave && numberInvalid,
                    supportingText = {
                        if (attemptedSave && numberInvalid) Text("Ingresa un número válido, por ejemplo +502 1234 5678.")
                    }
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                attemptedSave = true
                if (!nameInvalid && !numberInvalid) onSave(name, number)
            }) { Text(if (saving) "Guardando..." else "Guardar") }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
