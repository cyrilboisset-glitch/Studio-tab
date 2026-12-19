package com.studiotab.app.cast

import android.app.Presentation
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Fenêtre Compose affichée sur un second écran : le téléphone garde son propre écran, la télé montre autre chose. */
private class ComposePresentation(
    private val owner: ComponentActivity,
    display: Display,
    private val content: @Composable () -> Unit,
) : Presentation(owner, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = window?.decorView
        root?.setViewTreeLifecycleOwner(owner)
        root?.setViewTreeViewModelStoreOwner(owner)
        root?.setViewTreeSavedStateRegistryOwner(owner)
        val view = ComposeView(context)
        view.setContent(content)
        setContentView(view)
    }
}

/**
 * Montre [content] sur [display] tant que [enabled] est vrai. La fenêtre est fermée quand l'écran disparaît ou quand cet
 * effet quitte la composition ; [content] est relu à chaque changement, sans recréer la fenêtre.
 */
@Composable
fun TvPresentationEffect(display: Display?, enabled: Boolean, content: @Composable () -> Unit) {
    val activity = LocalContext.current.findComponentActivity()
    val latest by rememberUpdatedState(content)
    DisposableEffect(activity, display?.displayId, enabled) {
        var shown: ComposePresentation? = null
        if (activity != null && display != null && enabled) {
            val p = ComposePresentation(activity, display) { latest() }
            try {
                p.show()
                shown = p
            } catch (_: WindowManager.InvalidDisplayException) {
                // l'écran a disparu entre-temps
            }
        }
        onDispose { shown?.dismiss() }
    }
}

private fun Context.findComponentActivity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is ComponentActivity) return c
        c = c.baseContext
    }
    return null
}
