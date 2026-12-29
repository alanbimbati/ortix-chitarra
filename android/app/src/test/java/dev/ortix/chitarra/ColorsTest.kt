package dev.ortix.chitarra

import java.io.File
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contrasto delle coppie di colori usate dall'app, in chiaro e in scuro. */
class ColorsTest {
    private fun colors(dir: String): Map<String, IntArray> =
        Regex("""<color name="(\w+)">#([0-9A-F]+)</color>""").findAll(File("src/main/res/$dir/colors.xml").readText())
            .associate { m ->
                val h = m.groupValues[2]
                m.groupValues[1] to h.chunked(2).map { it.toInt(16) }.toIntArray().let { if (it.size == 3) intArrayOf(255, *it) else it }
            }

    private fun over(top: IntArray, bottom: IntArray) =
        IntArray(4) { if (it == 0) 255 else (top[it] * top[0] + bottom[it] * (255 - top[0])) / 255 }

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[1]) + 0.7152 * lin(c[2]) + 0.0722 * lin(c[3])
    }

    private fun contrast(a: IntArray, b: IntArray): Double {
        val x = luminance(a); val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    @Test fun contrasti() {
        for (dir in listOf("values", "values-night")) {
            val c = colors(dir)
            fun check(fg: String, bg: IntArray, min: Double) {
                val r = contrast(c.getValue(fg), bg)
                assertTrue("$dir $fg: %.2f < $min".format(r), r >= min)
            }
            for (bg in listOf("color_bg", "color_surface")) {
                for (fg in listOf("color_text", "color_text_muted", "color_accent", "color_quarter")) check(fg, c.getValue(bg), 4.5)
                check("color_outline", c.getValue(bg), 3.0)
            }
            check("color_on_accent", c.getValue("color_accent"), 4.5)
            // note sotto il cursore di ascolto
            val cursor = over(c.getValue("color_cursor"), c.getValue("color_surface"))
            check("color_text", cursor, 4.5)
            check("color_quarter", cursor, 3.0)
        }
    }

    @Test fun stesseVociInChiaroEScuro() = assertEquals(colors("values").keys, colors("values-night").keys)
}
