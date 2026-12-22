package com.studiotab.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.studiotab.app.ui.AppRoot
import com.studiotab.app.ui.StudioTabTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val container get() = (application as StudioTabApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Après une rotation, l'intent d'origine est rejoué : on ne le traite qu'au premier démarrage.
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            StudioTabTheme {
                AppRoot(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** La pédale Bluetooth envoie des touches : on les prend avant que les boutons de l'écran ne les reçoivent. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        container.pedal.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount) || super.dispatchKeyEvent(event)

    override fun onStart() {
        super.onStart()
        container.appVisible = true
    }

    override fun onStop() {
        container.appVisible = false
        super.onStop()
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                if (uri != null) viewModel.addUris(listOf(uri))
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                if (!uris.isNullOrEmpty()) viewModel.addUris(uris)
            }
        }
        intent.getStringExtra(EXTRA_OPEN)?.let { viewModel.requestNavigation(it) }
        // Évite de rejouer l'intent (rotation, retour au premier plan).
        intent.action = null
        intent.removeExtra(EXTRA_OPEN)
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_LIBRARY = "library"
        const val OPEN_INBOX = "inbox"
        const val OPEN_PLAYER = "player"
    }
}
