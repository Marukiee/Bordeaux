package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer

/**
 * Real Skia bitmaps (Robolectric native graphics): Resample.sampleSize and scale, and, as far as Robolectric
 * keeps a gain map in memory, Resample.to and BorderRenderer.render with a gain map.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// SDK 34: Robolectric cannot make Gainmap(Gainmap, Bitmap), which copyMetadata uses from 35 on; below that it sets each field.
@Config(sdk = [34])
class GainmapInMemoryTest {
    // ------------------------------------------------------------ sampleSize

    @Test fun sampleSizeEdgeCases() {
        // A 1 px target: the largest native step.
        assertEquals(8, Resample.sampleSize(4000, 3000, 1, 1, jpeg = true))
        // Target larger than the photo: whole.
        assertEquals(1, Resample.sampleSize(1000, 800, 5000, 4000, jpeg = true))
        assertEquals(1, Resample.sampleSize(1000, 800, 5000, 4000, jpeg = false))
        // Tiny photos.
        assertEquals(1, Resample.sampleSize(1, 1, 1, 1, jpeg = true))
        assertEquals(2, Resample.sampleSize(3, 3, 1, 1, jpeg = true))
        // Half of 2 is still 1 wide: a half fits.
        assertEquals(2, Resample.sampleSize(2, 3000, 1, 1080, jpeg = true))
    }

    @Test fun sampleSizeNeverLeavesTheJpegSmallerThanAskedUnlessTheBudgetForcesIt() {
        val problems = ArrayList<String>()
        for (w in listOf(1, 7, 100, 1081, 4000, 4001, 8191, 8192, 12240, 16320, 23000)) for (h in listOf(1, 9, 750, 3000, 3001, 6144, 12240, 17400)) {
            for (tw in listOf(1, 270, 1026, 1080, 4000, 8192)) for (th in listOf(1, 768, 1350, 3000, 6144)) {
                val n = Resample.sampleSize(w, h, tw, th, jpeg = true)
                if (n !in listOf(1, 2, 4, 8)) problems += "$w x $h -> $tw x $th: $n"
                val pixels = { k: Int -> (w / k).toLong() * (h / k) }
                val fits = w / n >= tw && h / n >= th
                val overBudget = pixels(n) > Resample.MAX_DECODE_PIXELS
                // Smaller than the target only because the decode would be too large otherwise.
                if (!fits && n > 1 && pixels(1) <= Resample.MAX_DECODE_PIXELS) problems += "$w x $h -> $tw x $th: $n leaves ${w / n} x ${h / n}"
                if (overBudget && n != 8) problems += "$w x $h -> $tw x $th: $n decodes ${pixels(n)} px, over budget"
                // The largest native size that fits and is within budget is what it should pick.
                val best = listOf(8, 4, 2).firstOrNull { k -> w / k >= tw && h / k >= th && pixels(k) <= Resample.MAX_DECODE_PIXELS }
                if (best != null && n != best && pixels(1) <= Resample.MAX_DECODE_PIXELS) problems += "$w x $h -> $tw x $th: $n, $best fits"
            }
        }
        if (problems.isNotEmpty()) fail("${problems.size}:\n" + problems.take(20).joinToString("\n"))
    }

    @Test fun otherFormatsStayWithinBudget() {
        for ((w, h) in listOf(20000 to 20000, 16320 to 12240, 50000 to 50000, 9000 to 9000)) {
            val n = Resample.sampleSize(w, h, 1080, 1350, jpeg = false)
            val pixels = (w / n).toLong() * (h / n)
            assertTrue("$w x $h: $n gives $pixels", pixels <= Resample.MAX_DECODE_PIXELS || n == 64)
            if (n > 1) assertTrue("$w x $h: $n is not the least", (w / (n - 1)).toLong() * (h / (n - 1)) > Resample.MAX_DECODE_PIXELS)
        }
    }

    // ------------------------------------------------------------ scale

    @Test fun scaleGivesExactlyTheSizeAskedForEveryShape() {
        val pairs = listOf(
            (800 to 600) to (1 to 1), (800 to 600) to (799 to 599), (800 to 600) to (801 to 601), (800 to 600) to (1600 to 1200),
            (3000 to 2) to (1080 to 1), (2 to 3000) to (1 to 1080), (1 to 1) to (1 to 1), (1 to 1) to (17 to 3), (101 to 99) to (50 to 49),
            (1000 to 1000) to (10 to 500), (1000 to 10) to (10 to 1000), (4097 to 3071) to (1026 to 769),
        )
        for (config in listOf(Bitmap.Config.ARGB_8888, Bitmap.Config.ALPHA_8, Bitmap.Config.RGB_565, Bitmap.Config.RGBA_F16)) for ((src, dst) in pairs) {
            val bmp = Bitmap.createBitmap(src.first, src.second, config)
            val out = Resample.scale(bmp, dst.first, dst.second)
            assertEquals("$config $src -> $dst", dst, out.width to out.height)
            assertEquals("$config $src -> $dst", config, out.config)
            assertFalse("the source is the caller's", bmp.isRecycled)
            assertTrue("always a new bitmap", out !== bmp)
        }
    }

    @Test fun aFlatGainMapStaysFlatToTheEdges() {
        // Gain map values are not colours: a flat map must stay flat to the last row and column, at any factor.
        for ((w, h) in listOf(97 to 73, 270 to 338, 1 to 1, 399 to 1, 33 to 299)) {
            val src = Bitmap.createBitmap(400, 300, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
            val out = Resample.scale(src, w, h)
            val raw = ByteArray(out.rowBytes * out.height)
            out.copyPixelsToBuffer(ByteBuffer.wrap(raw))
            val values = (0 until h).flatMap { y -> (0 until w).map { x -> raw[y * out.rowBytes + x].toInt() and 0xFF } }.toSet()
            assertEquals("$w x $h", setOf(140), values)
        }
    }

    @Test fun aFlatColourStaysFlatToTheEdges() {
        val src = Bitmap.createBitmap(1000, 750, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 100, 50)) }
        val out = Resample.scale(src, 137, 103)
        for (x in listOf(0, 68, 136)) for (y in listOf(0, 51, 102)) assertEquals("$x,$y", Color.rgb(200, 100, 50), out.getPixel(x, y))
    }

    @Test fun aCheckerboardHalvedIsEvenGrey() {
        val src = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) for (x in 0 until 64) src.setPixel(x, y, if ((x + y) % 2 == 0) Color.WHITE else Color.BLACK)
        val out = Resample.scale(src, 32, 32)
        val reds = (0 until 32).flatMap { y -> (0 until 32).map { x -> Color.red(out.getPixel(x, y)) } }
        assertTrue("2 x 2 averages: ${reds.toSet()}", reds.all { it in 120..135 })
    }

    // ------------------------------------------------------------ gain maps in memory

    private fun gainmapOrNull(photo: Bitmap, contents: Bitmap, min: Float = 0.5f, max: Float = 8f, gamma: Float = 1f): Boolean = try {
        val g = Gainmap(contents)
        g.setRatioMin(min, min, min)
        g.setRatioMax(max, max, max)
        g.setGamma(gamma, gamma, gamma)
        photo.gainmap = g
        photo.hasGainmap() && photo.gainmap != null
    } catch (e: Throwable) {
        false
    }

    private fun raw(b: Bitmap): ByteArray = ByteArray(b.rowBytes * b.height).also { b.copyPixelsToBuffer(ByteBuffer.wrap(it)) }

    @Test fun resampleToScalesTheGainMapWithThePhoto() {
        val photo = Bitmap.createBitmap(2000, 1500, Bitmap.Config.ARGB_8888)
        val map = Bitmap.createBitmap(500, 375, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
        if (!gainmapOrNull(photo, map)) return
        val out = Resample.to(photo, 1026, 769)
        assertEquals(1026 to 769, out.width to out.height)
        assertTrue(photo.isRecycled)
        val g = out.gainmap
        assertNotNull(g)
        val c = g!!.gainmapContents
        assertEquals(Math.round(500.0 * 1026 / 2000).toInt() to Math.round(375.0 * 769 / 1500).toInt(), c.width to c.height)
        assertEquals(8f, g.ratioMax[0], 1e-6f)
        assertEquals(setOf(140), raw(c).let { r -> (0 until c.height).flatMap { y -> (0 until c.width).map { x -> r[y * c.rowBytes + x].toInt() and 0xFF } }.toSet() })
    }

    @Test fun renderPutsTheNeutralByteUnderTheBorderAndTheMapUnderThePhoto() {
        val plan = Exporter.plan(4000, 3000, ExportSettings())
        val p = plan.outputs.single()
        val photo = Bitmap.createBitmap(plan.photoWidth, plan.photoHeight, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val map = Bitmap.createBitmap(plan.photoWidth / 4, plan.photoHeight / 4, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
        if (!gainmapOrNull(photo, map)) return
        for (glow in listOf(0f, 0.5f, 1f)) {
            val out = BorderRenderer.render(photo, p, BorderLook(glow = glow))
            val g = out.gainmap!!.gainmapContents
            val r = raw(g)
            val fill = GainmapMath.glowByte(0.5f, 8f, 1f, glow)
            fun at(x: Int, y: Int) = r[y * g.rowBytes + x].toInt() and 0xFF
            assertEquals(Math.round(p.width / 4.0).toInt() to Math.round(p.height / 4.0).toInt(), g.width to g.height)
            // Every gain map pixel: the photo's 140 inside the photo, the fill outside, nothing in between.
            val x0 = p.photoX / 4
            val y0 = p.photoY / 4
            val x1 = (p.photoX + p.photoWidth) / 4
            val y1 = (p.photoY + p.photoHeight) / 4
            val wrong = ArrayList<String>()
            for (y in 0 until g.height) for (x in 0 until g.width) {
                val inside = x in x0 until x1 && y in y0 until y1
                val want = if (inside) 140 else fill
                if (at(x, y) != want) wrong += "($x,$y)=${at(x, y)} want $want"
            }
            assertTrue("glow $glow: ${wrong.size} wrong, e.g. ${wrong.take(5)} (photo $x0..$x1 x $y0..$y1)", wrong.isEmpty())
            // And the base: border colour outside, photo inside.
            assertEquals(Color.WHITE, out.getPixel(p.photoX - 1, p.photoY + 10))
            assertEquals(Color.BLUE, out.getPixel(p.photoX, p.photoY))
        }
    }

    @Test fun renderStrengthGoesIntoTheRatiosNotThePixels() {
        val photo = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val map = Bitmap.createBitmap(100, 75, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
        if (!gainmapOrNull(photo, map)) return
        val p = Placement(480, 380, 40, 40, 400, 300)
        val full = BorderRenderer.render(photo, p, BorderLook(), 1f).gainmap!!
        val half = BorderRenderer.render(photo, p, BorderLook(), 0.5f).gainmap!!
        assertEquals(8f, full.ratioMax[0], 1e-5f)
        assertEquals(Math.sqrt(8.0).toFloat(), half.ratioMax[1], 1e-4f)
        assertEquals(Math.sqrt(0.5).toFloat(), half.ratioMin[2], 1e-4f)
        assertTrue(raw(full.gainmapContents).contentEquals(raw(half.gainmapContents)))
        // The source photo's own gain map is not touched.
        assertEquals(8f, photo.gainmap!!.ratioMax[0], 1e-5f)
    }

    @Test fun aDimmedBorderMovesTheFloorAndKeepsThePhotosBoost() {
        // A map from 0 to 2.3 stops, as the Oppo writes it, cannot go under white: the floor moves and the photo with it.
        val photo = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val map = Bitmap.createBitmap(100, 75, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
        if (!gainmapOrNull(photo, map, min = 1f, max = 4.9f)) return
        val p = Placement(480, 380, 40, 40, 400, 300)
        val g = BorderRenderer.render(photo, p, BorderLook(glow = -0.3f)).gainmap!!
        val floor = Math.pow(4.9, -0.3).toFloat()
        assertEquals(floor, g.ratioMin[0], 1e-5f)
        assertEquals(4.9f, g.ratioMax[0], 1e-5f)
        val c = g.gainmapContents
        val r = raw(c)
        fun at(x: Int, y: Int) = r[y * c.rowBytes + x].toInt() and 0xFF
        assertEquals("border at the floor", 0, at(2, 2))
        val inside = at(c.width / 2, c.height / 2)
        assertEquals(GainmapMath.boost(140 / 255f, 1f, 4.9f, 1f), GainmapMath.boost(inside / 255f, floor, 4.9f, 1f), 0.02f)
        assertEquals("the source map is left alone", 1f, photo.gainmap!!.ratioMin[0], 0f)
        // Half the strength: half the stops under white as well.
        val half = BorderRenderer.render(photo, p, BorderLook(glow = -0.3f), 0.5f).gainmap!!
        assertEquals(Math.sqrt(floor.toDouble()).toFloat(), half.ratioMin[0], 1e-4f)
    }

    @Test fun theGridFloorMovesOnlyTheFloor() {
        // An Oppo map, 0 to 2.3 stops, at 60%: the file goes a stop and a quarter under white, border and photo stay.
        val photo = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val map = Bitmap.createBitmap(100, 75, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
        if (!gainmapOrNull(photo, map, min = 1f, max = 4.9f)) return
        val p = Placement(480, 380, 40, 40, 400, 300)
        val strength = 0.6f
        val g = BorderRenderer.render(photo, p, BorderLook(), strength, GainmapMath.gridFloor(strength)).gainmap!!
        assertEquals(Math.pow(2.0, GainmapMath.GRID_FLOOR_STOPS).toFloat(), g.ratioMin[0], 1e-4f)
        assertEquals(GainmapMath.scaled(4.9f, strength), g.ratioMax[0], 1e-4f)
        val c = g.gainmapContents
        val r = raw(c)
        fun at(x: Int, y: Int) = r[y * c.rowBytes + x].toInt() and 0xFF
        fun boost(b: Int) = GainmapMath.boost(b / 255f, g.ratioMin[0], g.ratioMax[0], g.gamma[0])
        assertEquals("border at no boost", 1f, boost(at(2, 2)), 0.01f)
        assertEquals("the photo's boost", GainmapMath.boost(140 / 255f, 1f, GainmapMath.scaled(4.9f, strength), 1f), boost(at(c.width / 2, c.height / 2)), 0.02f)
        assertEquals("the source map is left alone", 1f, photo.gainmap!!.ratioMin[0], 0f)
    }

    @Test fun theMapIsExactlyAHalfOrAQuarterOfTheCanvas() {
        // A viewer that scales the map by the width alone read past its last row when the map was one row short for
        // that: a dark line along the bottom under the grid floor (Mark, 2026-12-22).
        val problems = ArrayList<String>()
        for ((sw, sh) in listOf(1001 to 1333, 1531 to 2041, 2041 to 1531, 999 to 999, 1234 to 1645)) for (format in listOf(Format.Original, Format.FourFive, Format.Square)) for (k in listOf(2, 4)) {
            val p = BorderLayout.place(sw, sh, BorderLayout.DEFAULT_FRACTION, format)
            val photo = Bitmap.createBitmap(p.photoWidth, p.photoHeight, Bitmap.Config.ARGB_8888)
            // As Resample.to makes it: each side of the decoder's map rounded on its own.
            val map = Bitmap.createBitmap(Math.round(p.photoWidth.toDouble() / k).toInt(), Math.round(p.photoHeight.toDouble() / k).toInt(), Bitmap.Config.ALPHA_8)
            map.eraseColor(Color.argb(140, 0, 0, 0))
            if (!gainmapOrNull(photo, map, min = 1f, max = 4.9f)) return
            val g = BorderRenderer.render(photo, p, BorderLook(), 1f, GainmapMath.gridFloor(1f)).gainmap!!.gainmapContents
            if (g.width * k != p.width || g.height * k != p.height) problems += "$sw x $sh $format 1/$k: canvas ${p.width} x ${p.height}, map ${g.width} x ${g.height}"
            val r = raw(g)
            val last = r[(g.height - 1) * g.rowBytes + g.width / 2].toInt() and 0xFF
            if (last != r[g.width / 2].toInt() and 0xFF) problems += "$sw x $sh $format 1/$k: last row $last"
            photo.recycle()
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    @Test fun thePreviewDimsTheBorderToo() {
        val photo = Bitmap.createBitmap(40, 32, Bitmap.Config.ARGB_8888)
        val map = Bitmap.createBitmap(10, 8, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
        if (!gainmapOrNull(photo, map, min = 1f, max = 4.9f)) return
        val patch = HdrPreview.border(Color.WHITE, photo.gainmap!!, -0.3f, 1f)
        assertNotNull(patch)
        val g = patch!!.gainmap!!
        assertEquals(Math.pow(4.9, -0.3).toFloat(), g.ratioMin[0], 1e-5f)
        assertEquals(0, raw(g.gainmapContents)[0].toInt() and 0xFF)
        assertEquals(null, HdrPreview.border(Color.WHITE, photo.gainmap!!, 0f, 1f))
    }

    @Test fun carouselSeamsTakeEveryGainMapColumnOnce() {
        // Columns numbered in the gain map (R + 256 G); across the slides each must show once, in order.
        val problems = ArrayList<String>()
        for ((sw, sh) in listOf(7872 to 2912, 12000 to 2000, 5000 to 2900, 9000 to 3001, 6123 to 2000, 16320 to 4000)) for (join in SlideJoin.entries) for (fit in SlideFit.entries) for (n in listOf(2, 3, 4, 5, 7)) {
            val c = CarouselLayout.place(sw, sh, n, Format.FourFive, 0.025f, fit, join)
            val photo = Bitmap.createBitmap(c.photoWidth, c.photoHeight, Bitmap.Config.ARGB_8888)
            // As Resample.to makes it: the share of the photo the decoder gave, rounded.
            val gw = Math.round(c.photoWidth / 4.0).toInt()
            val gh = Math.round(c.photoHeight / 4.0).toInt()
            val map = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.SRGB))
            val bytes = ByteArray(map.rowBytes * gh)
            for (y in 0 until gh) for (x in 0 until gw) { val o = y * map.rowBytes + x * 4; bytes[o] = (x and 0xFF).toByte(); bytes[o + 1] = (x shr 8).toByte(); bytes[o + 2] = 7; bytes[o + 3] = -1 }
            map.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
            if (!gainmapOrNull(photo, map)) return
            val columns = ArrayList<Int>()
            for (s in c.slides) {
                val g = BorderRenderer.render(photo, s, BorderLook()).gainmap!!.gainmapContents
                val r = raw(g)
                val y = g.height / 2
                for (x in 0 until g.width) {
                    val o = y * g.rowBytes + x * 4
                    if (r[o + 2].toInt() == 7) columns += (r[o].toInt() and 0xFF) + 256 * (r[o + 1].toInt() and 0xFF)
                }
            }
            val tag = "$sw x $sh $join $fit n=$n (photo ${c.photoWidth}, map $gw)"
            val dupes = columns.size - columns.toSet().size
            val gaps = columns.zipWithNext().count { (a, b) -> b != a + 1 }
            if (dupes > 0 || gaps > 0) problems += "$tag: $dupes columns twice, $gaps jumps"
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }
}
