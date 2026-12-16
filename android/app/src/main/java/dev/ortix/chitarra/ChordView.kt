package dev.ortix.chitarra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import dev.ortix.chitarra.core.Chord
import dev.ortix.chitarra.core.Shapes

/** Diagramma di un accordo: il tocco passa alla posizione successiva. `tuning` senza capotasto: i tasti partono da lì. */
class ChordView(ctx: Context, private val chord: Chord, private val tuning: IntArray, latin: Boolean) : View(ctx) {
    private val name = chord.name(latin)
    private val shapes = Shapes.of(chord, tuning)
    private var index = 0
    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.color_text_muted) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.color_text); textAlign = Paint.Align.CENTER }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.color_accent) }

    init {
        setBackgroundResource(R.drawable.bg_card)
        if (shapes.size > 1) setOnClickListener { index = (index + 1) % shapes.size; describe(); invalidate() }
        describe()
    }

    private fun describe() {
        val frets = shapes.getOrNull(index)?.joinToString(" ") { if (it < 0) "muta" else "$it" } ?: "nessuna posizione"
        contentDescription = "$name: $frets" + if (shapes.size > 1) ", posizione ${index + 1} di ${shapes.size}" else ""
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (148 * d).toInt())

    override fun onDraw(c: Canvas) {
        ink.typeface = Typeface.DEFAULT_BOLD; ink.textSize = 17 * d
        c.drawText(name, width / 2f, 23 * d, ink)
        ink.typeface = Typeface.DEFAULT; ink.textSize = 11 * d
        val sh = shapes.getOrNull(index) ?: run { c.drawText("—", width / 2f, 80 * d, ink); return }
        val step = minOf(13 * d, (width - 44 * d) / (sh.size - 1))
        val row = 18 * d
        val left = (width - step * (sh.size - 1)) / 2
        val top = 48 * d
        val fretted = sh.filter { it > 0 }
        val first = if ((fretted.maxOrNull() ?: 0) <= 4) 1 else fretted.min()
        val rows = maxOf(4, (fretted.maxOrNull() ?: 0) - first + 1)
        line.strokeWidth = d
        for (s in sh.indices) c.drawLine(left + s * step, top, left + s * step, top + rows * row, line)
        for (f in 0..rows) {
            line.strokeWidth = if (f == 0 && first == 1) 4 * d else d
            c.drawLine(left, top + f * row, left + step * (sh.size - 1), top + f * row, line)
        }
        if (first > 1) c.drawText("$first°", left - 14 * d, top + row * 0.65f, ink)
        for ((s, f) in sh.withIndex()) {
            val x = left + s * step
            if (f <= 0) c.drawText(if (f < 0) "×" else "○", x, top - 6 * d, ink)
            else c.drawCircle(x, top + (f - first + 0.5f) * row, 5 * d, dot)
        }
        if (shapes.size > 1) for (i in shapes.indices)
            c.drawCircle(width / 2f + (i - (shapes.size - 1) / 2f) * 9 * d, height - 12 * d, 2.5f * d, if (i == index) dot else line)
    }
}
