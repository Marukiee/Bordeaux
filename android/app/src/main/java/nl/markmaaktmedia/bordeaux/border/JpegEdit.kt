package nl.markmaaktmedia.bordeaux.border

/**
 * Small edits to a finished JPEG at byte level, for what the platform encoder does not write: the photo's Exif.
 *
 * An Ultra HDR JPEG is the primary image with the gain map JPEG right behind it. The MPF directory in the primary
 * image's header says where that second image starts, counted from the MPF header itself, and how long the primary
 * image is. Both are patched here when a segment changes size.
 */
object JpegEdit {
    const val APP0 = 0xE0
    const val APP1 = 0xE1
    const val APP2 = 0xE2
    private const val SOS = 0xDA

    /** One segment of the header: its marker, where its FF byte is and the length of what follows the length field. */
    class Segment(val marker: Int, val offset: Int, val payloadLength: Int) {
        val payloadOffset: Int get() = offset + 4
        val end: Int get() = payloadOffset + payloadLength
    }

    /** The segments up to the first scan, or null if this is not a JPEG we can read. */
    fun segments(jpeg: ByteArray): List<Segment>? {
        if (jpeg.size < 4 || u8(jpeg, 0) != 0xFF || u8(jpeg, 1) != 0xD8) return null
        val list = ArrayList<Segment>()
        var p = 2
        while (p + 4 <= jpeg.size) {
            if (u8(jpeg, p) != 0xFF) return null
            var marker = u8(jpeg, p + 1)
            var at = p
            // Fill bytes: any number of FF before the marker.
            while (marker == 0xFF && at + 2 < jpeg.size) { at++; marker = u8(jpeg, at + 1) }
            if (marker == SOS) return list
            if (marker == 0x01 || marker in 0xD0..0xD7) { p = at + 2; continue }
            // Fill bytes up to the end leave no room for a length.
            if (at + 4 > jpeg.size) return null
            val len = (u8(jpeg, at + 2) shl 8) or u8(jpeg, at + 3)
            if (len < 2 || at + 2 + len > jpeg.size) return null
            list += Segment(marker, at, len - 2)
            p = at + 2 + len
        }
        return null
    }

    fun startsWith(jpeg: ByteArray, segment: Segment, id: String): Boolean {
        if (segment.payloadLength < id.length) return false
        return id.indices.all { jpeg[segment.payloadOffset + it] == id[it].code.toByte() }
    }

    /** A whole APP segment (marker, length and payload). */
    fun app(marker: Int, payload: ByteArray): ByteArray {
        require(payload.size <= 65533) { "segment too large: ${payload.size}" }
        val out = ByteArray(payload.size + 4)
        out[0] = 0xFF.toByte(); out[1] = marker.toByte()
        val len = payload.size + 2
        out[2] = (len shr 8).toByte(); out[3] = len.toByte()
        System.arraycopy(payload, 0, out, 4, payload.size)
        return out
    }

    /** The images in the MPF directory as (start, length) in the file, the primary image first. Null without MPF. */
    fun mpfImages(jpeg: ByteArray): List<Pair<Long, Long>>? {
        val mpf = Mpf.find(jpeg) ?: return null
        return (0 until mpf.count).map { i ->
            val size = mpf.u32(mpf.entries + 16 * i + 4)
            val offset = mpf.u32(mpf.entries + 16 * i + 8)
            (if (i == 0) 0L else mpf.tiff + offset) to size
        }
    }

