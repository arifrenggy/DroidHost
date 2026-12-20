package site.arifrenggy.droidhost

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.LinearLayout

/**
 * Original DroidHost canvas views: a dotted-grid container that
 * draws elbow connection lines between service tiles and the
 * database tiles they link to, plus small line charts for metrics
 * history and tile sparklines. No third-party chart code.
 */
class DotGridLayout(
    context: Context,
    private val dotColor: Int,
    private val lineColor: Int,
) : LinearLayout(context) {

    /** (from tile, to tile) pairs drawn as elbow connectors. */
    var connections: List<Pair<View, View>> = emptyList()

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = dotColor
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.FILL
    }

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val spacing = 22f * density
        val radius = 1.6f * density
        var y = spacing / 2
        while (y < height) {
            var x = spacing / 2
            while (x < width) {
                canvas.drawCircle(x, y, radius, dotPaint)
                x += spacing
            }
            y += spacing
        }
        connections.forEach { (from, to) ->
            if (from.width == 0 || to.width == 0) return@forEach
            val startX = from.left + from.width * 0.18f
            val startY = from.bottom.toFloat()
            val endX = to.left + to.width * 0.18f
            val endY = to.top.toFloat()
            val midY = (startY + endY) / 2f
            val path = Path().apply {
                moveTo(startX, startY)
                lineTo(startX, midY)
                lineTo(endX, midY)
                lineTo(endX, endY)
            }
            canvas.drawPath(path, linePaint)
            canvas.drawCircle(startX, startY, 3.5f * density, nodePaint)
            canvas.drawCircle(endX, endY, 3.5f * density, nodePaint)
        }
    }
}

/** Tiny trend line for a service tile; flat when data is flat. */
class SparklineView(
    context: Context,
    private val values: List<Double>,
    private val lineColor: Int,
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        alpha = 36
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.size < 2 || width == 0 || height == 0) return
        val min = values.min()
        val max = values.max()
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val pad = 2f * resources.displayMetrics.density
        fun xAt(i: Int) = pad + (width - 2 * pad) * i / (values.size - 1)
        fun yAt(v: Double) =
            (height - pad - (height - 2 * pad) * ((v - min) / range)).toFloat()
        val line = Path()
        val fill = Path()
        values.forEachIndexed { i, v ->
            if (i == 0) {
                line.moveTo(xAt(i), yAt(v))
                fill.moveTo(xAt(i), height.toFloat())
                fill.lineTo(xAt(i), yAt(v))
            } else {
                line.lineTo(xAt(i), yAt(v))
                fill.lineTo(xAt(i), yAt(v))
            }
        }
        fill.lineTo(xAt(values.size - 1), height.toFloat())
        fill.close()
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, paint)
    }
}

/**
 * Metrics history chart with a soft fill and min/max gridlines.
 * Labels live in surrounding TextViews so text stays accessible.
 */
class LineChartView(
    context: Context,
    private val values: List<Double>,
    private val lineColor: Int,
    private val gridColor: Int,
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        alpha = 30
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = gridColor
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val density = resources.displayMetrics.density
        val padX = 4f * density
        val padY = 8f * density
        // Gridlines at top / middle / bottom.
        listOf(padY, height / 2f, height - padY).forEach { gy ->
            canvas.drawLine(padX, gy, width - padX, gy, gridPaint)
        }
        if (values.isEmpty()) return
        if (values.size == 1) {
            canvas.drawCircle(
                width / 2f, height / 2f, 3.5f * density, dotPaint,
            )
            return
        }
        val min = minOf(0.0, values.min())
        val max = values.max().takeIf { it > min } ?: (min + 1.0)
        fun xAt(i: Int) = padX + (width - 2 * padX) * i / (values.size - 1)
        fun yAt(v: Double) =
            (height - padY - (height - 2 * padY) * ((v - min) / (max - min)))
                .toFloat()
        val line = Path()
        val fill = Path()
        values.forEachIndexed { i, v ->
            if (i == 0) {
                line.moveTo(xAt(i), yAt(v))
                fill.moveTo(xAt(i), height - padY)
                fill.lineTo(xAt(i), yAt(v))
            } else {
                line.lineTo(xAt(i), yAt(v))
                fill.lineTo(xAt(i), yAt(v))
            }
        }
        fill.lineTo(xAt(values.size - 1), height - padY)
        fill.close()
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, paint)
        canvas.drawCircle(
            xAt(values.size - 1), yAt(values.last()),
            3.5f * density, dotPaint,
        )
    }
}
