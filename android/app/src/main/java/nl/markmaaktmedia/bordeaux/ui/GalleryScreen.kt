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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.MainViewModel
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.photo.Gallery
import nl.markmaaktmedia.bordeaux.photo.GalleryAccess
import nl.markmaaktmedia.bordeaux.photo.GalleryFilter
import nl.markmaaktmedia.bordeaux.photo.GalleryLayout
import nl.markmaaktmedia.bordeaux.photo.GalleryPhoto
import nl.markmaaktmedia.bordeaux.photo.GalleryRow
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
import nl.markmaaktmedia.bordeaux.ui.update.bordeauxUpdateStyle
import nl.markmaaktmedia.markupdate.ui.UpdateCard

/** What the gallery shows. Kept apart from where it comes from, so a screenshot test can draw it. */
data class GalleryUi(
    val access: GalleryAccess,
    val filter: GalleryFilter,
    /** Null while Android is still being asked. */
    val photos: List<GalleryPhoto>?,
    /** In the order tapped; also the photos in the editor's strip. */
    val chosen: List<Uri>,
    val max: Int = MainViewModel.MAX_PHOTOS,
    /** How many of the last ones chosen could not be read. */
    val unreadable: Int = 0,
    /** Asked and said no to for good: only the app settings can turn it on now. */
    val blocked: Boolean = false,
    /** Saved as they would be saved now: these get a tick. */
    val saved: Set<Uri> = emptySet(),
)

class GalleryActions(
    val ask: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val setFilter: (GalleryFilter) -> Unit = {},
    val toggle: (GalleryPhoto) -> Unit = {},
    /** Into the editor on this photo, with the rest of the tab to go through. */
    val open: (GalleryPhoto) -> Unit = {},
    val clear: () -> Unit = {},
    val next: () -> Unit = {},
    val systemPicker: () -> Unit = {},
)

/**
 * The Photos tab: the phone's photos in their real shape. A tap opens the editor on a photo with the rest of the tab in
 * its strip, so a whole tab of favourites can be gone through one by one (Mark, 2026-12-19); a long press starts
 * choosing several to save together, in the order tapped. Android's Photo Picker stays one tap away, for cloud photos
 * and for when access is not given.
 */
@Composable
fun GalleryScreen(
    chosen: List<Uri>,
    unreadable: Int,
    saved: Set<Uri>,
    /** The tab to start on, from Settings; null until it has been read. */
    start: GalleryFilter?,
    thumbs: ThumbSource,
    onOpen: (List<GalleryPhoto>, Uri) -> Unit,
    onToggle: (Uri) -> Unit,
    onClear: () -> Unit,
    onNext: () -> Unit,
    onSystemPicker: () -> Unit,
) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val haptics = LocalHapticFeedback.current
    var access by remember { mutableStateOf(Gallery.access(context)) }
    var blocked by remember { mutableStateOf(false) }
    // Follows the setting until a tab is tapped; null for a moment while the setting is read, so no other tab flashes by.
    var tapped by rememberSaveable { mutableStateOf<GalleryFilter?>(null) }
    val filter = tapped ?: start
    var refresh by remember { mutableIntStateOf(0) }

    // Asked without Android showing why to ask, in a row. A dialog closed without an answer counts once, so only the
    // second one in a row means Android no longer asks at all.
    var quiet by rememberSaveable { mutableIntStateOf(0) }
    var rationaleBefore by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = Gallery.access(context)
        val rationale = context.findActivity()?.shouldShowRequestPermissionRationale(android.Manifest.permission.READ_MEDIA_IMAGES) == true
        quiet = if (access == GalleryAccess.None && !rationale) quiet + 1 else 0
        // Said no after saying no before (Android stops asking then), or nothing happened twice: only the settings help.
        blocked = access == GalleryAccess.None && !rationale && (rationaleBefore || quiet >= 2)
        refresh++
    }
    // The guide asks to look again on every return: the person may have changed access or the photos meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = Gallery.access(context)
        refresh++
    }
    // A photo that could not be read drops out of the selection again; a buzz says that was not the finger.
    var seen by remember { mutableIntStateOf(unreadable) }
    LaunchedEffect(unreadable) {
        if (unreadable > seen) haptics.performHapticFeedback(HapticFeedbackType.Reject)
        seen = unreadable
    }

    // With the tab it belongs to: right after a tap on another tab the old photos still show for a moment.
    val loaded by produceState<Pair<GalleryFilter?, List<GalleryPhoto>>?>(null, access, filter, refresh) {
        if (access == GalleryAccess.None) {
            value = filter to emptyList()
            return@produceState
        }
        val chosenFilter = filter ?: return@produceState
        value = chosenFilter to withContext(Dispatchers.IO) { runCatching { Gallery.query(resolver, chosenFilter) }.getOrDefault(emptyList()) }
    }
    val photos = loaded?.second

    GalleryContent(
        ui = GalleryUi(access, filter ?: GalleryFilter.All, photos.takeIf { filter != null }, chosen, unreadable = unreadable, blocked = blocked, saved = saved),
        thumbs = thumbs,
        actions = GalleryActions(
            ask = {
                rationaleBefore = context.findActivity()?.shouldShowRequestPermissionRationale(android.Manifest.permission.READ_MEDIA_IMAGES) == true
                ask.launch(Gallery.permissions)
            },
            openSettings = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                runCatching { context.startActivity(intent) }
            },
            setFilter = { if (it != filter) tapped = it },
            toggle = { photo ->
                if (photo.uri in chosen || chosen.size < MainViewModel.MAX_PHOTOS) onToggle(photo.uri)
                else haptics.performHapticFeedback(HapticFeedbackType.Reject)
            },
            // Not with the previous tab's photos as the strip: that tap waits until the tab has loaded.
            open = { photo -> loaded?.takeIf { it.first == filter }?.let { onOpen(it.second, photo.uri) } },
            clear = onClear,
            next = onNext,
            systemPicker = onSystemPicker,
        ),
    )
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Room under the grid for the bar and the floating toolbar, so the last row can be scrolled clear of both. */
private val BottomRoom = 196.dp
/** Where the bar floats: just above the toolbar, like Keeper's. */
private val BarLift = 90.dp
/** Lifts a card in an empty tab to the middle of what the toolbar leaves free. */
private val EmptyLift = 96.dp

