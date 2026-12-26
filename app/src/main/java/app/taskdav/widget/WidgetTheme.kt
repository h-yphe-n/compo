package app.taskdav.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as GlanceColorProvider
import app.taskdav.TaskDavApp
import app.taskdav.data.AppearanceStore
import app.taskdav.ui.theme.schemesFromSeed
import kotlinx.coroutines.flow.first

data class WidgetColors(
    val primary: GlanceColorProvider,
    val onPrimary: GlanceColorProvider,
    val primaryContainer: GlanceColorProvider,
    val onPrimaryContainer: GlanceColorProvider,
    val surface: GlanceColorProvider,
    val onSurface: GlanceColorProvider,
    val onSurfaceVariant: GlanceColorProvider,
    val outlineVariant: GlanceColorProvider,
)

object WidgetTheme {
    suspend fun colors(context: Context): WidgetColors {
        val seedArgb = when (val app = context.applicationContext) {
            is TaskDavApp -> runCatching { app.appearanceStore.seedColorArgb.first() }
                .getOrDefault(AppearanceStore.DEFAULT_SEED_COLOR)
            else -> AppearanceStore.DEFAULT_SEED_COLOR
        }
        val (light, dark) = schemesFromSeed(Color(seedArgb))
        val mode = when (val app = context.applicationContext) {
            is TaskDavApp -> runCatching { app.appearanceStore.themeMode.first() }.getOrDefault("system")
            else -> "system"
        }
        // Forced light/dark: use the same colours for day and night
        fun cp(l: Color, d: Color) = when (mode) {
            "light" -> ColorProvider(day = l, night = l)
            "dark" -> ColorProvider(day = d, night = d)
            else -> ColorProvider(day = l, night = d)
        }
        return WidgetColors(
            primary = cp(light.primary, dark.primary),
            onPrimary = cp(light.onPrimary, dark.onPrimary),
            primaryContainer = cp(light.primaryContainer, dark.primaryContainer),
            onPrimaryContainer = cp(light.onPrimaryContainer, dark.onPrimaryContainer),
            surface = cp(light.surface, dark.surface),
            onSurface = cp(light.onSurface, dark.onSurface),
            onSurfaceVariant = cp(light.onSurfaceVariant, dark.onSurfaceVariant),
            outlineVariant = cp(light.outlineVariant, dark.outlineVariant),
        )
    }
}
