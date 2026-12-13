package com.example.ubicasure.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import kotlin.math.max
import kotlin.math.min

@Composable
internal fun ZoomableImageDialog(imageUrl: String, onDismiss: () -> Unit) {
    var scale by remember(imageUrl) { mutableStateOf(1f) }
    var offset by remember(imageUrl) { mutableStateOf(Offset.Zero) }
    var viewport by remember(imageUrl) { mutableStateOf(IntSize.Zero) }
    val painter = rememberAsyncImagePainter(imageUrl)

    fun bounded(value: Offset, zoom: Float): Offset {
        val intrinsic = painter.intrinsicSize
        var width = viewport.width.toFloat()
        var height = viewport.height.toFloat()
        if (intrinsic.isSpecified && intrinsic.width.isFinite() && intrinsic.height.isFinite() && intrinsic.width > 0f && intrinsic.height > 0f) {
            val fit = min(width / intrinsic.width, height / intrinsic.height)
            width = intrinsic.width * fit
            height = intrinsic.height * fit
        }
        val x = max((width * zoom - viewport.width) / 2f, 0f)
        val y = max((height * zoom - viewport.height) / 2f, 0f)
        return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
    }

    fun zoomTo(value: Float, center: Offset = Offset(viewport.width / 2f, viewport.height / 2f)) {
        val next = value.coerceIn(1f, 5f)
        val imageCenter = Offset(viewport.width / 2f, viewport.height / 2f)
        val ratio = next / scale
        offset = bounded((offset + imageCenter - center) * ratio - (imageCenter - center), next)
        scale = next
    }

    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Imagen", modifier = Modifier.weight(1f).padding(start = 12.dp), color = Color.White)
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Cerrar imagen", tint = Color.White) }
            }
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { viewport = it }
                .pointerInput(imageUrl) {
                    detectTapGestures(onDoubleTap = { point -> zoomTo(if (scale > 1f) 1f else 2.5f, point) })
                }
                .pointerInput(imageUrl) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        if (zoom.isFinite() && zoom > 0f) {
                            zoomTo(scale * zoom, centroid)
                            offset = bounded(offset + pan, scale)
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                Image(painter, contentDescription = "Imagen ampliada", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    })
                when (painter.state) {
                    is AsyncImagePainter.State.Loading -> CircularProgressIndicator(color = Color.White)
                    is AsyncImagePainter.State.Error -> Text("No se pudo cargar esta imagen.", color = Color.White,
                        modifier = Modifier.padding(24.dp))
                    else -> Unit
                }
            }
        }
    }
}
