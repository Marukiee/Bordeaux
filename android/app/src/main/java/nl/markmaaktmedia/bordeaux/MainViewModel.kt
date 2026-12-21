package nl.markmaaktmedia.bordeaux

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.border.CarouselLayout
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.ExportSize
import nl.markmaaktmedia.bordeaux.border.Exported
import nl.markmaaktmedia.bordeaux.border.Exporter
import nl.markmaaktmedia.bordeaux.border.Format
import nl.markmaaktmedia.bordeaux.border.SlideFit
import nl.markmaaktmedia.bordeaux.border.SlideJoin
import nl.markmaaktmedia.bordeaux.data.ExportMark
import nl.markmaaktmedia.bordeaux.data.PhotoEdit
import nl.markmaaktmedia.bordeaux.data.edited
import nl.markmaaktmedia.bordeaux.photo.GalleryPhoto
import nl.markmaaktmedia.bordeaux.photo.PhotoProbe
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.photo.Probe

data class PhotosState(
    /** Chosen in the gallery to save together, in the order tapped. */
    val chosen: List<Uri> = emptyList(),
    /** How many of the last ones chosen Android could not read. */
    val unreadable: Int = 0,
    /** The editor is open. Otherwise the Photos tab is the gallery. */
    val editing: Boolean = false,
    /**
     * The editor goes through what was chosen, with Save all. Otherwise it goes through the gallery tab it was opened
     * from ([folder]), one photo at a time.
     */
    val batch: Boolean = false,
    /** The gallery tab the editor was opened from, in its order. */
    val folder: List<GalleryPhoto> = emptyList(),
    /** The photo on screen. */
    val at: Uri? = null,
    /** Photos read so far: their size, gain map and, for what was chosen, a small copy. */
    val read: Map<Uri, PickedPhoto> = emptyMap(),
    /** Opened in the editor but not readable. */
    val failed: Set<Uri> = emptySet(),
    /** What was chosen for each photo, kept between sessions. */
    val edits: Map<Uri, PhotoEdit> = emptyMap(),
    val export: ExportState = ExportState.Idle,
) {
    /** The editor's strip. Once per state: a tab can hold thousands of photos and the screen asks for it often. */
    val strip: List<Uri> by lazy { if (batch) chosen else folder.map { it.uri } }

    /** What Save all saves: everything chosen that has been read, in the order tapped. Nothing outside a batch. */
    val photos: List<PickedPhoto> get() = if (batch) chosen.mapNotNull { read[it] } else emptyList()

    /** Chosen but still being read; the strip shows a place for each. */
    val loading: Int get() = if (batch) chosen.count { it !in read } else 0

    val current: PickedPhoto? get() = at?.let { read[it] }

    fun slidesOf(uri: Uri): Int = edits[uri]?.slides ?: 0

    /** [defaults] with this photo's own HDR strength and border glow, where it has them. */
    fun settingsFor(uri: Uri?, defaults: ExportSettings): ExportSettings = uri?.let { edits[it] }?.applyTo(defaults) ?: defaults

    /** One photo read, or null when Android could not read it. One that was chosen drops out of the choice. */
    fun read(uri: Uri, photo: PickedPhoto?): PhotosState {
        // Read twice at once (opened, and chosen): the one without a small copy can finish last and must not lose it.
        val kept = if (photo != null && photo.thumb == null) photo.copy(thumb = read[uri]?.thumb) else photo
        if (kept != null) return copy(read = read + (uri to kept), failed = failed - uri)
        if (uri !in chosen) return copy(failed = failed + uri)
        // Out of the choice the same way as one taken out by hand: the next photo takes its place.
        return without(uri).copy(unreadable = unreadable + 1, failed = failed + uri)
    }

    /** Takes a photo out of what was chosen. In a batch with none left the gallery comes back. What was set for it stays. */
    fun without(uri: Uri): PhotosState {
        val i = chosen.indexOf(uri)
        if (i < 0) return this
        val left = chosen - uri
        // The photo on screen stays; when it was the one taken out, the next one moves into its place.
        val next = if (batch && at == uri) left.getOrNull(i.coerceAtMost(left.size - 1)) else at
        return copy(chosen = left, at = next, editing = editing && !(batch && left.isEmpty()), read = withoutThumbs(listOf(uri)))
    }

    /** Nothing chosen any more. A batch in the editor goes with it; going through a tab carries on. A save keeps going. */
    fun cleared(): PhotosState = copy(
        chosen = emptyList(), unreadable = 0, read = withoutThumbs(chosen), editing = editing && !batch,
        export = if (batch && export !is ExportState.Working) ExportState.Idle else export,
    )

    /** The small copies are only for the strip of what was chosen; 20 of them each time would add up over a day. */
    private fun withoutThumbs(uris: Collection<Uri>): Map<Uri, PickedPhoto> =
        read.mapValues { (uri, photo) -> if (uri in uris && photo.thumb != null) photo.copy(thumb = null) else photo }

    /** [uri]'s edit after [change]; one with nothing left in it goes. */
    fun edited(uri: Uri, change: (PhotoEdit) -> PhotoEdit): PhotosState = copy(edits = edits.edited(uri, change))

    /** What saving [photos] with [settings] would be, to compare with what was saved. */
    fun job(photos: List<PickedPhoto>, settings: ExportSettings) = ExportJob(
        photos.map { it.uri }, settings, photos.associate { it.uri to slidesOf(it.uri) },
        photos.associate { it.uri to settingsFor(it.uri, settings).let { s -> HdrChoice(s.hdrStrength, s.look.glow) } },
    )
}

