package nl.markmaaktmedia.bordeaux

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import nl.markmaaktmedia.bordeaux.data.BordeauxPrefs
import nl.markmaaktmedia.bordeaux.data.PhotoEditStore
import nl.markmaaktmedia.bordeaux.data.PhotoEdits
import nl.markmaaktmedia.markupdate.MarkUpdate
import nl.markmaaktmedia.markupdate.MarkUpdateConfig
import java.io.File

/** De losse onderdelen van de app, op één plek, zoals in Tandem en Keeper. */
class Graph(context: Context) {
    val prefs = BordeauxPrefs(context)
    // Werk dat een scherm overleeft, zoals de instellingen per foto wegschrijven als het laatste venster al dicht is.
    private val scope = CoroutineScope(SupervisorJob())
    // Eén exemplaar voor de hele app: delen opent een tweede venster, en met elk een eigen kopie overschreven ze elkaar.
    val edits = PhotoEdits(PhotoEditStore(File(context.filesDir, "edits.json")), scope)
    // De gedeelde updater (module markupdate). Hier opgezet, want de ontvanger van de installer gebruikt hetzelfde exemplaar.
    val updater = MarkUpdate.init(
        context,
        MarkUpdateConfig(
            owner = BuildConfig.GITHUB_OWNER, repo = BuildConfig.GITHUB_REPO, apkAsset = "Bordeaux.apk",
            currentVersion = BuildConfig.VERSION_NAME, appName = "Bordeaux", notificationIcon = R.drawable.ic_stat_bordeaux,
        ),
    )
}

class BordeauxApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
    }
}

val Context.graph: Graph
    get() = (applicationContext as BordeauxApp).graph