@Composable
fun GalleryContent(ui: GalleryUi, thumbs: ThumbSource, actions: GalleryActions) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                ScreenHeader(stringResource(R.string.app_name), stringResource(R.string.gallery_hint))
                UpdateCard(Modifier.padding(top = 4.dp, bottom = 8.dp), style = bordeauxUpdateStyle())
                if (ui.access != GalleryAccess.None) {
                    val names = mapOf(
                        GalleryFilter.All to stringResource(R.string.gallery_all),
                        GalleryFilter.Favourites to stringResource(R.string.gallery_favourites),
                        GalleryFilter.Camera to stringResource(R.string.gallery_camera),
                        GalleryFilter.Keeper to stringResource(R.string.gallery_keeper),
                    )
                    SegmentedPillRow(
                        GalleryFilter.entries, ui.filter, { names.getValue(it) }, actions.setFilter,
                        Modifier.padding(top = 4.dp, bottom = 4.dp).fillMaxWidth(), equalWidth = true,
                    )
                }
            }
            val photos = ui.photos
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    ui.access == GalleryAccess.None -> AccessCard(ui.blocked, actions)
                    photos == null -> PillSpinner(Modifier.align(Alignment.TopCenter).padding(32.dp))
                    photos.isEmpty() && ui.access == GalleryAccess.All -> Box(Modifier.padding(start = 20.dp, end = 20.dp, bottom = EmptyLift)) {
                        EmptyFilter(ui.filter, actions)
                    }
                    else -> Grid(ui, photos, thumbs, actions)
                }
            }
        }
        AnimatedVisibility(
            ui.chosen.isNotEmpty(),
            Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(BordeauxMotion.spatial()) { it / 2 } + fadeIn(BordeauxMotion.fadeSpec()),
            exit = slideOutVertically(BordeauxMotion.spatial()) { it / 2 } + fadeOut(BordeauxMotion.fadeSpec()),
        ) {
            ChosenBar(ui, actions, Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = BarLift))
        }
    }
}

