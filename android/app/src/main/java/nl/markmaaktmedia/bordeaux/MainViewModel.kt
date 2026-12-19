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
import kotlinx.coroutines.flow.asStateFlow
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
import nl.markmaaktmedia.bordeaux.photo.PhotoProbe
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.photo.Probe

data class PhotosState(
    /** Everything chosen, in the order it was tapped: the photos below and those still being read. */
    val chosen: List<Uri> = emptyList(),
    val photos: List<PickedPhoto> = emptyList(),
    val selected: Int = 0,
    /** How many of the last pick Android could not read. */
    val unreadable: Int = 0,
    /** Panoramas cut into a carousel, with their number of slides. A photo that is not here is saved as one file. */
    val slides: Map<Uri, Int> = emptyMap(),
    /** HDR strength and border glow chosen for one photo. What is not here follows the defaults in Settings. */
    val hdr: Map<Uri, HdrChoice> = emptyMap(),
    val export: ExportState = ExportState.Idle,
    /** The editor is open. Otherwise the Photos tab is the gallery, where the photos are chosen. */
    val editing: Boolean = false,
) {
    /** Chosen but still being read; the strip shows a place for each. */
    val loading: Int get() = photos.mapTo(HashSet()) { it.uri }.let { read -> chosen.count { it !in read } }

    val current: PickedPhoto? get() = photos.getOrNull(selected)

    fun slidesOf(photo: PickedPhoto): Int = slides[photo.uri] ?: 0

    /** [defaults] with this photo's own HDR strength and border glow, where it has them. */
    fun settingsFor(photo: PickedPhoto?, defaults: ExportSettings): ExportSettings =
        photo?.let { hdr[it.uri] }?.applyTo(defaults) ?: defaults

    /** One chosen photo read, or null when Android could not read it. It takes its place in the order of tapping. */
    fun read(uri: Uri, photo: PickedPhoto?): PhotosState {
        // Taken out again while it was being read.
        if (uri !in chosen) return this
        if (photo == null) {
            val left = chosen - uri
            return copy(chosen = left, unreadable = unreadable + 1, editing = editing && left.isNotEmpty())
        }
        val on = current?.uri
        val read = (photos + photo).sortedBy { chosen.indexOf(it.uri) }
        return copy(photos = read, selected = read.indexOfFirst { it.uri == on }.coerceAtLeast(0))
    }

    /** Takes a photo out of the strip. With none left the gallery comes back. */
    fun without(uri: Uri): PhotosState {
        val on = current?.uri
        val left = photos.filter { it.uri != uri }
        val stillChosen = chosen - uri
        val at = left.indexOfFirst { it.uri == on }
        return copy(
            chosen = stillChosen,
            photos = left,
            // The photo on screen stays; when it was the one taken out, the next one moves into its place.
            selected = if (at >= 0) at else selected.coerceAtMost((left.size - 1).coerceAtLeast(0)),
            slides = slides - uri,
            hdr = hdr - uri,
            editing = editing && stillChosen.isNotEmpty(),
        )
    }

    /** What saving [photos] with [settings] would be, to compare with what was saved. */
    fun job(photos: List<PickedPhoto>, settings: ExportSettings) = ExportJob(
        photos.map { it.uri }, settings, photos.associate { it.uri to slidesOf(it) },
        photos.associate { it.uri to settingsFor(it, settings).let { s -> HdrChoice(s.hdrStrength, s.look.glow) } },
    )
}

