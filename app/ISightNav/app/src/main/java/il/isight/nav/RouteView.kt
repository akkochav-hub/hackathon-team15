package il.isight.nav

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import il.isight.nav.guide.LatLng
import il.isight.nav.guide.Step
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * A simple drawing of the route for the help screen (no map, so no extra Google API):
 * the part already done in grey, the rest in blue (bus rides dashed, in orange),
 * the user as a blue dot and the destination as a red dot. North is up.
 */
class RouteView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private var steps: List<Step> = emptyList()
    private var current = 0
    private var here: LatLng? = null
    private var destination: LatLng? = null

    private val density = resources.displayMetrics.density
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EEF3FA") }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    fun show(steps: List<Step>, current: Int, here: LatLng?, destination: LatLng?) {
        this.steps = steps
        this.current = current
        this.here = here
        this.destination = destination
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, 16 * density, 16 * density, background)

        val points = steps.flatMap { it.path } + listOfNotNull(here, destination)
        if (points.isEmpty()) return

        // Flat projection: fine for a city-sized route.
        val midLat = (points.minOf { it.lat } + points.maxOf { it.lat }) / 2
        val kx = cos(Math.toRadians(midLat))
        val minX = points.minOf { it.lng * kx }
        val maxX = points.maxOf { it.lng * kx }
        val minY = points.minOf { it.lat }
        val maxY = points.maxOf { it.lat }
        val pad = 24 * density
        val spanX = max(maxX - minX, 1e-6)
        val spanY = max(maxY - minY, 1e-6)
        val scale = min((width - 2 * pad) / spanX, (height - 2 * pad) / spanY)
        val offX = (width - spanX * scale) / 2
        val offY = (height - spanY * scale) / 2
        fun x(p: LatLng) = (offX + (p.lng * kx - minX) * scale).toFloat()
        fun y(p: LatLng) = (offY + (maxY - p.lat) * scale).toFloat()

        steps.forEachIndexed { k, step ->
            if (step.path.size < 2) return@forEachIndexed
            val ride = step is Step.Ride
            line.strokeWidth = (if (k >= current) 7 else 5) * density
            line.color = when {
                k < current -> Color.parseColor("#9AA3B5")
                ride -> Color.parseColor("#F08A24")
                else -> Color.parseColor("#0BB3D6")
            }
            line.pathEffect = if (ride) DashPathEffect(floatArrayOf(18 * density, 10 * density), 0f) else null
            val path = Path()
            path.moveTo(x(step.path[0]), y(step.path[0]))
            for (p in step.path.drop(1)) path.lineTo(x(p), y(p))
            canvas.drawPath(path, line)
        }
        line.pathEffect = null

        destination?.let { drawDot(canvas, x(it), y(it), Color.parseColor("#D93A44")) }
        here?.let { drawDot(canvas, x(it), y(it), Color.parseColor("#1E6FE8")) }
    }

    private fun drawDot(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        dot.color = Color.WHITE
        canvas.drawCircle(cx, cy, 11 * density, dot)
        dot.color = color
        canvas.drawCircle(cx, cy, 8 * density, dot)
    }
}
