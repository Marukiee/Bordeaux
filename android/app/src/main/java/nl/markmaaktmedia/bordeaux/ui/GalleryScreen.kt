package nl.markmaaktmedia.bordeaux.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.photo.Gallery
import nl.markmaaktmedia.bordeaux.photo.GalleryAccess
import nl.markmaaktmedia.bordeaux.photo.GalleryFilter
import nl.markmaaktmedia.bordeaux.photo.GalleryLayout
import nl.markmaaktmedia.bordeaux.photo.GalleryPhoto
import nl.markmaaktmedia.bordeaux.photo.GalleryRow
import nl.markmaaktmedia.bordeaux.photo.MediaThumbs
import nl.markmaaktmedia.bordeaux.photo.ThumbSource
import nl.markmaaktmedia.bordeaux.ui.components.BordeauxIconButton
import nl.markmaaktmedia.bordeaux.ui.components.EmptyState
import nl.markmaaktmedia.bordeaux.ui.components.FrameMark
import nl.markmaaktmedia.bordeaux.ui.components.PillSpinner
import nl.markmaaktmedia.bordeaux.ui.components.PrimaryPillButton
import nl.markmaaktmedia.bordeaux.ui.components.SecondaryPillButton
import nl.markmaaktmedia.bordeaux.ui.components.SegmentedPillRow
import nl.markmaaktmedia.bordeaux.ui.components.bouncyClickable
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxMotion
import nl.markmaaktmedia.bordeaux.ui.theme.PillShape

/** What the gallery shows. Kept apart from where it comes from, so a screenshot test can draw it. */
data class GalleryUi(
    val access: GalleryAccess,
    val filter: GalleryFilter,
    /** Null while Android is still being asked. */
    val photos: List<GalleryPhoto>?,
    val selected: List<Uri>,
    /** How many more fit in the batch. */
    val room: Int,
    /** Asked and said no to for good: only the app settings can turn it on now. */
    val blocked: Boolean = false,
)

class GalleryActions(
    val close: () -> Unit = {},
    val ask: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val setFilter: (GalleryFilter) -> Unit = {},
    val toggle: (GalleryPhoto) -> Unit = {},
    val add: () -> Unit = {},
    val systemPicker: () -> Unit = {},
)

/**
 * Bordeaux's own photo picker: the phone's photos in their real shape, favourites first, chosen in the order tapped.
 * Android's Photo Picker stays one tap away, for cloud photos and for when access is not given.
 */
