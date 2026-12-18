package nl.markmaaktmedia.bordeaux.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.MainViewModel
import nl.markmaaktmedia.bordeaux.PhotosState
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.photo.PhotoProbe
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.ui.components.FrameMark
import nl.markmaaktmedia.bordeaux.ui.components.PillSpinner
import nl.markmaaktmedia.bordeaux.ui.components.PrimaryPillButton
import nl.markmaaktmedia.bordeaux.ui.components.SecondaryPillButton
import nl.markmaaktmedia.bordeaux.ui.components.bouncyClickable
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxMotion
import nl.markmaaktmedia.bordeaux.ui.update.bordeauxUpdateStyle
import nl.markmaaktmedia.markupdate.ui.UpdateCard

private val PreviewShape = RoundedCornerShape(24.dp)
private val TileShape = RoundedCornerShape(16.dp)
private const val MIN_PREVIEW_RATIO = 0.8f
private const val MAX_PREVIEW_RATIO = 1.9f

/** Step one of the flow: choose photos, see which carry HDR. */
@Composable
fun PhotosScreen(
    state: PhotosState,
    onPick: () -> Unit,
    onSelect: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
    contentPadding: PaddingValues,
) {
    val current = state.current
    // Real HDR on the phone's screen only while an HDR photo is on it; the rest of the app stays in the normal mode.
    HdrWindow(enabled = current?.hdr == true)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader(stringResource(R.string.app_name), stringResource(R.string.photos_subtitle)) }
        item { UpdateCard(Modifier.padding(top = 4.dp), style = bordeauxUpdateStyle()) }
        if (state.photos.isEmpty() && state.loading == 0) {
            item { EmptyPick(onPick) }
        } else {
            item { Preview(current) }
            item { Strip(state, onSelect, onPick) }
            if (state.unreadable > 0) item {
                Text(
                    pluralStringResource(R.plurals.photos_unreadable, state.unreadable, state.unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryPillButton(stringResource(R.string.photos_remove), { onRemove(state.selected) }, Modifier.weight(1f), icon = BordeauxIcons.Delete)
                    SecondaryPillButton(stringResource(R.string.photos_clear), onClear, Modifier.weight(1f), icon = BordeauxIcons.Close)
                }
            }
            item { NextStepNote() }
        }
    }
}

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

/** The chosen photo, large, decoded at screen size with its gain map. Shows the thumbnail until that is ready. */
@Composable
private fun Preview(photo: PickedPhoto?) {
    val resolver = LocalContext.current.contentResolver
    val large: Bitmap? by produceState<Bitmap?>(null, photo?.uri) {
        value = null
        if (photo != null) value = withContext(Dispatchers.IO) { PhotoProbe.preview(resolver, photo.uri) }
    }
    // The frame takes the photo's own shape, within limits so a panorama or a tall shot does not take over the screen.
    val target = if (photo == null) 1f else (photo.width.toFloat() / photo.height).coerceIn(MIN_PREVIEW_RATIO, MAX_PREVIEW_RATIO)
    val ratio by animateFloatAsState(target, BordeauxMotion.spatial(), label = "ratio")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(ratio).clip(PreviewShape).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            val shown = large ?: photo?.thumb
            AnimatedContent(shown, transitionSpec = { fadeIn(BordeauxMotion.fadeSpec()) togetherWith fadeOut(BordeauxMotion.fadeSpec()) }, label = "preview") { bitmap ->
                if (bitmap == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PillSpinner() }
                } else {
                    val image = remember(bitmap) { bitmap.asImageBitmap() }
                    Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
            if (photo?.hdr == true) HdrBadge(Modifier.align(Alignment.TopStart).padding(14.dp), large = true)
        }
        if (photo != null) Text(
            stringResource(
                if (photo.hdr) R.string.photos_info_hdr else R.string.photos_info_sdr,
                photo.width, photo.height, formatType(photo.mimeType),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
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
            Box(
                Modifier.size(76.dp).clip(TileShape).border(3.dp, ring, TileShape).background(MaterialTheme.colorScheme.surfaceContainer)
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
                Modifier.size(76.dp).clip(TileShape).background(MaterialTheme.colorScheme.secondaryContainer).bouncyClickable(onClick = onPick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(BordeauxIcons.Add, stringResource(R.string.photos_add), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

/** The small mark on a photo with a gain map. */
@Composable
fun HdrBadge(modifier: Modifier = Modifier, large: Boolean) {
    Text(
        stringResource(R.string.badge_hdr),
        style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 4.dp else 1.dp),
    )
}

/** What comes next, until the border step exists. */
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