/** The HDR strength and border glow one photo is saved with (0 to 1); null follows the settings. */
data class HdrChoice(val strength: Float? = null, val glow: Float? = null) {
    fun applyTo(d: ExportSettings) = d.copy(hdrStrength = strength ?: d.hdrStrength, look = d.look.copy(glow = glow ?: d.look.glow))
}

/**
 * Which photos were saved, with which settings, slide counts and HDR per photo. A result shows only while all of that
 * still holds.
 */
data class ExportJob(val sources: List<Uri>, val settings: ExportSettings, val slides: Map<Uri, Int>, val hdr: Map<Uri, HdrChoice> = emptyMap()) {
    /** The settings one photo is saved with. */
    fun settingsOf(uri: Uri): ExportSettings = hdr[uri]?.applyTo(settings) ?: settings
}

/** Saving one photo or all of them, one photo after the other. */
sealed interface ExportState {
    data object Idle : ExportState
    data class Working(val job: ExportJob, val done: Int) : ExportState
    data class Done(val job: ExportJob, val results: List<Exported>) : ExportState
    data class Failed(val message: String) : ExportState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.graph.prefs
    /** Shared by every window of the app (see [nl.markmaaktmedia.bordeaux.data.PhotoEdits]). */
    private val edits = app.graph.edits

    /** The export settings as saved; the screen shows and edits these. */
    val settings: StateFlow<ExportSettings> = prefs.export.stateIn(viewModelScope, SharingStarted.Eagerly, ExportSettings())

    /** Everything but the edits, which live in [edits]. */
    private val _state = MutableStateFlow(PhotosState())
    val state: StateFlow<PhotosState> = combine(_state, edits.edits) { s, e -> s.copy(edits = e) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, now())

    /** The state as it is this moment, edits included. */
    private fun now(): PhotosState = _state.value.copy(edits = edits.edits.value)