@Composable
fun GalleryScreen(room: Int, onAdd: (List<Uri>) -> Unit, onClose: () -> Unit, onSystemPicker: () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val haptics = LocalHapticFeedback.current
    val thumbs = remember(resolver) { MediaThumbs(resolver) }
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var blocked by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf<GalleryFilter?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(emptyList<Uri>()) }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = Gallery.access(context)
        // No dialog and no answer twice in a row means Android no longer asks: only the settings can help then.
        blocked = access == GalleryAccess.None &&
            context.findActivity()?.shouldShowRequestPermissionRationale(android.Manifest.permission.READ_MEDIA_IMAGES) == false
        refresh++
    }
    // The guide asks to look again on every return: the person may have changed access or the photos meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = Gallery.access(context)
        refresh++
    }

    val photos by produceState<List<GalleryPhoto>?>(null, access, filter, refresh) {
        if (access == GalleryAccess.None) {
            value = emptyList()
            return@produceState
        }
        val chosen = filter
        if (chosen == null) {
            // Favourites first, if Android knows of any; otherwise everything.
            val any = withContext(Dispatchers.IO) { runCatching { Gallery.query(resolver, GalleryFilter.Favourites, limit = 1) }.getOrNull() }
            filter = if (any.isNullOrEmpty()) GalleryFilter.All else GalleryFilter.Favourites
            return@produceState
        }
        value = withContext(Dispatchers.IO) { runCatching { Gallery.query(resolver, chosen) }.getOrDefault(emptyList()) }
    }

    GalleryContent(
        ui = GalleryUi(access, filter ?: GalleryFilter.Favourites, photos.takeIf { filter != null }, selected, room, blocked),
        thumbs = thumbs,
        actions = GalleryActions(
            close = onClose,
            ask = { ask.launch(Gallery.permissions) },
            openSettings = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                runCatching { context.startActivity(intent) }
            },
            setFilter = { if (it != filter) filter = it },
            toggle = { photo ->
                selected = when {
                    photo.uri in selected -> selected - photo.uri
                    selected.size < room -> selected + photo.uri
                    else -> {
                        haptics.performHapticFeedback(HapticFeedbackType.Reject)
                        selected
                    }
                }
            },
            add = { onAdd(selected) },
            systemPicker = onSystemPicker,
        ),
    )
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun GalleryContent(ui: GalleryUi, thumbs: ThumbSource, actions: GalleryActions) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            GalleryTop(ui, actions.close)
            if (ui.access != GalleryAccess.None) {
                val names = mapOf(
                    GalleryFilter.Favourites to stringResource(R.string.gallery_favourites),
                    GalleryFilter.Camera to stringResource(R.string.gallery_camera),
                    GalleryFilter.All to stringResource(R.string.gallery_all),
                )
                SegmentedPillRow(
                    GalleryFilter.entries, ui.filter, { names.getValue(it) }, actions.setFilter,
                    Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth(), equalWidth = true,
                )
            }
            val photos = ui.photos
            when {
                ui.access == GalleryAccess.None -> AccessCard(ui.blocked, actions)
                photos == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PillSpinner() }
                photos.isEmpty() && ui.access == GalleryAccess.All -> EmptyFilter(ui.filter, actions)
                else -> Grid(ui, photos, thumbs, actions)
            }
        }
        AnimatedVisibility(
            ui.selected.isNotEmpty(),
            Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(BordeauxMotion.spatial()) { it } + fadeIn(BordeauxMotion.fadeSpec()),
            exit = slideOutVertically(BordeauxMotion.spatial()) { it } + fadeOut(BordeauxMotion.fadeSpec()),
        ) {
            // Keeps its number while it slides away after the last photo is deselected.
            val last = remember { mutableStateOf(1) }
            if (ui.selected.isNotEmpty()) last.value = ui.selected.size
            PrimaryPillButton(
                pluralStringResource(R.plurals.gallery_add, last.value, last.value),
                actions.add,
                Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 16.dp).fillMaxWidth()
                    .height(SaveHeight).shadow(10.dp, PillShape),
                icon = BordeauxIcons.Add,
            )
        }
    }
}

