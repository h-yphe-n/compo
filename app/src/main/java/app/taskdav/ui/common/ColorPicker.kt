package app.taskdav.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.taskdav.ui.theme.argbFromHsv
import app.taskdav.ui.theme.hexOf
import app.taskdav.ui.theme.hsvOf
import app.taskdav.ui.theme.parseHexColor

/**
 * Colour chooser: saturation/brightness square, hue bar and a hex field ("#RRGGBB").
 * [onChange] fires continuously while dragging, [onChangeFinished] when the finger lifts or a valid code is entered.
 */
@Composable
fun ColorPickerPanel(
    argb: Int,
    onChange: (Int) -> Unit,
    onChangeFinished: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var hsv by remember { mutableStateOf(hsvOf(argb)) }
    var hex by remember { mutableStateOf(hexOf(argb)) }
    var hexFocusedEdit by remember { mutableStateOf(false) }

    // Follow outside changes (e.g. reset), without fighting the user's own drag
    LaunchedEffect(argb) {
        if (argbFromHsv(hsv[0], hsv[1], hsv[2]) != argb) {
            hsv = hsvOf(argb)
        }
        if (!hexFocusedEdit) hex = hexOf(argb)
    }

    fun emit(h: Float, s: Float, v: Float, finished: Boolean) {
        hsv = floatArrayOf(h, s, v)
        val c = argbFromHsv(h, s, v)
        if (!hexFocusedEdit) hex = hexOf(c)
        onChange(c)
        if (finished) onChangeFinished(c)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val hueColor = Color(argbFromHsv(hsv[0], 1f, 1f))
        // Saturation (x) / brightness (y)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectTapGestures { o ->
                        emit(hsv[0], (o.x / size.width).coerceIn(0f, 1f), 1f - (o.y / size.height).coerceIn(0f, 1f), true)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { emit(hsv[0], hsv[1], hsv[2], true) },
                    ) { change, _ ->
                        change.consume()
                        emit(
                            hsv[0],
                            (change.position.x / size.width).coerceIn(0f, 1f),
                            1f - (change.position.y / size.height).coerceIn(0f, 1f),
                            false,
                        )
                    }
                },
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val c = Offset(hsv[1] * size.width, (1f - hsv[2]) * size.height)
                drawCircle(Color.White, radius = 10.dp.toPx(), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                drawCircle(Color.Black.copy(alpha = 0.35f), radius = 12.dp.toPx(), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
        }
        // Hue bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .pointerInput(Unit) {
                    detectTapGestures { o ->
                        emit((o.x / size.width).coerceIn(0f, 1f) * 360f, hsv[1], hsv[2], true)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(onDragEnd = { emit(hsv[0], hsv[1], hsv[2], true) }) { change, _ ->
                        change.consume()
                        emit((change.position.x / size.width).coerceIn(0f, 1f) * 360f, hsv[1], hsv[2], false)
                    }
                },
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val colors = (0..6).map { Color(argbFromHsv(it * 60f, 1f, 1f)) }
                drawRect(Brush.horizontalGradient(colors))
                val x = hsv[0] / 360f * size.width
                drawRect(
                    Color.White,
                    topLeft = Offset(x - 2.dp.toPx(), 0f),
                    size = Size(4.dp.toPx(), size.height),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(argbFromHsv(hsv[0], hsv[1], hsv[2])))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape),
            )
            OutlinedTextField(
                value = hex,
                onValueChange = { v ->
                    hexFocusedEdit = true
                    hex = v
                    parseHexColor(v)?.let { c ->
                        hsv = hsvOf(c)
                        onChange(c)
                        onChangeFinished(c)
                    }
                },
                modifier = Modifier.weight(1f),
                label = { Text("HTML #RRGGBB") },
                singleLine = true,
                isError = parseHexColor(hex) == null,
            )
        }
    }
}