/** How many are chosen, a way to start again, and on to the editor. */
@Composable
private fun ChosenBar(ui: GalleryUi, actions: GalleryActions, modifier: Modifier) {
    // Keeps its numbers while it slides away after the last photo is taken out.
    val last = remember { mutableIntStateOf(1) }
    if (ui.chosen.isNotEmpty()) last.intValue = ui.chosen.size
    val count = last.intValue
    val full = count >= ui.max
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BordeauxIconButton(
                BordeauxIcons.Close, stringResource(R.string.gallery_clear), actions.clear,
                background = MaterialTheme.colorScheme.surfaceContainerHighest, iconSize = 20,
            )
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                Text(
                    if (full) stringResource(R.string.gallery_full, ui.max) else stringResource(R.string.gallery_count, count, ui.max),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (full) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                if (ui.unreadable > 0) Text(
                    pluralStringResource(R.plurals.photos_unreadable, ui.unreadable, ui.unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                )
            }
            PrimaryPillButton(stringResource(R.string.gallery_next), actions.next, trailingIcon = BordeauxIcons.Forward)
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
            contentPadding = PaddingValues(start = SideMargin, end = SideMargin, top = 8.dp, bottom = BottomRoom),
            verticalArrangement = Arrangement.spacedBy(GAP.dp),
        ) {
            if (ui.access == GalleryAccess.Some) item(key = "partial") { PartialNote(actions.ask) }
            // With something chosen the bar says it; with nothing chosen there is no bar.
            if (ui.unreadable > 0 && ui.chosen.isEmpty()) item(key = "unreadable") {
                Text(
                    pluralStringResource(R.plurals.photos_unreadable, ui.unreadable, ui.unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                )
            }
            items(rows, key = { photos[it.start].uri.toString() }) { row -> PhotoRow(row, photos, ui, thumbs, actions) }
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
private fun PhotoRow(row: GalleryRow, photos: List<GalleryPhoto>, ui: GalleryUi, thumbs: ThumbSource, actions: GalleryActions) {
    val density = LocalDensity.current
    Row(Modifier.fillMaxWidth().height(row.height.dp), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
        for (i in row.start until row.end) {
            val photo = photos[i]
            val ratio = GalleryLayout.shownRatio(photo.ratio)
            val cell = if (row.full) Modifier.weight(ratio) else Modifier.width((ratio * row.height).dp)
            val px = with(density) { row.height.dp.roundToPx() }
            // Per photo, not per place in the row: a row keeps its key while the photos after its first one change,
            // and a cell that only got a new photo would keep the old thumbnail.
            key(photo.uri) { Cell(
                photo = photo,
                order = ui.chosen.indexOf(photo.uri),
                selecting = ui.chosen.isNotEmpty(),
                heart = ui.filter != GalleryFilter.Favourites && photo.favourite,
                saved = photo.uri in ui.saved,
                thumbs = thumbs,
                widthPx = (px * ratio).toInt(),
                heightPx = px,
                // While choosing, a tap chooses; otherwise it opens the photo, and a long press starts choosing.
                onClick = { if (ui.chosen.isEmpty()) actions.open(photo) else actions.toggle(photo) },
                onLongClick = { actions.toggle(photo) },
                modifier = cell.fillMaxHeight(),
            ) }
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
    saved: Boolean,
    thumbs: ThumbSource,
    widthPx: Int,
    heightPx: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val chosen = order >= 0
    // A fixed margin, not a scale: 86% of a panorama across the screen took a fifth of it away, of a portrait hardly anything.
    val inset: Dp by animateDpAsState(if (chosen) ChosenInset else 0.dp, BordeauxMotion.spatial(), label = "cellInset")
    val corner: Dp by animateDpAsState(if (chosen) ChosenShape else CellShape, BordeauxMotion.spatial(), label = "cellCorner")
    val image: ImageBitmap? by produceState(thumbs.cached(photo.uri)?.asImageBitmap(), photo.uri) {
        if (value == null) value = thumbs.load(photo.uri, widthPx, heightPx, photo.ratio.takeIf { photo.width > 0 && photo.height > 0 })?.asImageBitmap()
    }
    val label = stringResource(if (photo.favourite) R.string.gallery_photo_favourite else R.string.gallery_photo)
    val savedLabel = stringResource(R.string.gallery_saved)
    Box(modifier) {
        Box(
            Modifier.fillMaxSize()
                // The spring overshoots a little when a tap is undone at once; below zero Compose throws, so it stops at 0.
                .padding(inset.coerceAtLeast(0.dp))
                .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .semantics { contentDescription = label; selected = chosen; if (saved) stateDescription = savedLabel }
                .bouncyClickable(onLongClick = onLongClick, onClick = onClick),
        ) {
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (saved) SavedTick(Modifier.align(Alignment.BottomEnd).padding(6.dp))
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

/** Saved with what is set now: a white tick on the accent, small enough to leave the photo alone. */
@Composable
internal fun SavedTick(modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Box(
        modifier.size(size).background(MaterialTheme.colorScheme.primary, CircleShape).border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(BordeauxIcons.Check, null, Modifier.size(size * 0.62f), tint = Color.White)
    }
}

/** No access yet: why Bordeaux asks, the button that asks, and the way around it. */
@Composable
private fun AccessCard(blocked: Boolean, actions: GalleryActions) {
    Box(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = EmptyLift), contentAlignment = Alignment.Center) {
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
        GalleryFilter.Keeper -> R.string.gallery_none_keeper to R.string.gallery_none_keeper_body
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
