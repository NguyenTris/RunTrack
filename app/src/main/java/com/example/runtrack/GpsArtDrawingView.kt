package com.example.runtrack

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.roundToInt

class GpsArtDrawingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val MIN_POINT_STEP_PX = 12f
        private const val STROKE_COLOR_CYAN = 0xFF00F0FF.toInt()
    }

    var isDrawingEnabled: Boolean = false
    var onStrokeFinished: ((List<Point>) -> Unit)? = null

    private val strokePoints = mutableListOf<Point>()
    private val previewPath = Path()
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = STROKE_COLOR_CYAN
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 9f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!previewPath.isEmpty) {
            canvas.drawPath(previewPath, strokePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isDrawingEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleActionDown(event.x, event.y)
            MotionEvent.ACTION_MOVE -> handleActionMove(event.x, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handleActionEnd()
            else -> return false
        }
        return true
    }

    private fun handleActionDown(x: Float, y: Float) {
        parent?.requestDisallowInterceptTouchEvent(true)
        strokePoints.clear()
        previewPath.reset()
        strokePoints.add(Point(x.roundToInt(), y.roundToInt()))
        previewPath.moveTo(x, y)
        previewPath.lineTo(x + 0.1f, y + 0.1f)
        invalidate()
    }

    private fun handleActionMove(x: Float, y: Float) {
        val last = strokePoints.lastOrNull()
        if (last == null || hypot(x - last.x, y - last.y) >= MIN_POINT_STEP_PX) {
            strokePoints.add(Point(x.roundToInt(), y.roundToInt()))
            previewPath.lineTo(x, y)
            invalidate()
        }
    }

    private fun handleActionEnd() {
        val captured = strokePoints.toList()
        strokePoints.clear()
        previewPath.reset()
        postInvalidate()
        parent?.requestDisallowInterceptTouchEvent(false)
        if (captured.isNotEmpty()) {
            onStrokeFinished?.invoke(captured)
        }
    }
}
