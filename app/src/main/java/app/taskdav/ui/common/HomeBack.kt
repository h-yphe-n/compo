package app.taskdav.ui.common

import androidx.compose.runtime.compositionLocalOf

/**
 * The home screen stays composed underneath other pages so that going back is instant. While another page
 * covers it, the home screen's own back handlers must be off, otherwise they would swallow the back press.
 */
val LocalHomeBackEnabled = compositionLocalOf { true }