    /** The photos with a tick: saved, and nothing that changes the file has changed since. */
    val saved: StateFlow<Set<Uri>> = combine(edits.edits, settings) { edits, s ->
        edits.filterValues { it.isSaved(s) }.keys
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /**
     * The intent that started the window has been handled. Lives as long as the model: true after a rotation, so a
     * share is not added twice, and false again after Android stopped the app in the background, so it comes back.
     */
    var received = false

    // Two at a time: a 200 MP photo decodes to a small thumbnail, but the decoder still holds the source while it works.
    private val io = Dispatchers.IO.limitedParallelism(2)

    private val opened = Channel<Unit>(Channel.CONFLATED)

    /** Photos came in from outside the gallery, from Android's picker or a share: the Photos tab shows them. */
    val openEditor: Flow<Unit> = opened.receiveAsFlow()

    /** Adds what Android's picker or a share brought, in that order, and opens the editor on them. */
    fun add(uris: List<Uri>) {
        // The picker closed without a choice: nothing changes, also with photos chosen before.
        if (uris.isEmpty()) return
        val first = uris.firstOrNull { it !in _state.value.chosen } ?: uris.firstOrNull()
        choose(uris, newPick = true)
        if (_state.value.chosen.isEmpty()) return
        _state.update { it.copy(editing = true, batch = true, at = first?.takeIf { u -> u in it.chosen } ?: it.chosen.first()) }
        opened.trySend(Unit)
    }

    /** A tap while choosing, or a long press: chooses the photo to save with others, or takes it out again. */
    fun toggle(uri: Uri) {
        val s = _state.value
        if (uri in s.chosen) take(uri) else choose(listOf(uri), newPick = s.loading == 0)
    }

    /** A tap in the gallery: the editor on that photo, with the rest of [folder] in the strip to go through. */
    fun open(folder: List<GalleryPhoto>, uri: Uri) {
        _state.update { it.copy(editing = true, batch = false, folder = folder, at = uri) }
        readIfNeeded(uri)
    }

    /** Opens the editor on what was chosen, or goes back to the gallery. */
    fun edit(on: Boolean) = _state.update {
        if (on && it.chosen.isNotEmpty()) {
            it.copy(editing = true, batch = true, at = it.at?.takeIf { u -> u in it.chosen } ?: it.chosen.first())
        } else {
            it.copy(editing = false, unreadable = if (on) it.unreadable else 0)
        }
    }

    /**
     * Reads [uris] that are not chosen yet, up to [MAX_PHOTOS]. Each comes in on its own, so the strip fills while the
     * rest is still being read.
     */
    private fun choose(uris: List<Uri>, newPick: Boolean) {
        val s = _state.value
        val fresh = uris.distinct().filter { it !in s.chosen }.take((MAX_PHOTOS - s.chosen.size).coerceAtLeast(0))
        if (fresh.isEmpty()) return
        _state.update { it.copy(chosen = it.chosen + fresh, unreadable = if (newPick) 0 else it.unreadable) }
        // A photo read for the editor before has no small copy; one that is chosen needs it for the strip.
        for (uri in fresh) if (s.read[uri]?.thumb == null) probe(uri, keepThumb = true)
    }

    /** Reads the photo on screen when it has not been. Its neighbours wait until they are opened. */
    private fun readIfNeeded(uri: Uri) {
        if (uri !in _state.value.read) probe(uri, keepThumb = false)
    }

    private fun probe(uri: Uri, keepThumb: Boolean) {
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val probe = withContext(io) { PhotoProbe.probe(resolver, uri) }
            val found = (probe as? Probe.Ok)?.photo
            // Going through a whole tab, a small copy of every photo would add up; the strip has the gallery's own.
            val photo = if (keepThumb || found == null) found else found.copy(thumb = null).also { found.thumb?.recycle() }
            _state.update { it.read(uri, photo) }
        }
    }

    /** Puts the photo [uri] of the strip on screen. */
    fun select(uri: Uri) {
        if (uri !in _state.value.strip) return
        _state.update { it.copy(at = uri) }
        readIfNeeded(uri)
    }

    /** Takes the photo on screen out of what was chosen. */
    fun remove() {
        _state.value.at?.let { take(it) }
    }

    private fun take(uri: Uri) = _state.update { it.without(uri) }

