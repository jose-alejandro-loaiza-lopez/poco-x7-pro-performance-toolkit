package com.josefo.rodincontrol.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Starts a collector when the destination is STARTED and stops it on ON_STOP,
 * so root polling never keeps running while the screen is in the background.
 */
@Composable
fun OnLifecycleStart(
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val owner = LocalLifecycleOwner.current
    val currentOnStart by rememberUpdatedState(onStart)
    val currentOnStop by rememberUpdatedState(onStop)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> currentOnStart()
                Lifecycle.Event.ON_STOP -> currentOnStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            currentOnStart()
        }
        onDispose {
            owner.lifecycle.removeObserver(observer)
            currentOnStop()
        }
    }
}
