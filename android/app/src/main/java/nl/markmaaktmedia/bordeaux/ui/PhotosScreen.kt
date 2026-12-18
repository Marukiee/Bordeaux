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
import androidx.compose.runtime.mutableIntStateOf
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
import nl.markmaaktmedia.bordeaux.border.BorderLayout
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.ExportSize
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

private val PreviewShape = RoundedCornerShape(24.dp)
private val TileShape = RoundedCornerShape(16.dp)
private val PhotoShape = RoundedCornerShape(2.dp)
private val SaveHeight = 52.dp
private const val MIN_PREVIEW_RATIO = 0.8f
private const val MAX_PREVIEW_RATIO = 1.9f

/** Pick, adjust, save: one photo at a time for now, with its border shown as it will be saved. */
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
    var percent by remember(settings.fraction) { mutableIntStateOf((settings.fraction * 100).roundToInt()) }
    val live = settings.copy(fraction = percent / 100f)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader(stringResource(R.string.app_name), stringResource(R.string.photos_subtitle)) }
        item { UpdateCard(Modifier.padding(top = 4.dp), style = bordeauxUpdateStyle()) }
        if (state.photos.isEmpty() && state.loading == 0) {
            item { EmptyPick(actions.pick) }
        } else {
            item { Preview(current, live) }
            item { Strip(state, actions.select, actions.pick) }
            if (state.unreadable > 0) item {
                Text(
                    pluralStringResource(R.plurals.photos_unreadable, state.unreadable, state.unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            item {
                BorderControls(
                    percent = percent,
                    onPercent = { percent = it },
                    onPercentDone = { actions.setFraction(percent / 100f) },
                    settings = live,
                    actions = actions,
                )
            }
            if (current != null) item { SaveArea(current, state.export, live, actions.save) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryPillButton(stringResource(R.string.photos_remove), { actions.remove(state.selected) }, Modifier.weight(1f), icon = BordeauxIcons.Delete)
                    SecondaryPillButton(stringResource(R.string.photos_clear), actions.clear, Modifier.weight(1f), icon = BordeauxIcons.Close)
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
    val save: () -> Unit = {},
    val dismissError: () -> Unit = {},
)

/**
 * The chosen photo with its border, in the shape it will be saved. The border is drawn by Compose in the border colour;
 * on an HDR screen that is plain SDR white, which is exactly what the neutral gain map makes of it in the file.
 */
@Composable
private fun Preview(photo: PickedPhoto?, settings: ExportSettings) {
    val resolver = LocalContext.current.contentResolver
    val large: Bitmap? by produceState<Bitmap?>(null, photo?.uri) {
        value = null
        if (photo != null) value = withContext(Dispatchers.IO) { PhotoProbe.preview(resolver, photo.uri) }
    }
    val fraction by animateFloatAsState(settings.fraction, BordeauxMotion.spatial(), label = "fraction")
    val placement = photo?.let { BorderLayout.place(it.width, it.height, fraction, settings.size) }
    // The frame takes the result's shape, within limits so a panorama or a tall shot does not take over the screen.
    val target = placement?.let { (it.width.toFloat() / it.height).coerceIn(MIN_PREVIEW_RATIO, MAX_PREVIEW_RATIO) } ?: 1f
    val ratio by animateFloatAsState(target, BordeauxMotion.spatial(), label = "ratio")
    val colour by animateColorAsState(Color(settings.look.color), BordeauxMotion.colourSpec(), label = "borderColour")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(ratio).clip(PreviewShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val shown = large ?: photo?.thumb
            if (shown == null || placement == null) {
                PillSpinner()
            } else {
                BorderedPhoto(shown, placement, colour)
            }
            if (photo?.hdr == true) HdrBadge(Modifier.align(Alignment.TopStart), large = true)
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

/** [bitmap] where [placement] puts it, on a field of [colour] in the shape of the whole result. */
@Composable
private fun BorderedPhoto(bitmap: Bitmap, placement: Placement, colour: Color) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    BoxWithConstraints(
        Modifier.aspectRatio(placement.width.toFloat() / placement.height).shadow(6.dp, PhotoShape).background(colour),
    ) {
        val sx = maxWidth / placement.width
        val sy = maxHeight / placement.height
        Image(
            image, null,
            Modifier.offset(x = sx * placement.photoX, y = sy * placement.photoY).size(sx * placement.photoWidth, sy * placement.photoHeight),
            contentScale = ContentScale.FillBounds,
        )
    }
}

/** Width, colour and size of the border, right under the photo they change. */
@Composable
private fun BorderControls(percent: Int, onPercent: (Int) -> Unit, onPercentDone: () -> Unit, settings: ExportSettings, actions: PhotosActions) {
    Column {
        SectionHeader(stringResource(R.string.border_title), top = 4.dp)
        SettingsGroup {
            ContentRow(0, 3, BordeauxIcons.Border, stringResource(R.string.border_width)) {
                BorderWidthSlider(percent, onPercent, onPercentDone)
            }
            ContentRow(1, 3, BordeauxIcons.Fill, stringResource(R.string.border_colour)) {
                val names = mapOf(
                    android.graphics.Color.WHITE to stringResource(R.string.colour_white),
                    android.graphics.Color.BLACK to stringResource(R.string.colour_black),
                )
                SegmentedPillRow(names.keys.toList(), settings.look.color, { names.getValue(it) }, actions.setColour, equalWidth = true)
            }
            ContentRow(2, 3, BordeauxIcons.AspectRatio, stringResource(R.string.export_size)) {
                val names = mapOf(
                    ExportSize.Instagram to stringResource(R.string.size_instagram),
                    ExportSize.Full to stringResource(R.string.size_full),
                )
                SegmentedPillRow(ExportSize.entries, settings.size, { names.getValue(it) }, actions.setSize, equalWidth = true)
            }
        }
    }
}

/** 0 to 20% of the short side in whole steps, with a tick at each step and a firmer one at the ends. */
@Composable
private fun BorderWidthSlider(percent: Int, onChange: (Int) -> Unit, onFinished: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val max = (BorderLayout.MAX_FRACTION * 100).roundToInt()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.border_width_value, 0), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.border_width_value, percent), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(R.string.border_width_value, max), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = percent.toFloat(),
            onValueChange = {
                val value = it.roundToInt()
                if (value != percent) {
                    haptics.performHapticFeedback(if (value == 0 || value == max) HapticFeedbackType.SegmentTick else HapticFeedbackType.SegmentFrequentTick)
                    onChange(value)
                }
            },
            onValueChangeFinished = onFinished,
            valueRange = 0f..max.toFloat(),
            steps = max - 1,
        )
    }
}

/**
 * The Save button, and below it what came out: where it went and whether the HDR survived. The result only shows
 * while the photo and the settings are still the ones it was made with.
 */
@Composable
private fun SaveArea(photo: PickedPhoto, export: ExportState, settings: ExportSettings, onSave: () -> Unit) {
    val working = export is ExportState.Working
    val done = (export as? ExportState.Done)?.takeIf { it.source == photo.uri && it.settings == settings }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedContent(working, transitionSpec = { fadeIn(BordeauxMotion.fadeSpec()) togetherWith fadeOut(BordeauxMotion.fadeSpec()) }, label = "save") { busy ->
            if (busy) {
                Box(Modifier.fillMaxWidth().height(SaveHeight), contentAlignment = Alignment.Center) { PillSpinner(size = 28.dp) }
            } else {
                PrimaryPillButton(stringResource(R.string.export_save), onSave, Modifier.fillMaxWidth().height(SaveHeight), icon = BordeauxIcons.Save)
            }
        }
        AnimatedVisibility(done != null, enter = fadeIn(BordeauxMotion.fadeSpec()) + expandVertically(), exit = fadeOut(BordeauxMotion.fadeSpec()) + shrinkVertically()) {
            // Keeps the last result on screen while it animates away.
            val last = remember { mutableStateOf(done) }
            if (done != null) last.value = done
            last.value?.let { ResultCard(photo, it) }
        }
    }
}