/** A photo's own HDR strength and border glow (0 to 1); null follows the default. */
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

    /** The export settings as saved; the screen shows and edits these. */
    val settings: StateFlow<ExportSettings> = prefs.export.stateIn(viewModelScope, SharingStarted.Eagerly, ExportSettings())

    private val _state = MutableStateFlow(PhotosState())
    val state: StateFlow<PhotosState> = _state.asStateFlow()

    // Two at a time: a 200 MP photo decodes to a small thumbnail, but the decoder still holds the source while it works.
    private val io = Dispatchers.IO.limitedParallelism(2)

    private val opened = Channel<Unit>(Channel.CONFLATED)

    /** Photos came in from outside the gallery, from Android's picker or a share: the Photos tab shows them. */
    val openEditor: Flow<Unit> = opened.receiveAsFlow()

    /** Adds what Android's picker or a share brought, in that order, and opens the editor on them. */
    fun add(uris: List<Uri>) {
        choose(uris, newPick = true)
        if (_state.value.chosen.isEmpty()) return
        _state.update { it.copy(editing = true) }
        opened.trySend(Unit)
    }

    /** A tap in the gallery: chooses the photo, or takes it out again. */
    fun toggle(uri: Uri) {
        val s = _state.value
        if (uri in s.chosen) take(uri) else choose(listOf(uri), newPick = s.loading == 0)
    }

    /** Opens the editor on what was chosen, or goes back to the gallery. */
    fun edit(on: Boolean) = _state.update {
        it.copy(editing = on && it.chosen.isNotEmpty(), unreadable = if (on) it.unreadable else 0)
    }

    /**
     * Reads [uris] that are not chosen yet, up to [MAX_PHOTOS]. Each comes in on its own and takes its place in the
     * order of tapping, so the strip fills while the rest is still being read.
     */
    private fun choose(uris: List<Uri>, newPick: Boolean) {
        val s = _state.value
        val fresh = uris.distinct().filter { it !in s.chosen }.take((MAX_PHOTOS - s.chosen.size).coerceAtLeast(0))
        if (fresh.isEmpty()) return
        _state.update { it.copy(chosen = it.chosen + fresh, unreadable = if (newPick) 0 else it.unreadable) }
        val resolver = getApplication<Application>().contentResolver
        for (uri in fresh) viewModelScope.launch {
            val probe = withContext(io) { PhotoProbe.probe(resolver, uri) }
            _state.update { it.read(uri, (probe as? Probe.Ok)?.photo) }
        }
    }

    fun select(index: Int) = _state.update { it.copy(selected = index.coerceIn(0, (it.photos.size - 1).coerceAtLeast(0))) }

    fun remove(index: Int) {
        _state.value.photos.getOrNull(index)?.let { take(it.uri) }
    }

    private fun take(uri: Uri) = _state.update { it.without(uri) }

    /** Cuts the current panorama into [count] slides, or keeps it one photo with 0. */
    fun setSlides(count: Int) = _state.update { s ->
        val photo = s.current ?: return@update s
        val max = CarouselLayout.maxSlides(photo.width, photo.height, settings.value.format)
        s.copy(slides = if (count < CarouselLayout.MIN_SLIDES) s.slides - photo.uri else s.slides + (photo.uri to count.coerceAtMost(max)))
    }

    fun clear() = _state.update { PhotosState() }

    /** The HDR strength of the photo on screen; the default again is no choice of its own. */
    fun setStrength(v: Float) = own { it.copy(strength = v.takeIf { v != settings.value.hdrStrength }) }

    /** How bright the border of the photo on screen is on an HDR screen; the default again is no choice of its own. */
    fun setGlow(v: Float) = own { it.copy(glow = v.takeIf { v != settings.value.look.glow }) }

    private fun own(change: (HdrChoice) -> HdrChoice) = _state.update { s ->
        val uri = s.current?.uri ?: return@update s
        val next = change(s.hdr[uri] ?: HdrChoice())
        s.copy(hdr = if (next == HdrChoice()) s.hdr - uri else s.hdr + (uri to next))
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

    /** Saves every photo in the strip with the same settings; panoramas as their carousel when one was chosen. */
    fun exportAll() = run(_state.value.photos)

    private fun run(photos: List<PickedPhoto>) {
        if (photos.isEmpty() || _state.value.export is ExportState.Working) return
        val job = _state.value.job(photos, settings.value)
        _state.update { it.copy(export = ExportState.Working(job, 0)) }
        val app = getApplication<Application>()
        viewModelScope.launch {
            val results = ArrayList<Exported>()
            val outcome = try {
                photos.forEachIndexed { i, photo ->
                    results += withContext(Dispatchers.Default) {
                        Exporter.export(app, photo.uri, photo.width, photo.height, job.settingsOf(photo.uri), job.slides[photo.uri] ?: 0)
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
