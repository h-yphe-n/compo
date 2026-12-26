package app.taskdav.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import app.taskdav.R
import app.taskdav.data.LocaleHelper
import app.taskdav.ui.theme.TypeColors
import kotlinx.coroutines.flow.first

/**
 * Four buttons for the home screen: quick add (opens a dialog), calendar, tasks, notes.
 * Wide widgets lay the buttons out in a row, tall ones in a column.
 */
class NavWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val localized = LocaleHelper.wrap(context)
        val colors = WidgetTheme.colors(context)
        val seed = (context.applicationContext as? app.taskdav.TaskDavApp)
            ?.let { runCatching { it.appearanceStore.seedColorArgb.first() }.getOrNull() }
            ?: app.taskdav.data.AppearanceStore.DEFAULT_SEED_COLOR
        val seedColor = Color(seed)
        val (tl, el, nl) = TypeColors.compute(seedColor, dark = false)
        val (td, ed, nd) = TypeColors.compute(seedColor, dark = true)

        val buttons = listOf(
            NavButton(R.drawable.ic_nav_add, localized.getString(R.string.widget_nav_quick), seedColor to seedColor, actionStartActivity(WidgetIntents.quickAdd(context))),
            NavButton(R.drawable.ic_nav_calendar, localized.getString(R.string.calendar_title), el to ed, actionStartActivity(WidgetIntents.openTabDistinct(context, "calendar"))),
            NavButton(R.drawable.ic_nav_tasks, localized.getString(R.string.quick_task), tl to td, actionStartActivity(WidgetIntents.openTabDistinct(context, "tasks"))),
            NavButton(R.drawable.ic_nav_notes, localized.getString(R.string.quick_note), nl to nd, actionStartActivity(WidgetIntents.openTabDistinct(context, "notes"))),
        )
        provideContent {
            GlanceTheme {
                val size: DpSize = LocalSize.current
                val horizontal = size.width >= size.height
                val base = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(20.dp)
                    .background(colors.surface)
                    .padding(6.dp)
                if (horizontal) {
                    Row(modifier = base, verticalAlignment = Alignment.CenterVertically) {
                        buttons.forEachIndexed { i, b ->
                            if (i > 0) Spacer(GlanceModifier.width(6.dp))
                            NavButtonH(b)
                        }
                    }
                } else {
                    Column(modifier = base, horizontalAlignment = Alignment.CenterHorizontally) {
                        buttons.forEachIndexed { i, b ->
                            if (i > 0) Spacer(GlanceModifier.height(6.dp))
                            NavButtonV(b)
                        }
                    }
                }
            }
        }
    }
}

private data class NavButton(
    val icon: Int,
    val description: String,
    val tone: Pair<Color, Color>,
    val action: Action,
)

@Composable
private fun NavIcon(b: NavButton, modifier: GlanceModifier, content: @Composable () -> Unit = {}) {
    Box(
        modifier = modifier
            .cornerRadius(14.dp)
            .background(ColorProvider(day = b.tone.first.copy(alpha = 0.16f), night = b.tone.second.copy(alpha = 0.22f)))
            .clickable(b.action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(b.icon),
            contentDescription = b.description,
            modifier = GlanceModifier.size(26.dp),
            colorFilter = ColorFilter.tint(ColorProvider(day = b.tone.first, night = b.tone.second)),
        )
        content()
    }
}

@Composable
private fun RowScope.NavButtonH(b: NavButton) {
    NavIcon(b, GlanceModifier.defaultWeight().fillMaxHeight())
}

@Composable
private fun ColumnScope.NavButtonV(b: NavButton) {
    NavIcon(b, GlanceModifier.defaultWeight().fillMaxWidth())
}

class NavWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NavWidget()
}
