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
    var isMapGesturesEnabled: Boolean = true
    var onStrokeFinished: ((List<Point>) -> Unit)? = null
    var onMapTransform: ((zoomDelta: Float, scrollDx: Float, scrollDy: Float) -> Unit)? = null

    private val strokePoints = mutableListOf<Point>()
    private val previewPath = Path()
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var isMultiTouchGesture: Boolean = false
    private var lastSpan: Float = 0f
    private var lastMidX: Float = 0f
    private var lastMidY: Float = 0f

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
            MotionEvent.ACTION_DOWN -> handleActionDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> if (isMapGesturesEnabled) startMultiTouchGesture(event)
            MotionEvent.ACTION_MOVE -> handleMoveEvent(event)
            MotionEvent.ACTION_POINTER_UP -> handlePointerUp(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handleActionEnd()
            else -> return false
        }
        return true
    }

    private fun handleActionDown(event: MotionEvent) {
        parent?.requestDisallowInterceptTouchEvent(true)
        activePointerId = event.getPointerId(0)
        isMultiTouchGesture = false
        strokePoints.clear()
        previewPath.reset()
        val x = event.x
        val y = event.y
        strokePoints.add(Point(x.roundToInt(), y.roundToInt()))
        previewPath.moveTo(x, y)
        previewPath.lineTo(x + 0.1f, y + 0.1f)
        invalidate()
    }

    private fun startMultiTouchGesture(event: MotionEvent) {
        if (event.pointerCount < 2) return
        activePointerId = MotionEvent.INVALID_POINTER_ID
        isMultiTouchGesture = true
        strokePoints.clear()
        previewPath.reset()
        invalidate()
        val x0 = event.getX(0)
        val y0 = event.getY(0)
        val x1 = event.getX(1)
        val y1 = event.getY(1)
        lastSpan = MapGestureMath.computeTwoFingerSpan(x0, y0, x1, y1)
        val (midX, midY) = MapGestureMath.computeMidpoint(x0, y0, x1, y1)
        lastMidX = midX
        lastMidY = midY
    }

    private fun handleMoveEvent(event: MotionEvent) {
        if (isMultiTouchGesture) {
            if (event.pointerCount >= 2 && isMapGesturesEnabled) {
                handleMultiTouchMove(event)
            }
            return
        }
        val pointerIndex = event.findPointerIndex(activePointerId)
        if (pointerIndex >= 0 && pointerIndex < event.pointerCount) {
            handleActionMove(event.getX(pointerIndex), event.getY(pointerIndex))
        }
    }

    private fun handleMultiTouchMove(event: MotionEvent) {
        val x0 = event.getX(0)
        val y0 = event.getY(0)
        val x1 = event.getX(1)
        val y1 = event.getY(1)
        val currSpan = MapGestureMath.computeTwoFingerSpan(x0, y0, x1, y1)
        val (currMidX, currMidY) = MapGestureMath.computeMidpoint(x0, y0, x1, y1)
        val zoomDelta = MapGestureMath.computeZoomDelta(lastSpan, currSpan)
        val (scrollDx, scrollDy) = MapGestureMath.computePanScrollDelta(lastMidX, lastMidY, currMidX, currMidY)
        lastSpan = currSpan
        lastMidX = currMidX
        lastMidY = currMidY
        onMapTransform?.invoke(zoomDelta, scrollDx, scrollDy)
    }

    private fun handlePointerUp(event: MotionEvent) {
        if (isMultiTouchGesture) {
            if (event.pointerCount <= 2) lastSpan = 0f
            return
        }
        if (event.getPointerId(event.actionIndex) == activePointerId) {
            handleActionEnd()
        }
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
        val wasMultiTouch = isMultiTouchGesture
        activePointerId = MotionEvent.INVALID_POINTER_ID
        isMultiTouchGesture = false
        lastSpan = 0f
        val captured = if (wasMultiTouch) emptyList() else strokePoints.toList()
        strokePoints.clear()
        previewPath.reset()
        postInvalidate()
        parent?.requestDisallowInterceptTouchEvent(false)
        if (captured.isNotEmpty()) {
            onStrokeFinished?.invoke(captured)
        }
    }
}
