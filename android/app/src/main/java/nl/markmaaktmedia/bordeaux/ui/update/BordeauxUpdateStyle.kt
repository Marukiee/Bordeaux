package nl.markmaaktmedia.bordeaux.ui.update

import androidx.compose.runtime.Composable
import nl.markmaaktmedia.bordeaux.ui.theme.LocalBordeauxExtraColors
import nl.markmaaktmedia.markupdate.ui.UpdateCardStyle

/** What differs in Bordeaux on the shared update card (module markupdate): the green of the tick, as in Keeper. */
@Composable
fun bordeauxUpdateStyle() = UpdateCardStyle(successColor = LocalBordeauxExtraColors.current.charging)
