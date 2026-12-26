package app.taskdav.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import app.taskdav.R
import app.taskdav.data.LocaleHelper
import app.taskdav.ui.theme.TypeColors
import kotlinx.coroutines.flow.first

/** Three big buttons: new task, new event, new note. */
class QuickCaptureWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val localized = LocaleHelper.wrap(context)
        val colors = WidgetTheme.colors(context)
        val task = actionStartActivity(WidgetIntents.newItem(context, "task"))
        val event = actionStartActivity(WidgetIntents.newItem(context, "event"))
        val note = actionStartActivity(WidgetIntents.newItem(context, "note"))
        val seed = (context.applicationContext as? app.taskdav.TaskDavApp)
            ?.let { runCatching { it.appearanceStore.seedColorArgb.first() }.getOrNull() }
            ?: app.taskdav.data.AppearanceStore.DEFAULT_SEED_COLOR
        val seedColor = androidx.compose.ui.graphics.Color(seed)
        val (tl, el, nl) = TypeColors.compute(seedColor, dark = false)
        val (td, ed, nd) = TypeColors.compute(seedColor, dark = true)
        provideContent {
            GlanceTheme {
                Row(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .cornerRadius(20.dp)
                        .background(colors.surface)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickButton(tl to td, "+ " + localized.getString(R.string.quick_task), task)
                    Spacer(GlanceModifier.width(6.dp))
                    QuickButton(el to ed, "+ " + localized.getString(R.string.quick_event), event)
                    Spacer(GlanceModifier.width(6.dp))
                    QuickButton(nl to nd, "+ " + localized.getString(R.string.quick_note), note)
                }
            }
        }
    }
}

@Composable
private fun androidx.glance.layout.RowScope.QuickButton(
    tone: Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color>,
    label: String,
    action: Action,
) {
    Box(
        modifier = GlanceModifier
            .defaultWeight()
            .fillMaxHeight()
            .cornerRadius(14.dp)
            .background(androidx.glance.color.ColorProvider(day = tone.first.copy(alpha = 0.16f), night = tone.second.copy(alpha = 0.22f)))
            .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = androidx.glance.color.ColorProvider(day = tone.first, night = tone.second),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
        )
    }
}

class QuickCaptureWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickCaptureWidget()
}
