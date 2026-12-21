package nl.markmaaktmedia.bordeaux.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.Exporter
import nl.markmaaktmedia.bordeaux.border.HdrPreview
import nl.markmaaktmedia.bordeaux.border.Placement
import nl.markmaaktmedia.bordeaux.border.SlideJoin
import nl.markmaaktmedia.bordeaux.photo.PhotoProbe
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.ui.components.PillSpinner
import nl.markmaaktmedia.bordeaux.ui.components.bouncyClickable
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxMotion
import kotlin.math.roundToInt

/**
 * The chosen photo as it will be saved: one file, or the slides of a carousel to swipe through with the whole row of
 * them underneath. Drawn from the same placements the export uses, so what is shown is what is saved. The border is
 * drawn by Compose in the border colour; on an HDR screen that is plain SDR white, which is exactly what the neutral
 * gain map makes of it in the file.
 */
@Composable
internal fun Preview(photo: PickedPhoto?, settings: ExportSettings, slides: Int, failed: Boolean = false) {
    val resolver = LocalContext.current.contentResolver
    // Null while it is being read; a decode that gave nothing (out of memory, say) is a message, not an endless spinner.
    var unreadable by remember(photo?.uri) { mutableStateOf(false) }
    val large: Bitmap? by produceState<Bitmap?>(null, photo?.uri) {
        value = null
        if (photo != null) {
            value = withContext(PreviewDecode) { PhotoProbe.preview(resolver, photo.uri) }
            unreadable = value == null && photo.thumb == null
        }
    }
    val fraction by animateFloatAsState(settings.fraction, BordeauxMotion.spatial(), label = "fraction")
    val placements = photo?.let { Exporter.plan(it.width, it.height, settings.copy(fraction = fraction), slides).outputs }.orEmpty()
    // The frame takes the shape of one file, within limits so a panorama or a tall shot does not take over the screen.
    val target = placements.firstOrNull()?.let { (it.width.toFloat() / it.height).coerceIn(MIN_PREVIEW_RATIO, MAX_PREVIEW_RATIO) } ?: 1f
    val ratio by animateFloatAsState(target, BordeauxMotion.spatial(), label = "ratio")
    val colour by animateColorAsState(Color(settings.look.color), BordeauxMotion.colourSpec(), label = "borderColour")
    // HDR as it will be saved: the strength in the gain map, the border's glow on top. Off for a Story or at 0%.
    val hdrOn = settings.look.keepHdr && settings.hdrStrength > 0f && (placements.size > 1 || settings.format.keepsHdr)
    val strength = if (hdrOn) settings.hdrStrength else 0f
    val base = large ?: photo?.thumb
    val shown: Bitmap? by produceState(base, base, strength) {
        val b = base
        value = if (b == null || !b.hasGainmap() || strength >= 1f) b else withContext(PreviewWork) { HdrPreview.photo(b, strength) }
    }
    val glowPatch: Bitmap? by produceState<Bitmap?>(null, base, settings.look.color, settings.look.glow, strength) {
        val gainmap = base?.takeIf { it.hasGainmap() }?.gainmap
        value = gainmap?.let { HdrPreview.border(settings.look.color, it, settings.look.glow, strength) }
    }
    val image = remember(shown) { shown?.asImageBitmap() }
    val glow = remember(glowPatch) { glowPatch?.asImageBitmap() }
    val pager = rememberPagerState { placements.size.coerceAtLeast(1) }
    LaunchedEffect(photo?.uri) { pager.scrollToPage(0) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(ratio).clip(PreviewShape).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            when {
                (failed && photo == null) || (unreadable && image == null) -> Text(
                    stringResource(R.string.photos_unreadable_this),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(24.dp),
                )
                image == null || placements.isEmpty() -> PillSpinner()
                placements.size == 1 -> Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) { PlacedPhoto(image, placements[0], colour, glow = glow) }
                else -> HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 8.dp) { page ->
                    val placement = placements.getOrNull(page)
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        if (placement != null) PlacedPhoto(image, placement, colour, glow = glow)
                    }
                }
            }
        }
        if (image != null && placements.size > 1) SlideRow(image, placements, colour, glow, pager, settings.join)
        // HDR under the photo, not on it: a mark on the preview took room from the photo and the border.
        if (photo != null) Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (photo.hdr) Text(
                stringResource(R.string.badge_hdr),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(
                    if (photo.hdr) R.string.photos_info_hdr else R.string.photos_info_sdr,
                    photo.width, photo.height, formatType(photo.mimeType),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Every slide small and side by side, as they follow each other in the post. Seamless slides touch, so the panorama
 * reads as one; framed ones stand apart. The slide in the pager is lit, a tap on another goes there.
 */
@Composable
private fun SlideRow(image: ImageBitmap, placements: List<Placement>, colour: Color, glow: ImageBitmap?, pager: PagerState, join: SlideJoin) {
    val scope = rememberCoroutineScope()
    val gap = if (join == SlideJoin.Seamless) 2.dp else 6.dp
    // Small enough to read as a row of the whole post, narrower only when twenty of them need the room.
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
        placements.forEachIndexed { i, placement ->
            val current = pager.currentPage == i
            val alpha by animateFloatAsState(if (current) 1f else 0.45f, BordeauxMotion.fadeSpec(), label = "slideAlpha")
            val ring by animateColorAsState(
                if (current) MaterialTheme.colorScheme.primary else Color.Transparent, BordeauxMotion.colourSpec(), label = "slideRing",
            )
            val label = stringResource(R.string.slide_of, i + 1, placements.size)
            Box(
                Modifier.weight(1f, fill = false).widthIn(max = MiniWidth).border(2.dp, ring, MiniShape).padding(3.dp).alpha(alpha)
                    .semantics { contentDescription = label }
                    .bouncyClickable { scope.launch { pager.animateScrollToPage(i) } },
            ) {
                PlacedPhoto(image, placement, colour, shadow = false, glow = glow)
            }
        }
    }
}

private val MiniWidth = 64.dp

/** [image] where [placement] puts it, showing only through the placement's window, on a field of [colour]. */
@Composable
internal fun PlacedPhoto(
    image: ImageBitmap,
    placement: Placement,
    colour: Color,
    modifier: Modifier = Modifier,
    shadow: Boolean = true,
    /** The border colour with its HDR glow (see [HdrPreview.border]), stretched over the frame; null for a plain border. */
    glow: ImageBitmap? = null,
) {
    Canvas(
        modifier.aspectRatio(placement.width.toFloat() / placement.height)
            .then(if (shadow) Modifier.shadow(6.dp, PhotoShape) else Modifier)
            .background(colour),
    ) {
        if (glow != null) drawImage(
            glow,
            dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.None,
        )
        val s = size.width / placement.width
        val window = placement.window
        if (!window.isEmpty) clipRect(window.left * s, window.top * s, window.right * s, window.bottom * s) {
            drawImage(
                image,
                dstOffset = IntOffset((placement.photoX * s).roundToInt(), (placement.photoY * s).roundToInt()),
                dstSize = IntSize((placement.photoWidth * s).roundToInt().coerceAtLeast(1), (placement.photoHeight * s).roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

/**
 * One preview decode at a time. A decode cannot be stopped halfway, so tapping through a strip of 50 MP photos would
 * otherwise run them side by side; with one at a time, those already passed by are skipped before they start.
 */
private val PreviewDecode = Dispatchers.IO.limitedParallelism(1)

/** The same for the HDR strength: a drag asks for a new copy at every step, only the last one matters. */
private val PreviewWork = Dispatchers.Default.limitedParallelism(1)