@Composable
private fun ResultCard(photo: PickedPhoto, done: ExportState.Done) {
    val context = LocalContext.current
    val v = done.result.verification
    val colors = MaterialTheme.colorScheme
    val lines = buildList {
        when {
            !v.hdrExpected && photo.hdr && !done.settings.look.keepHdr -> add(R.string.export_sdr_chosen)
            !v.hdrExpected -> add(R.string.export_sdr_source)
            v.ok -> add(if (v.borderChecked) R.string.export_hdr_ok else R.string.export_hdr_ok_short)
        }
        v.problems.forEach {
            add(
                when (it) {
                    Problem.Unreadable, Problem.GainmapLost -> R.string.export_problem_lost
                    Problem.MetadataChanged -> R.string.export_problem_metadata
                    Problem.BorderNotNeutral -> R.string.export_problem_border
                    Problem.WrongSize -> R.string.export_problem_size
                },
            )
        }
    }
    GroupedRow(0, 1) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                when {
                    !v.ok -> RowIcon(BordeauxIcons.Error, tint = colors.onErrorContainer, container = colors.errorContainer)
                    v.hdrOk -> RowIcon(BordeauxIcons.Hdr, tint = colors.onPrimaryContainer, container = colors.primaryContainer)
                    else -> RowIcon(BordeauxIcons.Check)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.export_saved), style = MaterialTheme.typography.titleSmall)
                    Text(done.result.name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
                }
                if (v.hdrOk) HdrBadge(large = false, checked = true)
            }
            lines.forEach { line ->
                Text(
                    stringResource(line),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (line == R.string.export_problem_lost || line == R.string.export_problem_border) colors.error else colors.onSurfaceVariant,
                )
            }
            SecondaryPillButton(
                stringResource(R.string.export_open),
                {
                    val view = Intent(Intent.ACTION_VIEW).setDataAndType(done.result.uri, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(view) }
                },
                Modifier.fillMaxWidth(),
                icon = BordeauxIcons.OpenInNew,
            )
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

/** What comes next, until batch and sharing exist. */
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
