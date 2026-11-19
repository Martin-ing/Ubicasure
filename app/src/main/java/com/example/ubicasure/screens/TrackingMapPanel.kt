package com.example.ubicasure.screens

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.navigation.NavController
import com.example.ubicasure.tracking.MemberLocation
import com.example.ubicasure.tracking.TrackingOffer
import com.example.ubicasure.tracking.TrackingViewerState
import com.example.ubicasure.tracking.ViewingPhase
import com.example.ubicasure.viewModels.TrackingViewModel
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@Composable
fun ObserveTrackingMap(
    model: TrackingViewModel,
    navController: NavController,
    stationsLoadVersion: Int,
    hasOwnLocation: Boolean,
    hasLocationPermission: Boolean
) {
    val context = LocalContext.current
    val owner = remember(navController, context) {
        runCatching { navController.getBackStackEntry("map") as LifecycleOwner }.getOrNull()
            ?: generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<LifecycleOwner>().firstOrNull()
    }
    var resumed by remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    DisposableEffect(owner, model) {
        val observer = LifecycleEventObserver { _, _ ->
            val visible = owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
            resumed = visible
            if (!visible) model.hideMap()
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer); model.hideMap() }
    }
    LaunchedEffect(resumed, stationsLoadVersion) {
        if (resumed) model.showMap(stationsLoaded = stationsLoadVersion > 0) else model.hideMap()
    }
    // Following the member does not require access to the user's own GPS.
    // If stations cannot load without a fix, do not block discovery forever.
    LaunchedEffect(resumed, hasOwnLocation, hasLocationPermission) {
        if (resumed && (!hasOwnLocation || !hasLocationPermission)) {
            delay(5000L)
            model.allowLookup()
        }
    }
}

@Composable
fun TrackingMapPanel(
    state: TrackingViewerState,
    onWatch: (String) -> Unit,
    onStop: () -> Unit,
    onRefresh: () -> Unit,
    onCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.available.isEmpty() && state.selected == null && state.discoveryError == null) {
        if (state.checking) LinearProgressIndicator(modifier.fillMaxWidth())
        return
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, shadowElevation = 5.dp,
        color = if (state.phase == ViewingPhase.CONNECTION_LOST) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Seguimiento de tu alerta", fontWeight = FontWeight.Bold)
            if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.selected?.let { selected ->
                Text(when (state.phase) {
                    ViewingPhase.CONNECTING -> "Conectando con el miembro…"
                    ViewingPhase.WAITING_LOCATION -> "Esperando la ubicación del miembro…"
                    ViewingPhase.LIVE -> "Ubicación en tiempo real"
                    ViewingPhase.CONNECTION_LOST -> "Conexión perdida"
                    ViewingPhase.ENDED -> "Ubicación compartida finalizada"
                    else -> "Seguimiento disponible"
                }, fontWeight = FontWeight.SemiBold)
                Text("${selected.memberName} · ${selected.station}", style = MaterialTheme.typography.bodyMedium)
                Text("Alerta #${selected.alertId}", style = MaterialTheme.typography.bodySmall)
                state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                state.location?.let {
                    Text("Última actualización: ${DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it.receivedAtMs))}",
                        style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.phase == ViewingPhase.LIVE) TextButton(onClick = onCenter) { Text("Centrar") }
                    if (state.phase in setOf(ViewingPhase.LIVE, ViewingPhase.CONNECTING, ViewingPhase.WAITING_LOCATION)) {
                        TextButton(onClick = onStop) { Text("Dejar de ver") }
                    } else {
                        TextButton(onClick = onRefresh) { Text("Buscar de nuevo") }
                        TextButton(onClick = onStop) { Text("Cerrar aviso") }
                    }
                }
            }
            state.discoveryError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onRefresh, enabled = !state.checking) { Text("Reintentar búsqueda") }
            }
            state.available.filterNot {
                it.trackingId == state.selected?.trackingId && state.phase in setOf(ViewingPhase.CONNECTING, ViewingPhase.WAITING_LOCATION, ViewingPhase.LIVE)
            }.forEach { offer ->
                HorizontalDivider()
                Text("${offer.station} está atendiendo tu alerta #${offer.alertId}.", style = MaterialTheme.typography.bodyMedium)
                Text(offer.memberName, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { onWatch(offer.trackingId) }, modifier = Modifier.fillMaxWidth()) { Text("Ver ubicación del miembro") }
            }
        }
    }
}

@Composable
@GoogleMapComposable
fun TrackingMemberMarker(offer: TrackingOffer, location: MemberLocation) {
    val density = LocalContext.current.resources.displayMetrics.density
    val icon = remember(density) {
        val size = (24 * density).toInt().coerceAtLeast(12)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(size / 2f, size / 2f, size * .48f, paint)
        paint.color = android.graphics.Color.RED
        canvas.drawCircle(size / 2f, size / 2f, size * .36f, paint)
        BitmapDescriptorFactory.fromBitmap(bitmap)
    }
    val marker = remember(offer.trackingId) { MarkerState(LatLng(location.latitude, location.longitude)) }
    SideEffect { marker.position = LatLng(location.latitude, location.longitude) }
    Marker(state = marker, icon = icon, anchor = Offset(.5f, .5f), zIndex = 10f,
        title = offer.memberName, snippet = "${offer.station} · Alerta #${offer.alertId}")
}
