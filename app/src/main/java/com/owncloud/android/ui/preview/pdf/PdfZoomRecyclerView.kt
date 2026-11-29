/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Page list with pinch zoom. The rows keep their fit-width layout and are drawn scaled from the left edge
 * ([zoom], [panX]), so the scroll geometry of the pages does not change with the zoom.
 *
 * Vertically, the list keeps scrolling itself: touch events reach it scaled by 1 / [zoom], so pages follow the
 * finger, and a bottom padding of `height × (1 - 1 / zoom)` shrinks the laid-out viewport to the part that is on
 * screen, so the end of the document stays reachable. Horizontally, a zoomed page pans with [panX].
 */
internal class PdfZoomRecyclerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    RecyclerView(context, attrs) {

    /** Scale of the pages, 1 for fit-width. */
    var zoom = 1f
        private set

    /** Horizontal offset of the scaled pages, between `width × (1 - zoom)` and 0. */
    private var panX = 0f

    /** Called with the zoom once a pinch ends, so pages can be rendered for it. */
    var onZoomSettled: ((Float) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    /** True from the start of a pinch until every finger is lifted. */
    private var pinching = false
    private var scrollRemainder = 0f
    private val touchToLayout = Matrix()
    private val fitOverScrollMode = overScrollMode

    private var panPointerId = MotionEvent.INVALID_POINTER_ID
    private var lastPanX = 0f
    private var panDistance = 0f
    private var panning = false
    private var velocityTracker: VelocityTracker? = null
    private val panFling = OverScroller(context)
    private val panFlingStep = object : Runnable {
        override fun run() {
            if (!panFling.computeScrollOffset()) return
            setPan(panFling.currX.toFloat())
            postOnAnimation(this)
        }
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                if (!pinching) {
                    pinching = true
                    stopScroll()
                    panFling.forceFinished(true)
                    // The list may have started a drag with the first finger; end it.
                    val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                    super@PdfZoomRecyclerView.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomTo(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                // Barely zoomed in reads as fit-width with a sideways offset; snap back instead.
                if (zoom < SNAP_TO_FIT_ZOOM) zoomTo(1f, detector.focusX, detector.focusY)
                onZoomSettled?.invoke(zoom)
            }
        }
    ).apply {
        // Double tap toggles the reading chrome; it must not start a zoom.
        isQuickScaleEnabled = false
    }

    /**
     * Scales the pages to [newZoom] around the focal point ([focusX], [focusY]) in view coordinates, so the
     * content under it stays in place.
     */
    private fun zoomTo(newZoom: Float, focusX: Float, focusY: Float) {
        val target = newZoom.coerceIn(1f, MAX_ZOOM)
        if (target == zoom) return
        val contentX = (focusX - panX) / zoom
        val oldLayoutY = focusY / zoom
        zoom = target
        updateViewportPadding()
        // Content at layout y = focusY / oldZoom must move to focusY / newZoom.
        scrollRemainder += oldLayoutY - focusY / zoom
        val scroll = scrollRemainder.roundToInt()
        scrollRemainder -= scroll
        if (scroll != 0) scrollBy(0, scroll)
        // Edge effects are drawn unscaled at the padded viewport's edge, mid-screen while zoomed.
        overScrollMode = if (zoom > 1f) OVER_SCROLL_NEVER else fitOverScrollMode
        setPan(focusX - contentX * zoom)
    }

    private fun setPan(x: Float) {
        panX = x.coerceIn(minPan(), 0f)
        invalidate()
    }

    private fun minPan(): Float = width * (1f - zoom)

    private fun updateViewportPadding() {
        val bottom = (height * (1f - 1f / zoom)).roundToInt()
        if (bottom != paddingBottom) setPadding(paddingLeft, paddingTop, paddingRight, bottom)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateViewportPadding()
        setPan(panX)
    }

    /** Converts a point on screen (relative to this view) to the page layout. */
    fun layoutX(viewX: Float): Float = (viewX - panX) / zoom

    fun layoutY(viewY: Float): Float = viewY / zoom

    override fun dispatchDraw(canvas: Canvas) {
        if (zoom == 1f && panX == 0f) {
            super.dispatchDraw(canvas)
            return
        }
        val save = canvas.save()
        canvas.translate(panX, 0f)
        canvas.scale(zoom, zoom)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (pinching) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                pinching = false
                endPan()
            }
            return true
        }
        if (zoom == 1f) return super.dispatchTouchEvent(event)
        trackPan(event)
        // The list sees the touch in page layout coordinates, so a drag scrolls the pages as far as the finger moves.
        val transformed = MotionEvent.obtain(event)
        touchToLayout.setTranslate(-panX, 0f)
        touchToLayout.postScale(1f / zoom, 1f / zoom)
        transformed.transform(touchToLayout)
        return try {
            super.dispatchTouchEvent(transformed)
        } finally {
            transformed.recycle()
        }
    }

    private fun trackPan(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panFling.forceFinished(true)
                panPointerId = event.getPointerId(0)
                lastPanX = event.x
                panDistance = 0f
                panning = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val index = event.findPointerIndex(panPointerId)
                if (index < 0) return
                val dx = event.getX(index) - lastPanX
                lastPanX = event.getX(index)
                if (!panning) {
                    panDistance += abs(dx)
                    if (panDistance <= touchSlop) return
                    panning = true
                }
                setPan(panX + dx)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                velocityTracker?.addMovement(event)
                if (event.getPointerId(event.actionIndex) == panPointerId) {
                    val next = if (event.actionIndex == 0) 1 else 0
                    panPointerId = event.getPointerId(next)
                    lastPanX = event.getX(next)
                }
            }

            MotionEvent.ACTION_UP -> {
                velocityTracker?.let { tracker ->
                    tracker.addMovement(event)
                    tracker.computeCurrentVelocity(VELOCITY_UNITS_MS, maxFlingVelocity.toFloat())
                    val velocity = tracker.getXVelocity(panPointerId)
                    if (panning && abs(velocity) > minFlingVelocity) flingPan(velocity)
                }
                endPan()
            }

            MotionEvent.ACTION_CANCEL -> endPan()
        }
    }

    private fun flingPan(velocity: Float) {
        panFling.fling(panX.roundToInt(), 0, velocity.roundToInt(), 0, minPan().roundToInt(), 0, 0, 0)
        postOnAnimation(panFlingStep)
    }

    private fun endPan() {
        panPointerId = MotionEvent.INVALID_POINTER_ID
        panning = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onDetachedFromWindow() {
        panFling.forceFinished(true)
        removeCallbacks(panFlingStep)
        endPan()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val MAX_ZOOM = 4f
        const val SNAP_TO_FIT_ZOOM = 1.05f
        const val VELOCITY_UNITS_MS = 1000
    }
}
