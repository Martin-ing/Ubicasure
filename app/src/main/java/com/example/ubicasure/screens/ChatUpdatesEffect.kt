package com.example.ubicasure.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** Cada pantalla conserva sus escuchas solo mientras está visible. */
@Composable
internal fun ChatUpdatesEffect(key: String, lifecycle: Lifecycle?, onStart: () -> Unit, onStop: () -> Unit) {
    val start by rememberUpdatedState(onStart)
    val stop by rememberUpdatedState(onStop)
    DisposableEffect(key, lifecycle) {
        var active = false
        fun update() {
            val visible = lifecycle == null || lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (visible && !active) { active = true; start() }
            if (!visible && active) { active = false; stop() }
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycle?.addObserver(observer)
        update()
        onDispose {
            lifecycle?.removeObserver(observer)
            stop()
        }
    }
}
