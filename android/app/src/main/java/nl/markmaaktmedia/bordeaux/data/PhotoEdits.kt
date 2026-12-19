package nl.markmaaktmedia.bordeaux.data

import android.net.Uri
import android.util.AtomicFile
import nl.markmaaktmedia.bordeaux.border.CarouselLayout
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import org.json.JSONObject
import java.io.File

/**
 * What was chosen for one photo, kept between sessions (Mark, 2026-12-19: go through all favourites, each with its
 * own HDR, and see which are done). Null follows the default in Settings.
 */
data class PhotoEdit(
    val strength: Float? = null,
    val glow: Float? = null,
    /** The slides of a panorama cut into a carousel; 0 saves it as one photo. */
    val slides: Int = 0,
    /** How it was last saved, as [ExportMark] wrote it down; null when it never was. */
    val saved: String? = null,
    /** Had a gain map when it was saved. Without one, HDR strength and glow change nothing in the file. */
    val hdr: Boolean = false,
) {
    /** [defaults] with this photo's own HDR strength and glow. */
    fun applyTo(defaults: ExportSettings): ExportSettings = defaults.copy(
        hdrStrength = strength ?: defaults.hdrStrength,
        look = defaults.look.copy(glow = glow ?: defaults.look.glow),
    )

    /** Saved, and saving again with [defaults] would give the same files: the photo gets its tick. */
    fun isSaved(defaults: ExportSettings): Boolean = saved != null && saved == ExportMark.of(applyTo(defaults), slides, hdr)

    val isEmpty: Boolean get() = strength == null && glow == null && slides == 0 && saved == null
}

/**
 * Everything that decides what saving one photo writes, as one line. Two saves with the same line give the same
 * files, so a photo keeps its tick until something that changes the file is changed; what makes no difference to
 * this photo (the size of a carousel slide, HDR of a photo without a gain map) is left out, so it does not take the
 * tick away.
 */
object ExportMark {
    /** Up this when the export itself changes, so every photo can be saved again. */
    private const val VERSION = 1

    fun of(s: ExportSettings, slides: Int, hdr: Boolean): String {
        val carousel = slides >= CarouselLayout.MIN_SLIDES
        // The same test as the exporter's: no gain map is written for a Story, at 0% or with HDR off.
        val withHdr = hdr && s.look.keepHdr && s.hdrStrength > 0f && (carousel || s.format.keepsHdr)
        return buildString {
            append("v").append(VERSION)
            append(";w=").append(s.fraction)
            append(";c=").append(s.look.color)
            append(";q=").append(s.quality)
            append(";loc=").append(s.keepLocation)
            if (carousel) {
                append(";n=").append(slides).append(";f=").append(s.format.forSlides)
                append(";fit=").append(s.fit).append(";join=").append(s.join)
            } else {
                append(";f=").append(s.format).append(";size=").append(s.size)
            }
            if (withHdr) append(";hdr=").append(s.hdrStrength).append(";glow=").append(s.look.glow) else append(";sdr")
        }
    }
}

/** The edits as one small JSON file in the app's own storage. Written whole, through a temporary file, so a crash halfway leaves the last good one. */
class PhotoEditStore(file: File) {
    private val file = AtomicFile(file)

    /** Blocks. Nothing when there is no file yet or it cannot be read. */
    fun load(): Map<Uri, PhotoEdit> = runCatching {
        val root = JSONObject(String(file.readFully(), Charsets.UTF_8))
        val photos = root.getJSONObject("photos")
        buildMap {
            for (key in photos.keys()) {
                val o = photos.getJSONObject(key)
                val edit = PhotoEdit(
                    strength = o.optDouble("strength").takeUnless { it.isNaN() }?.toFloat(),
                    glow = o.optDouble("glow").takeUnless { it.isNaN() }?.toFloat(),
                    slides = o.optInt("slides", 0),
                    saved = o.optString("saved").ifEmpty { null },
                    hdr = o.optBoolean("hdr", false),
                )
                if (!edit.isEmpty) put(Uri.parse(key), edit)
            }
        }
    }.getOrDefault(emptyMap())

    /** Blocks. */
    fun save(edits: Map<Uri, PhotoEdit>) {
        val photos = JSONObject()
        for ((uri, e) in edits) {
            if (e.isEmpty) continue
            photos.put(
                uri.toString(),
                JSONObject().apply {
                    e.strength?.let { put("strength", it.toDouble()) }
                    e.glow?.let { put("glow", it.toDouble()) }
                    if (e.slides > 0) put("slides", e.slides)
                    e.saved?.let { put("saved", it) }
                    if (e.hdr) put("hdr", true)
                },
            )
        }
        val bytes = JSONObject().put("version", 1).put("photos", photos).toString().toByteArray(Charsets.UTF_8)
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