    /** Cuts the current panorama into [count] slides, or keeps it one photo with 0. Kept for this photo. */
    fun setSlides(count: Int) {
        val photo = _state.value.current ?: return
        val max = CarouselLayout.maxSlides(photo.width, photo.height, settings.value.format)
        edits.update { e -> e.edited(photo.uri) { it.copy(slides = if (count < CarouselLayout.MIN_SLIDES) 0 else count.coerceAtMost(max)) } }
    }

    /** Nothing chosen any more. While Save all is busy it carries on, and no second save can start next to it. */
    fun clear() = _state.update { it.cleared() }

    /** The HDR strength of the photo on screen; the default again is no choice of its own. */
    fun setStrength(v: Float) = own { it.copy(strength = v.takeIf { v != settings.value.hdrStrength }) }

    /** How bright the border of the photo on screen is on an HDR screen; the default again is no choice of its own. */
    fun setGlow(v: Float) = own { it.copy(glow = v.takeIf { v != settings.value.look.glow }) }

    private fun own(change: (PhotoEdit) -> PhotoEdit) {
        val uri = _state.value.at ?: return
        edits.update { it.edited(uri, change) }
    }

    fun setDefaultStrength(v: Float) = viewModelScope.launch { prefs.setHdrStrength(v) }
    fun setDefaultGlow(v: Float) = viewModelScope.launch { prefs.setGlow(v) }

    fun setFraction(v: Float) = viewModelScope.launch { prefs.setFraction(v) }
    fun setColour(v: Int) = viewModelScope.launch { prefs.setColour(v) }
    fun setSize(v: ExportSize) = viewModelScope.launch { prefs.setSize(v) }
    fun setFormat(v: Format) = viewModelScope.launch { prefs.setFormat(v) }
    fun setFit(v: SlideFit) = viewModelScope.launch { prefs.setFit(v) }
    fun setJoin(v: SlideJoin) = viewModelScope.launch { prefs.setJoin(v) }

    /** Saves the photo on screen. */
    fun export() {
        val photo = _state.value.current ?: return
        run(listOf(photo))
    }

    /** Saves every chosen photo, each with what was set for it; panoramas as their carousel when one was chosen. */
    fun exportAll() = run(_state.value.photos)

    private fun run(photos: List<PickedPhoto>) {
        if (photos.isEmpty() || _state.value.export is ExportState.Working) return
        val job = now().job(photos, settings.value)
        _state.update { it.copy(export = ExportState.Working(job, 0)) }
        val app = getApplication<Application>()
        viewModelScope.launch {
            val results = ArrayList<Exported>()
            val outcome = try {
                photos.forEachIndexed { i, photo ->
                    val settings = job.settingsOf(photo.uri)
                    val slides = job.slides[photo.uri] ?: 0
                    val files = withContext(Dispatchers.Default) { Exporter.export(app, photo.uri, photo.width, photo.height, settings, slides) }
                    results += files
                    // Its tick: saved like this. It goes again when something that changes the file is changed. A file
                    // that did not come out as meant (gain map lost, say) gets none: the card says what went wrong.
                    if (files.all { it.verification.ok }) {
                        val mark = ExportMark.of(settings, slides, photo.hdr)
                        edits.update { e -> e.edited(photo.uri) { it.copy(saved = mark, hdr = photo.hdr) } }
                    }
                    _state.update { it.copy(export = ExportState.Working(job, i + 1)) }
                }
                ExportState.Done(job, results)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Out of memory included: a photo too large for this phone is a message, not a crash. What was saved stays.
                val message = e.message ?: e.javaClass.simpleName
                val at = (_state.value.export as? ExportState.Working)?.done ?: 0
                ExportState.Failed(if (photos.size > 1) "${at + 1} / ${photos.size}: $message" else message)
            }
            _state.update { it.copy(export = outcome) }
        }
    }

    fun dismissExportError() = _state.update { if (it.export is ExportState.Failed) it.copy(export = ExportState.Idle) else it }

    companion object {
        /** One batch, and also the length of an Instagram carousel. */
        const val MAX_PHOTOS = 20
    }
}
