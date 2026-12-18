package nl.markmaaktmedia.bordeaux

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
) {
    val current: PickedPhoto? get() = photos.getOrNull(selected)
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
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
        val photos = s.photos.toMutableList().apply { if (index in indices) removeAt(index) }
        s.copy(photos = photos, selected = s.selected.coerceAtMost((photos.size - 1).coerceAtLeast(0)))
    }

    fun clear() = _state.update { PhotosState() }

    companion object {
        /** One batch, and also the length of an Instagram carousel. */
        const val MAX_PHOTOS = 20
    }
}
