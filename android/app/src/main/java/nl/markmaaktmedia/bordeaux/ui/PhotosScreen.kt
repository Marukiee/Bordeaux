package nl.markmaaktmedia.bordeaux.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.ExportState
import nl.markmaaktmedia.bordeaux.MainViewModel
import nl.markmaaktmedia.bordeaux.PhotosState
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.CarouselLayout
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.ExportSize
import nl.markmaaktmedia.bordeaux.border.Format
import nl.markmaaktmedia.bordeaux.border.SlideFit
import nl.markmaaktmedia.bordeaux.border.SlideJoin
import nl.markmaaktmedia.bordeaux.border.Placement
import nl.markmaaktmedia.bordeaux.border.Problem
import nl.markmaaktmedia.bordeaux.photo.PhotoProbe
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.ui.components.BordeauxErrorDialog
import nl.markmaaktmedia.bordeaux.ui.components.ContentRow
import nl.markmaaktmedia.bordeaux.ui.components.FrameMark
import nl.markmaaktmedia.bordeaux.ui.components.GroupedRow
import nl.markmaaktmedia.bordeaux.ui.components.PillSpinner
import nl.markmaaktmedia.bordeaux.ui.components.PrimaryPillButton
import nl.markmaaktmedia.bordeaux.ui.components.RowIcon
import nl.markmaaktmedia.bordeaux.ui.components.SecondaryPillButton
import nl.markmaaktmedia.bordeaux.ui.components.SectionHeader
import nl.markmaaktmedia.bordeaux.ui.components.SegmentedPillRow
import nl.markmaaktmedia.bordeaux.ui.components.SettingsGroup
import nl.markmaaktmedia.bordeaux.ui.components.bouncyClickable
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxMotion
import nl.markmaaktmedia.bordeaux.ui.update.bordeauxUpdateStyle
import nl.markmaaktmedia.markupdate.ui.UpdateCard
import kotlin.math.roundToInt

internal val PreviewShape = RoundedCornerShape(24.dp)
private val TileShape = RoundedCornerShape(16.dp)
internal val PhotoShape = RoundedCornerShape(2.dp)
internal val MiniShape = RoundedCornerShape(6.dp)
internal val SaveHeight = 52.dp
internal const val MIN_PREVIEW_RATIO = 0.8f
internal const val MAX_PREVIEW_RATIO = 1.9f

/**
 * Pick, adjust, save. The photo on screen is shown as it will be saved; a panorama can become a carousel. Save does
 * the photo on screen, Save all every photo in the strip with the same settings.
 */
@Composable
fun PhotosScreen(
    state: PhotosState,
    settings: ExportSettings,
    actions: PhotosActions,
    contentPadding: PaddingValues,
) {
    val current = state.current
    // Real HDR on the phone's screen only while an HDR photo is on it; the rest of the app stays in the normal mode.
    HdrWindow(enabled = current?.hdr == true)

    // The slider moves the preview at once and is saved when let go, so a drag is not a hundred writes.
    var fraction by remember(settings.fraction) { mutableFloatStateOf(settings.fraction) }
    val live = settings.copy(fraction = fraction)
    val slides = current?.let { state.slidesOf(it) } ?: 0
    val working = state.export is ExportState.Working

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader(stringResource(R.string.app_name), stringResource(R.string.photos_subtitle)) }
        item { UpdateCard(Modifier.padding(top = 4.dp), style = bordeauxUpdateStyle()) }
        if (state.photos.isEmpty() && state.loading == 0) {
            item { EmptyPick(actions.pick) }
        } else {
            item { Preview(current, live, slides) }
            item { Strip(state, actions.select, actions.pick) }
            if (state.unreadable > 0) item {
                Text(
                    pluralStringResource(R.plurals.photos_unreadable, state.unreadable, state.unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (current != null && CarouselLayout.isPanorama(current.width, current.height)) item(key = "panorama") {
                PanoramaControls(current, slides, live, actions)
            }
            item(key = "border") {
                BorderControls(
                    fraction = fraction,
                    onFraction = { fraction = it },
                    onFractionDone = { actions.setFraction(fraction) },
                    settings = live,
                    carousel = slides >= CarouselLayout.MIN_SLIDES,
                    actions = actions,
                )
            }
            if (current != null) item(key = "save") { SaveArea(state, current, live, actions) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryPillButton(stringResource(R.string.photos_remove), { actions.remove(state.selected) }, Modifier.weight(1f), icon = BordeauxIcons.Delete, enabled = !working)
                    SecondaryPillButton(stringResource(R.string.photos_clear), actions.clear, Modifier.weight(1f), icon = BordeauxIcons.Close, enabled = !working)
                }
            }
            item { NextStepNote() }
        }
    }

    val failed = state.export as? ExportState.Failed
    if (failed != null) {
        BordeauxErrorDialog(
            title = stringResource(R.string.export_failed),
            message = failed.message,
            onDismiss = actions.dismissError,
            confirmLabel = stringResource(R.string.generic_ok),
            copyLabel = stringResource(R.string.generic_copy),
        )
    }
}

