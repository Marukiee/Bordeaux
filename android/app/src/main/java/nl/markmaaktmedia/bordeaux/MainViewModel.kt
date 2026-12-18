package nl.markmaaktmedia.bordeaux

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val photos: List<PickedPhoto> = emptyList(),
    val selected: Int = 0,
    /** Photos are being read; the strip shows a place for each. */
    val loading: Int = 0,
    /** How many of the last pick Android could not read. */
    val unreadable: Int = 0,
    /** Panoramas cut into a carousel, with their number of slides. A photo that is not here is saved as one file. */
    val slides: Map<Uri, Int> = emptyMap(),
    val export: ExportState = ExportState.Idle,
) {
    val current: PickedPhoto? get() = photos.getOrNull(selected)

    fun slidesOf(photo: PickedPhoto): Int = slides[photo.uri] ?: 0

    /** What saving [photos] with [settings] would be, to compare with what was saved. */
    fun job(photos: List<PickedPhoto>, settings: ExportSettings) =
        ExportJob(photos.map { it.uri }, settings, photos.associate { it.uri to slidesOf(it) })
}

/** Which photos were saved, with which settings and slide counts. A result shows only while all of that still holds. */
data class ExportJob(val sources: List<Uri>, val settings: ExportSettings, val slides: Map<Uri, Int>)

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

    /** Adds what the picker returned, in the order it returned them, up to [MAX_PHOTOS]. A photo that is already there is skipped. */
    fun add(uris: List<Uri>) {
        val known = _state.value.photos.map { it.uri }.toSet()
        val room = MAX_PHOTOS - _state.value.photos.size
        val fresh = uris.distinct().filter { it !in known }.take(room.coerceAtLeast(0))
        if (fresh.isEmpty()) return
        _state.update { it.copy(loading = it.loading + fresh.size, unreadable = 0) }
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val probes = fresh.map { uri -> async(io) { PhotoProbe.probe(resolver, uri) } }.awaitAll()
            val ok = probes.filterIsInstance<Probe.Ok>().map { it.photo }
            _state.update { s ->
                val wasEmpty = s.photos.isEmpty()
                s.copy(
                    photos = s.photos + ok,
                    selected = if (wasEmpty) 0 else s.selected,
                    loading = (s.loading - fresh.size).coerceAtLeast(0),
                    unreadable = probes.size - ok.size,
                )
            }
        }
    }

    fun select(index: Int) = _state.update { it.copy(selected = index.coerceIn(0, (it.photos.size - 1).coerceAtLeast(0))) }

    fun remove(index: Int) = _state.update { s ->
        val gone = s.photos.getOrNull(index)?.uri
        val photos = s.photos.toMutableList().apply { if (index in indices) removeAt(index) }
        s.copy(photos = photos, selected = s.selected.coerceAtMost((photos.size - 1).coerceAtLeast(0)), slides = s.slides - setOfNotNull(gone))
    }

    /** Cuts the current panorama into [count] slides, or keeps it one photo with 0. */
    fun setSlides(count: Int) = _state.update { s ->
        val photo = s.current ?: return@update s
        val max = CarouselLayout.maxSlides(photo.width, photo.height, settings.value.format)
        s.copy(slides = if (count < CarouselLayout.MIN_SLIDES) s.slides - photo.uri else s.slides + (photo.uri to count.coerceAtMost(max)))
    }

    fun clear() = _state.update { PhotosState() }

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
                        Exporter.export(app, photo.uri, photo.width, photo.height, job.settings, job.slides[photo.uri] ?: 0)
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
