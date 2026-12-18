package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class JpegEditTest {
    /** A file shaped like the platform's Ultra HDR output: JFIF, XMP, MPF, a scan, then a second JPEG behind it. */
    private fun ultraHdrLike(little: Boolean): ByteArray {
        val gain = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4, 5, 0xFF.toByte(), 0xD9.toByte())
        fun primary(primaryLength: Int, gainOffset: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
            out.write(JpegEdit.app(JpegEdit.APP0, "JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000".toByteArray(Charsets.ISO_8859_1)))
            out.write(JpegEdit.app(JpegEdit.APP1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta/>".toByteArray(Charsets.ISO_8859_1)))
            out.write(JpegEdit.app(JpegEdit.APP2, mpf(little, primaryLength, gain.size, gainOffset)))
            out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2, 9, 9, 9, 0xFF.toByte(), 0xD9.toByte()))
            return out.toByteArray()
        }
        // Lay it out once to learn where the MPF header and the second image land, then write the real numbers.
        val draft = primary(0, 0)
        val tiff = draft.indexOfSequence("MPF\u0000".toByteArray()) + 4
        val real = primary(draft.size, draft.size - tiff)
        return real + gain
    }

    private fun mpf(little: Boolean, primaryLength: Int, gainLength: Int, gainOffset: Int): ByteArray {
        val b = ByteArrayOutputStream()
        fun u16(v: Int) { if (little) { b.write(v and 0xFF); b.write(v shr 8 and 0xFF) } else { b.write(v shr 8 and 0xFF); b.write(v and 0xFF) } }
        fun u32(v: Int) { if (little) { u16(v and 0xFFFF); u16(v ushr 16) } else { u16(v ushr 16); u16(v and 0xFFFF) } }
        b.write("MPF\u0000".toByteArray())
        if (little) b.write(byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 0x2A, 0)) else b.write(byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 0x2A))
        u32(8)
        u16(3)
        u16(0xB000); u16(7); u32(4); b.write("0100".toByteArray())
        u16(0xB001); u16(4); u32(1); u32(2)
        u16(0xB002); u16(7); u32(32); u32(8 + 2 + 36 + 4)
        u32(0)
        u32(0x030000); u32(primaryLength); u32(0); u16(0); u16(0)
        u32(0); u32(gainLength); u32(gainOffset); u16(0); u16(0)
        return b.toByteArray()
    }

    private fun ByteArray.indexOfSequence(s: ByteArray): Int = (0..size - s.size).first { i -> s.indices.all { this[i + it] == s[it] } }

    private val exif = JpegEdit.app(JpegEdit.APP1, "Exif\u0000\u0000MM\u0000\u002A\u0000\u0000\u0000\u0008\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(40))

    @Test fun theFixtureIsRight() {
        for (little in listOf(true, false)) {
            val f = ultraHdrLike(little)
            val images = JpegEdit.mpfImages(f)!!
            val gainStart = images[1].first.toInt()
            assertEquals(0xFF, f[gainStart].toInt() and 0xFF)
            assertEquals(0xD8, f[gainStart + 1].toInt() and 0xFF)
            assertEquals(gainStart.toLong(), images[0].second)
        }
    }

    @Test fun exifGoesAfterJfifAndTheGainMapIsStillFound() {
        for (little in listOf(true, false)) {
            val before = ultraHdrLike(little)
            val after = JpegEdit.insertExif(before, exif)
            assertNotNull(after)
            after!!
            val segs = JpegEdit.segments(after)!!
            assertEquals(listOf(JpegEdit.APP0, JpegEdit.APP1, JpegEdit.APP1, JpegEdit.APP2), segs.map { it.marker })
            assertEquals(true, JpegEdit.startsWith(after, segs[1], "Exif\u0000\u0000"))
            val images = JpegEdit.mpfImages(after)!!
            val gainStart = images[1].first.toInt()
            assertEquals("primary length follows the insert", gainStart.toLong(), images[0].second)
            assertArrayEquals(before.copyOfRange(before.size - 9, before.size), after.copyOfRange(gainStart, gainStart + 9))
        }
    }

    @Test fun aFileWithExifIsLeftAlone() {
        val once = JpegEdit.insertExif(ultraHdrLike(true), exif)!!
        assertNull(JpegEdit.insertExif(once, exif))
    }

    @Test fun aPlainJpegGetsExifToo() {
        val plain = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDA.toByte(), 0, 2, 0xFF.toByte(), 0xD9.toByte())
        val out = JpegEdit.insertExif(plain, exif)!!
        assertEquals(plain.size + exif.size, out.size)
        assertEquals(JpegEdit.APP1, JpegEdit.segments(out)!!.single().marker)
    }

    @Test fun notAJpeg() {
        assertNull(JpegEdit.segments(byteArrayOf(1, 2, 3, 4)))
    }
}
