package com.example.ubicasure.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.example.ubicasure.R
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory

internal fun stationMarkerIcon(context: Context, police: Boolean, registered: Boolean): BitmapDescriptor {
    val baseResource = if (police) R.drawable.police_station else R.drawable.fire_station
    val drawable = ContextCompat.getDrawable(context, baseResource)
        ?.mutate() ?: return BitmapDescriptorFactory.defaultMarker(
            if (registered) BitmapDescriptorFactory.HUE_VIOLET else BitmapDescriptorFactory.HUE_RED
        )
    if (registered) DrawableCompat.setTint(drawable, Color.rgb(126, 63, 191))
    val width = (drawable.intrinsicWidth * 0.4f).toInt().coerceAtLeast(1)
    val height = (drawable.intrinsicHeight * 0.4f).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, width, height)
    drawable.draw(Canvas(bitmap))
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}