@Composable
private fun GalleryTop(ui: GalleryUi, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BordeauxIconButton(BordeauxIcons.Close, stringResource(R.string.gallery_close), onClose)
        Text(stringResource(R.string.gallery_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
        if (ui.selected.isNotEmpty()) {
            val full = ui.selected.size >= ui.room
            Text(
                if (full) stringResource(R.string.gallery_full, ui.room) else stringResource(R.string.gallery_count, ui.selected.size, ui.room),
                style = MaterialTheme.typography.labelLarge,
                color = if (full) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val TARGET_ROW = 132f
private const val GAP = 3f
private val SideMargin = 12.dp

@Composable
private fun Grid(ui: GalleryUi, photos: List<GalleryPhoto>, thumbs: ThumbSource, actions: GalleryActions) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = (maxWidth - SideMargin * 2).value
        val rows = remember(photos, width) { GalleryLayout.rows(photos.map { it.ratio }, width, TARGET_ROW, GAP) }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = SideMargin, end = SideMargin, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(GAP.dp),
        ) {
            if (ui.access == GalleryAccess.Some) item(key = "partial") { PartialNote(actions.ask) }
            items(rows, key = { photos[it.start].uri.toString() }) { row -> PhotoRow(row, photos, ui, thumbs, actions.toggle) }
            item(key = "system") {
                SecondaryPillButton(
                    stringResource(R.string.gallery_system_picker), actions.systemPicker,
                    Modifier.fillMaxWidth().padding(top = 20.dp), icon = BordeauxIcons.Photos,
                )
            }
        }
    }
}

@Composable
private fun PhotoRow(row: GalleryRow, photos: List<GalleryPhoto>, ui: GalleryUi, thumbs: ThumbSource, onToggle: (GalleryPhoto) -> Unit) {
    val density = LocalDensity.current
    Row(Modifier.fillMaxWidth().height(row.height.dp), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
        for (i in row.start until row.end) {
            val photo = photos[i]
            val ratio = GalleryLayout.shownRatio(photo.ratio)
            val cell = if (row.full) Modifier.weight(ratio) else Modifier.width((ratio * row.height).dp)
            val px = with(density) { row.height.dp.roundToPx() }
            Cell(
                photo = photo,
                order = ui.selected.indexOf(photo.uri),
                selecting = ui.selected.isNotEmpty(),
                heart = ui.filter != GalleryFilter.Favourites && photo.favourite,
                thumbs = thumbs,
                widthPx = (px * ratio).toInt(),
                heightPx = px,
                onClick = { onToggle(photo) },
                modifier = cell.fillMaxHeight(),
            )
        }
    }
}

private val CellShape = 4.dp
private val ChosenShape = 14.dp
private val ChosenInset = 8.dp

@Composable
private fun Cell(
    photo: GalleryPhoto,
    order: Int,
    selecting: Boolean,
    heart: Boolean,
    thumbs: ThumbSource,
    widthPx: Int,
    heightPx: Int,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val chosen = order >= 0
    // A fixed margin, not a scale: 86% of a panorama across the screen took a fifth of it away, of a portrait hardly anything.
    val inset: Dp by animateDpAsState(if (chosen) ChosenInset else 0.dp, BordeauxMotion.spatial(), label = "cellInset")
    val corner: Dp by animateDpAsState(if (chosen) ChosenShape else CellShape, BordeauxMotion.spatial(), label = "cellCorner")
    val image: ImageBitmap? by produceState(thumbs.cached(photo.uri)?.asImageBitmap(), photo.uri) {
        if (value == null) value = thumbs.load(photo.uri, widthPx, heightPx)?.asImageBitmap()
    }
    val label = stringResource(if (photo.favourite) R.string.gallery_photo_favourite else R.string.gallery_photo)
    Box(modifier) {
        Box(
            Modifier.fillMaxSize()
                .padding(inset)
                .clip(RoundedCornerShape(corner))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .semantics { contentDescription = label; selected = chosen }
                .bouncyClickable(onClick = onClick),
        ) {
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (heart) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(6.dp).size(22.dp).background(Color.Black.copy(alpha = 0.32f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(BordeauxIcons.Favorite, null, Modifier.size(13.dp), tint = Color.White)
                }
            }
        }
        if (chosen) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).size(26.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape).border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("${order + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
            }
        } else if (selecting) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp)
                    .background(Color.Black.copy(alpha = 0.18f), CircleShape).border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape),
            )
        }
    }
}

/** No access yet: why Bordeaux asks, the button that asks, and the way around it. */
@Composable
private fun AccessCard(blocked: Boolean, actions: GalleryActions) {
    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().clip(PreviewShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FrameMark(Modifier.padding(vertical = 4.dp))
            Text(stringResource(R.string.gallery_access_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                stringResource(if (blocked) R.string.gallery_access_blocked else R.string.gallery_access_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            PrimaryPillButton(
                stringResource(if (blocked) R.string.gallery_access_settings else R.string.gallery_access_allow),
                if (blocked) actions.openSettings else actions.ask,
                Modifier.padding(top = 4.dp).fillMaxWidth(),
                icon = if (blocked) BordeauxIcons.Settings else BordeauxIcons.Photos,
            )
            SecondaryPillButton(stringResource(R.string.gallery_system_picker), actions.systemPicker, Modifier.fillMaxWidth())
        }
    }
}

/** Only some photos shared: say so, and let the person change which. */
@Composable
private fun PartialNote(onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.gallery_partial),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        PrimaryPillButton(stringResource(R.string.gallery_partial_change), onChange)
    }
}

/** An empty filter. For favourites that is honest about why: not every gallery app tells Android. */
@Composable
private fun EmptyFilter(filter: GalleryFilter, actions: GalleryActions) {
    val (title, body) = when (filter) {
        GalleryFilter.Favourites -> R.string.gallery_none_favourites to R.string.gallery_none_favourites_body
        GalleryFilter.Camera -> R.string.gallery_none_camera to R.string.gallery_none_camera_body
        GalleryFilter.All -> R.string.gallery_none to R.string.gallery_none_body
    }
    EmptyState(
        stringResource(title),
        stringResource(body),
        icon = if (filter == GalleryFilter.Favourites) BordeauxIcons.Favorite else BordeauxIcons.Photos,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (filter != GalleryFilter.All) PrimaryPillButton(stringResource(R.string.gallery_show_all), { actions.setFilter(GalleryFilter.All) })
            SecondaryPillButton(stringResource(R.string.gallery_system_picker), actions.systemPicker)
        }
    }
}
