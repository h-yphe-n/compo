package app.taskdav.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

/**
 * Buttons of identical width. If every label fits on one line in an equal share of the available width,
 * they stand side by side; otherwise they are stacked, each as wide as the row.
 * [button] receives the index and the modifier to apply (weight or full width).
 */
@Composable
fun EqualWidthButtons(
    labels: List<String>,
    modifier: Modifier = Modifier,
    spacing: androidx.compose.ui.unit.Dp = 8.dp,
    button: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val share = (maxWidth - spacing * (labels.size - 1)) / labels.size
        val needed = labels.maxOf { with(density) { measurer.measure(it, style).size.width.toDp() } } + 24.dp
        if (needed <= share) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                labels.indices.forEach { i -> button(i, Modifier.weight(1f)) }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing)) {
                labels.indices.forEach { i -> button(i, Modifier.fillMaxWidth()) }
            }
        }
    }
}
