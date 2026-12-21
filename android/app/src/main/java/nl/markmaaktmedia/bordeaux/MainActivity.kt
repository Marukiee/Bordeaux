package nl.markmaaktmedia.bordeaux

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import nl.markmaaktmedia.bordeaux.ui.AppRoot
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxTheme
import nl.markmaaktmedia.bordeaux.ui.theme.collectAppearance

class MainActivity : ComponentActivity() {
    // The same model AppRoot gets from viewModel(): both ask this activity's store.
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Once per model: after a rotation the photos are already in the strip. Reopened from Recents, a share is
        // replayed with its read grant long gone, so that one is left alone.
        if (!vm.received) {
            vm.received = true
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) receive(intent)
        }
        setContent { BordeauxTheme(graph.prefs.appearance.collectAppearance()) { AppRoot(vm) } }
    }

    override fun onStop() {
        super.onStop()
        // Swiped away from Recents, the app gets no moment later on to write what was just set.
        graph.edits.flush()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /**
     * Photos shared from another app, such as Immich or the phone's gallery. That is the way in for favourites a
     * gallery app keeps to itself. The read grant comes with the intent and lasts while this activity does.
     */
    private fun receive(intent: Intent?) {
        val uris = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) vm.add(uris)
    }
}
