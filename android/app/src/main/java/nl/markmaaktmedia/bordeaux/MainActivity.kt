package nl.markmaaktmedia.bordeaux

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import nl.markmaaktmedia.bordeaux.ui.AppRoot
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxTheme
import nl.markmaaktmedia.bordeaux.ui.theme.collectAppearance

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BordeauxTheme(graph.prefs.appearance.collectAppearance()) { AppRoot() } }
    }
}
