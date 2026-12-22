package com.rta.stereo

import android.app.Activity
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay

/** Activity CrossOver bukan ComponentActivity, jadi Compose perlu pemilik siklus hidup sendiri. */
private class Owner : LifecycleOwner, SavedStateRegistryOwner {
    private val reg = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    init { saved.performRestore(null); reg.currentState = Lifecycle.State.RESUMED }
}

/** Grafik RTA asli yang diperkecil (hanya tampilan; mengedit titik lewat RTA penuh). */
fun miniRta(a: Activity): View {
    Rta.init(a)
    val root = a.window.decorView
    if (root.findViewTreeLifecycleOwner() == null) {
        val o = Owner()
        root.setViewTreeLifecycleOwner(o)
        root.setViewTreeSavedStateRegistryOwner(o)
    }
    return ComposeView(a).apply {
        setContent {
            val view = LocalView.current
            val tick = remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) {
                while (true) {
                    val seen = view.hasWindowFocus() && view.isShown && view.getGlobalVisibleRect(android.graphics.Rect())
                    Rta.visible("mini", seen)
                    if (seen) tick.intValue++
                    delay(if (seen) 50L else 500L)
                }
            }
            DisposableEffect(Unit) { onDispose { Rta.visible("mini", false) } }
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density * 0.6f, d.fontScale)) {
                val vs = remember { VS() }
                val tm = rememberTextMeasurer()
                Canvas(Modifier.fillMaxSize()) { drawAll(vs, tm, tick.intValue + Model.rev) }
            }
        }
    }
}
