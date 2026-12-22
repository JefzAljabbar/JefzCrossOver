package com.rta.stereo

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Arah putaran tampilan RTA di layar potrait. */
object Rot { var rev by mutableStateOf(false) }

/** Isi diukur landscape lalu diputar 90 derajat; sentuhan ikut terputar. */
@Composable
fun Rotated(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().layout { m, c ->
        val p = m.measure(Constraints.fixed(c.maxHeight, c.maxWidth))
        layout(c.maxWidth, c.maxHeight) {
            p.placeWithLayer((c.maxWidth - p.width) / 2, (c.maxHeight - p.height) / 2) { rotationZ = if (Rot.rev) -90f else 90f }
        }
    }) { content() }
}

/** Menggantikan AlertDialog bawaan di paket ini supaya popup ikut diputar. */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null
) {
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false)) {
        Rotated {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismissRequest() } }, contentAlignment = Alignment.Center) {
                Surface(Modifier.padding(16.dp).widthIn(max = 520.dp).pointerInput(Unit) { detectTapGestures { } },
                    shape = RoundedCornerShape(22.dp), color = SURF, contentColor = Color.White) {
                    Column(Modifier.padding(18.dp)) {
                        if (title != null) { ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }; Spacer(Modifier.height(10.dp)) }
                        if (text != null) Box(Modifier.weight(1f, fill = false)) { text() }
                        Row(Modifier.align(Alignment.End)) { dismissButton?.invoke(); confirmButton() }
                    }
                }
            }
        }
    }
}
