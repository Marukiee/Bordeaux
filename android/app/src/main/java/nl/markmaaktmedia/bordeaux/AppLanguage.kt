package nl.markmaaktmedia.bordeaux

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList

/**
 * De taal van de app. Standaard volgt Bordeaux de taal van de telefoon (anders dan Keeper, dat standaard Engels is); in Instellingen en in
 * Android's eigen app-taalkeuze is een andere te kiezen. AppCompatDelegate werkt hier niet, want MainActivity is geen AppCompatActivity.
 */
object AppLanguage {
    /** Een lege [tag] laat de app de telefoon weer volgen. */
    fun set(context: Context, tag: String) {
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    }

    /** De gekozen taal, of "" als de app de telefoon volgt. */
    fun chosen(context: Context): String {
        val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
        return if (locales.isEmpty) "" else locales[0].language
    }
}
