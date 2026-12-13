package com.example.ubicasure.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.rememberAsyncImagePainter
import com.example.ubicasure.models.Message
import com.example.ubicasure.models.MessageTimeline
import com.example.ubicasure.viewModels.MessagesViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(chatId: String, usuario: String, senderName: String, onBack: () -> Unit,
    viewModel: MessagesViewModel = viewModel(), stationName: String = "Estación", lifecycle: Lifecycle? = null) {
    var messageText by rememberSaveable(chatId) { mutableStateOf("") }
    var selectedImage by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    var showHide by remember { mutableStateOf(false) }
    var expandedImage by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    var preparingImage by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var positioned by remember(chatId) { mutableStateOf(false) }
    val messages by viewModel.messages.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMsg by viewModel.errorMsg.collectAsState()
    val isSending by viewModel.isSending.collectAsState()
    val isHiding by viewModel.isHiding.collectAsState()
    val busy = isSending || isHiding || preparingImage
    val nearBottom by remember { derivedStateOf {
        val info = listState.layoutInfo
        info.totalItemsCount == 0 || (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 3
    } }

    ChatUpdatesEffect(chatId, lifecycle, { viewModel.loadMessages(chatId) }, viewModel::stopListening)

    fun showError(message: String) { scope.launch { snackbar.showSnackbar(message) } }
    fun sendText() {
        if (messageText.isBlank() || busy) return
        val draft = messageText
        viewModel.sendMessage(chatId, usuario, senderName, draft,
            onSuccess = { if (messageText == draft) messageText = "" }, onError = ::showError)
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedImage = uri?.toString()
    }

    // Solo seguir el final si el usuario ya estaba allí o acaba de enviar un mensaje.
    LaunchedEffect(chatId, messages.lastOrNull()?.id) {
        if (messages.isNotEmpty() && (!positioned || nearBottom || messages.last().sender == usuario)) {
            if (!positioned) listState.scrollToItem(messages.lastIndex)
            else listState.animateScrollToItem(messages.lastIndex)
            positioned = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stationName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Chat con la estación", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Regresar") }
                },
                actions = {
                    IconButton(onClick = { showHide = true }, enabled = !busy) {
                        Icon(Icons.Default.VisibilityOff, contentDescription = "Ocultar chat",
                            tint = MaterialTheme.colorScheme.error)
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp, shadowElevation = 2.dp) {
                Row(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextField(
                        value = messageText,
                        onValueChange = { messageText = it },
                        placeholder = { Text("Escribe un mensaje...") },
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp, max = 180.dp),
                        enabled = !isHiding,
                        singleLine = false, minLines = 1, maxLines = 6,
                        shape = RoundedCornerShape(28.dp),
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                        ),
                        trailingIcon = {
                            IconButton(onClick = {
                                try { pickImage.launch("image/*") }
                                catch (_: ActivityNotFoundException) { showError("No hay un selector de imágenes disponible.") }
                            }, enabled = !busy) {
                                Icon(Icons.Default.PhotoCamera, contentDescription = "Adjuntar imagen")
                            }
                        },
                        keyboardOptions = KeyboardOptions.Default.copy(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendText() })
                    )
                    FilledIconButton(onClick = { sendText() }, enabled = messageText.isNotBlank() && !busy,
                        shape = CircleShape, modifier = Modifier.padding(bottom = 4.dp).size(48.dp)) {
                        if (isSending) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.Send, contentDescription = "Enviar mensaje", modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (errorMsg != null) Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(errorMsg.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = viewModel::refreshMessages) { Text("Reintentar") }
                }
            }
            when {
                isLoading && messages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                messages.isEmpty() -> Column(Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Default.ChatBubble, contentDescription = null, modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(14.dp))
                    Text("Inicia la conversación", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Escribe un mensaje o comparte una imagen con la estación.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                }
                else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
                        if (index == 0 || MessageTimeline.dayKey(messages[index - 1].timestamp) !=
                            MessageTimeline.dayKey(message.timestamp)) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                                Surface(shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Text(MessageTimeline.dayLabel(message.timestamp),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        MessageBubble(message, isMine = message.sender == usuario,
                            onImageClick = { expandedImage = it })
                    }
                }
            }
        }
    }

    selectedImage?.let { image ->
        AlertDialog(
            onDismissRequest = { if (!busy) selectedImage = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Enviar imagen") },
            text = { Image(rememberAsyncImagePainter(image), contentDescription = "Vista previa de la imagen",
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 300.dp)
                    .clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit) },
            confirmButton = {
                Button(onClick = {
                    if (!busy) {
                        preparingImage = true
                        scope.launch {
                            var copiedFile: File? = null
                            var sentToViewModel = false
                            try {
                                val attachment = withContext(Dispatchers.IO) {
                                    val uri = Uri.parse(image)
                                    val resolver = context.contentResolver
                                    val mime = resolver.getType(uri)?.takeIf { it.startsWith("image/") }
                                        ?: throw IOException("No se pudo reconocer la imagen.")
                                    val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "img"
                                    val file = File.createTempFile("chat_", ".$extension", context.cacheDir)
                                    copiedFile = file
                                    try {
                                        val input = resolver.openInputStream(uri) ?: throw IOException("No se pudo abrir la imagen.")
                                        input.use { source -> file.outputStream().use { source.copyTo(it) } }
                                        if (file.length() == 0L) throw IOException("La imagen está vacía.")
                                        Pair(file, mime)
                                    } catch (error: Exception) { file.delete(); throw error }
                                }
                                viewModel.sendImage(chatId, usuario, senderName, attachment.first,
                                    onSuccess = { selectedImage = null }, onError = ::showError, mimeType = attachment.second)
                                sentToViewModel = true
                            } catch (error: CancellationException) { throw error }
                            catch (_: Exception) { showError("No se pudo leer la imagen. Vuelve a seleccionarla.") }
                            finally {
                                if (!sentToViewModel) copiedFile?.delete()
                                preparingImage = false
                            }
                        }
                    }
                }, enabled = !busy) { Text(if (busy) "Enviando..." else "Enviar imagen") }
            },
            dismissButton = { TextButton(onClick = { selectedImage = null }, enabled = !busy) { Text("Cancelar") } }
        )
    }

    expandedImage?.let { ZoomableImageDialog(it, onDismiss = { expandedImage = null }) }

    if (showHide) AlertDialog(
        onDismissRequest = { if (!isHiding) showHide = false },
        shape = RoundedCornerShape(24.dp),
        title = { Text("Ocultar chat") },
        text = { Text("Se ocultará solo de tu lista. El historial se conserva y la estación mantiene su conversación. Volverá a aparecer si recibes un mensaje o vuelves a iniciar el chat con esta estación.") },
        confirmButton = {
            TextButton(onClick = {
                viewModel.hideChat(chatId, onSuccess = onBack,
                    onError = { showHide = false; showError(it) })
            }, enabled = !isHiding) {
                Text(if (isHiding) "Ocultando..." else "Ocultar", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { showHide = false }, enabled = !isHiding) { Text("Cancelar") } }
    )
}

@Composable
private fun MessageBubble(message: Message, isMine: Boolean, onImageClick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val textColor = if (isMine) colors.onPrimaryContainer else colors.onSurface
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (isMine) Alignment.End else Alignment.Start) {
        Surface(color = if (isMine) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.6f),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp,
                bottomStart = if (isMine) 16.dp else 4.dp, bottomEnd = if (isMine) 4.dp else 16.dp),
            modifier = Modifier.widthIn(max = 320.dp)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isMine && message.senderName.isNotBlank()) Text(message.senderName,
                    color = colors.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                if (message.type.equals("Imagen", ignoreCase = true)) Image(rememberAsyncImagePainter(message.data),
                    contentDescription = "Abrir imagen", modifier = Modifier.width(260.dp).heightIn(min = 100.dp, max = 250.dp)
                        .clip(RoundedCornerShape(10.dp)).clickable { onImageClick(message.data) }, contentScale = ContentScale.Crop)
                else SelectionContainer { Text(message.data, color = textColor, style = MaterialTheme.typography.bodyMedium) }
                Text(MessageTimeline.timeLabel(message.timestamp), modifier = Modifier.align(Alignment.End),
                    color = textColor.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