    /**
     * Puts [segment] (a whole APP1 Exif segment) in the primary image: in place of the Exif that is there, else right
     * after SOI and a JFIF APP0, where readers look for it. The platform's Ultra HDR encoder (Skia) writes an Exif of
     * its own that holds only the Exif version, so replacing it loses nothing. The MPF directory is kept right; null
     * when the result would not point at the gain map any more, and then the caller keeps the file as it was (the gain
     * map wins over Exif).
     */
    fun putExif(jpeg: ByteArray, segment: ByteArray): ByteArray? {
        val segs = segments(jpeg) ?: return null
        val old = segs.firstOrNull { it.marker == APP1 && startsWith(jpeg, it, "Exif\u0000\u0000") }
        val cutStart = old?.offset ?: segs.firstOrNull()?.takeIf { it.marker == APP0 }?.end ?: 2
        val cutEnd = old?.end ?: cutStart
        val delta = segment.size - (cutEnd - cutStart)
        val out = ByteArray(jpeg.size + delta)
        System.arraycopy(jpeg, 0, out, 0, cutStart)
        System.arraycopy(segment, 0, out, cutStart, segment.size)
        System.arraycopy(jpeg, cutEnd, out, cutStart + segment.size, jpeg.size - cutEnd)

        val mpfBefore = Mpf.find(jpeg) ?: return out
        val before = mpfImages(jpeg) ?: return out
        val mpf = Mpf.find(out) ?: return null
        // The primary image grows or shrinks by the difference. Offsets count from the MPF header: an edit in front of
        // it moves header and gain map alike, an edit behind it (Exif after MPF) moves only the gain map.
        mpf.put32(mpf.entries + 4, before[0].second + delta)
        if (cutStart > mpfBefore.tiff) {
            for (i in 1 until mpf.count) {
                val at = mpf.entries + 16 * i + 8
                mpf.put32(at, mpf.u32(at) + delta)
            }
        }
        val after = mpfImages(out) ?: return null
        for (i in 1 until after.size) {
            val start = after[i].first
            if (start < 0 || start + 1 >= out.size || u8(out, start.toInt()) != 0xFF || u8(out, start.toInt() + 1) != 0xD8) return null
            if (after[i].second != before[i].second) return null
        }
        return out
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

    /** The MP Index IFD of the primary image: where its entries are, and how to read and write them. */
    private class Mpf(val bytes: ByteArray, val tiff: Int, val little: Boolean, val entries: Int, val count: Int) {
        fun u16(o: Int): Int = if (little) (bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8)
            else ((bytes[o].toInt() and 0xFF) shl 8) or (bytes[o + 1].toInt() and 0xFF)
        fun u32(o: Int): Long = if (little) (0..3).fold(0L) { acc, i -> acc or ((bytes[o + i].toLong() and 0xFF) shl (8 * i)) }
            else (0..3).fold(0L) { acc, i -> (acc shl 8) or (bytes[o + i].toLong() and 0xFF) }
        fun put32(o: Int, v: Long) {
            for (i in 0..3) bytes[o + i] = (if (little) v ushr (8 * i) else v ushr (8 * (3 - i))).toByte()
        }

        companion object {
            fun find(jpeg: ByteArray): Mpf? {
                val seg = segments(jpeg)?.firstOrNull { it.marker == APP2 && startsWith(jpeg, it, "MPF\u0000") } ?: return null
                val tiff = seg.payloadOffset + 4
                if (tiff + 8 > seg.end) return null
                val little = when {
                    jpeg[tiff] == 'I'.code.toByte() && jpeg[tiff + 1] == 'I'.code.toByte() -> true
                    jpeg[tiff] == 'M'.code.toByte() && jpeg[tiff + 1] == 'M'.code.toByte() -> false
                    else -> return null
                }
                val probe = Mpf(jpeg, tiff, little, 0, 0)
                // Offsets are unsigned 32-bit: counted in Long, so a wild one is out of range instead of negative.
                val ifdAt = tiff + probe.u32(tiff + 4)
                if (ifdAt + 2 > seg.end) return null
                val ifd = ifdAt.toInt()
                val n = probe.u16(ifd)
                for (i in 0 until n) {
                    val e = ifd + 2 + 12 * i
                    if (e + 12 > seg.end) return null
                    if (probe.u16(e) != 0xB002) continue
                    val count = probe.u32(e + 4) / 16
                    val entries = tiff + probe.u32(e + 8)
                    if (count < 1 || entries + 16 * count > seg.end) return null
                    return Mpf(jpeg, tiff, little, entries.toInt(), count.toInt())
                }
                return null
            }
        }
    }
}