/** Everything the Photos screen can ask for, in one place so the screen and its preview tests stay readable. */
class PhotosActions(
    val pick: () -> Unit = {},
    val select: (Int) -> Unit = {},
    val remove: (Int) -> Unit = {},
    val clear: () -> Unit = {},
    val setFraction: (Float) -> Unit = {},
    val setColour: (Int) -> Unit = {},
    val setSize: (ExportSize) -> Unit = {},
    val setFormat: (Format) -> Unit = {},
    val setSlides: (Int) -> Unit = {},
    val setFit: (SlideFit) -> Unit = {},
    val setJoin: (SlideJoin) -> Unit = {},
    val save: () -> Unit = {},
    val saveAll: () -> Unit = {},
    val dismissError: () -> Unit = {},
)

@Composable
private fun EmptyPick(onPick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(PreviewShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FrameMark(Modifier.padding(top = 4.dp, bottom = 4.dp))
        Text(stringResource(R.string.photos_empty_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.photos_empty_body, MainViewModel.MAX_PHOTOS),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        PrimaryPillButton(stringResource(R.string.photos_pick), onPick, Modifier.padding(top = 4.dp), icon = BordeauxIcons.Photos)
    }
}

@Composable
private fun Strip(state: PhotosState, onSelect: (Int) -> Unit, onPick: () -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(state.photos, key = { _, p -> p.uri.toString() }) { index, photo ->
            val selected = index == state.selected
            val ring by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                BordeauxMotion.colourSpec(), label = "ring",
            )
            // In its own shape, like the gallery, within limits so a panorama does not push the rest off the screen.
            val ratio = (photo.width.toFloat() / photo.height.coerceAtLeast(1)).coerceIn(0.6f, 2.4f)
            Box(
                Modifier.height(76.dp).width(76.dp * ratio).clip(TileShape).border(3.dp, ring, TileShape).background(MaterialTheme.colorScheme.surfaceContainer)
                    .bouncyClickable { onSelect(index) },
            ) {
                photo.thumb?.let { bitmap ->
                    val image = remember(bitmap) { bitmap.asImageBitmap() }
                    Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                if (photo.hdr) HdrBadge(Modifier.align(Alignment.BottomStart).padding(5.dp), large = false)
            }
        }
        items(state.loading) {
            Box(Modifier.size(76.dp).clip(TileShape).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                PillSpinner(size = 28.dp)
            }
        }
        if (state.photos.size + state.loading < MainViewModel.MAX_PHOTOS) item {
            Box(
                Modifier.size(76.dp).clip(TileShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).bouncyClickable(onClick = onPick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(BordeauxIcons.Add, stringResource(R.string.photos_add), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The small mark on a photo with a gain map. */
@Composable
fun HdrBadge(modifier: Modifier = Modifier, large: Boolean, checked: Boolean = false) {
    Text(
        if (checked) stringResource(R.string.export_hdr_badge) else stringResource(R.string.badge_hdr),
        style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 4.dp else 1.dp),
    )
}

/** What comes next. */
@Composable
private fun NextStepNote() {
    Text(
        stringResource(R.string.photos_next_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp).padding(horizontal = 4.dp),
    )
}

/**
 * Puts the window in HDR mode while [enabled]. Android only draws a gain map in HDR when the window asks for it; the
 * previous mode comes back when the photo goes, so a plain screen does not keep the panel in its brighter state.
 */
@Composable
fun HdrWindow(enabled: Boolean) {
    val window = (LocalView.current.context as? Activity)?.window
    DisposableEffect(enabled, window) {
        val before = window?.colorMode
        if (enabled && window != null) window.colorMode = ActivityInfo.COLOR_MODE_HDR
        onDispose { if (enabled && window != null && before != null) window.colorMode = before }
    }
}

/** "image/jpeg" as "JPEG", "image/heic" as "HEIC". */
internal fun formatType(mime: String): String = mime.substringAfter('/').uppercase().ifEmpty { "?" }
