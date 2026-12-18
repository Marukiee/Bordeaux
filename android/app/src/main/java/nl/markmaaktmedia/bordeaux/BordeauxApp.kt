package nl.markmaaktmedia.bordeaux

import android.app.Application
import android.content.Context
import nl.markmaaktmedia.bordeaux.data.BordeauxPrefs
import nl.markmaaktmedia.markupdate.MarkUpdate
import nl.markmaaktmedia.markupdate.MarkUpdateConfig

/** De losse onderdelen van de app, op één plek, zoals in Tandem en Keeper. */
class Graph(context: Context) {
    val prefs = BordeauxPrefs(context)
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
