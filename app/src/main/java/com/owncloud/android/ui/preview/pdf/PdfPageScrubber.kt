/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.owncloud.android.R
import kotlin.math.roundToLong

/**
 * Page slider for the PDF viewer, drawn over the page list: a handle on the right edge plus a "page / total"
 * label next to it. It appears while the list scrolls, hides again after a pause, and dragging the handle
 * scrolls through the document. Touches away from the visible handle pass through to the pages.
 */
internal class PdfPageScrubber @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {

    private val thumbWidth = dp(THUMB_WIDTH_DP)
    private val thumbHeight = dp(THUMB_HEIGHT_DP)
    private val edgeMargin = dp(EDGE_MARGIN_DP)
    private val touchWidth = dp(TOUCH_WIDTH_DP)
    private val touchSlop = dp(TOUCH_SLOP_DP)
    private val labelGap = dp(LABEL_GAP_DP)
    private val labelPaddingHorizontal = dp(LABEL_PADDING_HORIZONTAL_DP)
    private val labelPaddingVertical = dp(LABEL_PADDING_VERTICAL_DP)
    private val labelRadius = dp(LABEL_RADIUS_DP)
    private val pageGap = 2 * resources.getDimensionPixelSize(R.dimen.pdf_page_vertical_margin)

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = THUMB_COLOR }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LABEL_BACKGROUND_COLOR }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LABEL_TEXT_SP, resources.displayMetrics)
    }
    private val thumbRect = RectF()
    private val labelRect = RectF()
    private val windowLocation = IntArray(2)
    private var gestureInsetTop = 0f
    private var gestureInsetBottom = 0f

    private var recycler: RecyclerView? = null
    private var aspectRatios = DoubleArray(0)
    private var positions: PdfScrollPositions? = null
    private var positionsWidth = -1

    /** Handle position along the track, 0 at the document start and 1 at its end. */
    private var progress = 0f
    private var page = 0
    private var label = ""
    private var dragging = false
    private var introduced = false
    private var grabOffset = 0f

    private val hide = Runnable { animate().alpha(0f).setDuration(FADE_OUT_MS) }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if (dragging) return
            // dy == 0 means a layout changed the visible pages (first layout, resize, toolbar toggle).
            when {
                dy != 0 || !introduced -> if (syncWithList()) {
                    // Shown once when the document opens, so the page count and the handle are discoverable.
                    introduced = true
                    reveal()
                }

                else -> syncWithList()
            }
        }
    }

    init {
        alpha = 0f
    }

    fun attach(recycler: RecyclerView, aspectRatios: DoubleArray) {
        this.recycler = recycler
        this.aspectRatios = aspectRatios
        positions = null
        introduced = false
        recycler.addOnScrollListener(scrollListener)
    }

    fun detach() {
        recycler?.removeOnScrollListener(scrollListener)
        recycler = null
        positions = null
        dragging = false
        removeCallbacks(hide)
        animate().cancel()
        alpha = 0f
    }

    private val trackTop: Float
        get() = paddingTop + gestureInsetTop + edgeMargin

    private val trackLength: Float
        get() = (height - paddingBottom - gestureInsetBottom - edgeMargin - thumbHeight - trackTop).coerceAtLeast(0f)

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateGestureInsets()
    }

    /**
     * Keeps the track out of the system gesture areas at the screen edges: in full screen the pages reach under
     * them, and a drag starting there would pull down the status bar or go home instead of moving the handle.
     */
    private fun updateGestureInsets() {
        val insets = ViewCompat.getRootWindowInsets(this)
            ?.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())
            ?: Insets.NONE
        getLocationInWindow(windowLocation)
        val bottomGap = rootView.height - windowLocation[1] - height
        gestureInsetTop = (insets.top - windowLocation[1]).coerceAtLeast(0).toFloat()
        gestureInsetBottom = (insets.bottom - bottomGap).coerceAtLeast(0).toFloat()
    }

    private fun viewportHeight(list: RecyclerView): Int = list.height - list.paddingTop - list.paddingBottom

    /** Positions for the list's current width; rebuilt when the width (and so every page height) changes. */
    private fun positions(list: RecyclerView): PdfScrollPositions? {
        val width = list.width - list.paddingLeft - list.paddingRight
        if (width <= 0) return null
        if (positionsWidth != width || positions == null) {
            positions = PdfScrollPositions(
                IntArray(aspectRatios.size) { PreviewPdfAdapter.pageHeight(width, aspectRatios[it]) + pageGap }
            )
            positionsWidth = width
        }
        return positions
    }

    /** Moves the handle to the list's scroll position; false if the document doesn't need a slider. */
    private fun syncWithList(): Boolean {
        val list = recycler ?: return false
        val scroll = positions(list) ?: return false
        val maxScroll = scroll.maxScroll(viewportHeight(list))
        if (scroll.pageCount < 2 || maxScroll == 0L) return false
        val first = list.getChildAt(0) ?: return false
        val index = list.getChildAdapterPosition(first)
        if (index == RecyclerView.NO_POSITION) return false
        val topMargin = (first.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0
        val offset = scroll.rowTop(index) - (first.top - topMargin - list.paddingTop)
        progress = (offset.toFloat() / maxScroll).coerceIn(0f, 1f)
        showPage(scroll.currentPage(offset, viewportHeight(list)), scroll.pageCount)
        return true
    }

    private fun showPage(index: Int, count: Int) {
        if (index != page || label.isEmpty()) {
            page = index
            label = context.getString(R.string.pdf_page_position, index + 1, count)
        }
        invalidate()
    }

    private fun reveal() {
        removeCallbacks(hide)
        animate().cancel()
        if (alpha < 1f) animate().alpha(1f).setDuration(FADE_IN_MS)
        if (!dragging) postDelayed(hide, HIDE_DELAY_MS)
    }

    private fun thumbTop(): Float = trackTop + progress * trackLength

    private fun hitsThumb(event: MotionEvent): Boolean {
        val top = thumbTop()
        return event.x >= width - paddingRight - touchWidth &&
            event.y >= top - touchSlop && event.y <= top + thumbHeight + touchSlop
    }

    // Dragging the handle is not a click; the page list stays the accessible way to scroll.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        // While hidden, every touch belongs to the pages underneath.
        MotionEvent.ACTION_DOWN -> if (alpha > 0f && recycler != null && hitsThumb(event)) {
            dragging = true
            grabOffset = event.y - thumbTop()
            parent?.requestDisallowInterceptTouchEvent(true)
            reveal()
            dragTo(event.y)
            true
        } else {
            false
        }

        MotionEvent.ACTION_MOVE -> {
            if (dragging) dragTo(event.y)
            dragging
        }

        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            val wasDragging = dragging
            dragging = false
            if (wasDragging) reveal()
            wasDragging
        }

        else -> dragging
    }

    private fun dragTo(y: Float) {
        val list = recycler ?: return
        val scroll = positions(list) ?: return
        val layoutManager = list.layoutManager as? LinearLayoutManager ?: return
        val viewport = viewportHeight(list)
        val length = trackLength
        progress = if (length > 0f) ((y - grabOffset - trackTop) / length).coerceIn(0f, 1f) else 0f
        val target = (progress * scroll.maxScroll(viewport)).roundToLong()
        val index = scroll.pageAt(target)
        layoutManager.scrollToPositionWithOffset(index, -(target - scroll.rowTop(index)).toInt())
        showPage(scroll.currentPage(target, viewport), scroll.pageCount)
    }

    override fun onDraw(canvas: Canvas) {
        if (label.isEmpty()) return
        val right = width - paddingRight - edgeMargin
        val top = thumbTop()
        thumbRect.set(right - thumbWidth, top, right, top + thumbHeight)
        canvas.drawRoundRect(thumbRect, thumbWidth / 2, thumbWidth / 2, thumbPaint)

        val metrics = textPaint.fontMetrics
        val textHeight = metrics.descent - metrics.ascent
        val centerY = top + thumbHeight / 2
        val labelRight = thumbRect.left - labelGap
        labelRect.set(
            labelRight - textPaint.measureText(label) - 2 * labelPaddingHorizontal,
            centerY - textHeight / 2 - labelPaddingVertical,
            labelRight,
            centerY + textHeight / 2 + labelPaddingVertical
        )
        canvas.drawRoundRect(labelRect, labelRadius, labelRadius, labelPaint)
        canvas.drawText(
            label,
            labelRect.left + labelPaddingHorizontal,
            centerY - (metrics.ascent + metrics.descent) / 2,
            textPaint
        )
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hide)
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private companion object {
        const val THUMB_WIDTH_DP = 6f
        const val THUMB_HEIGHT_DP = 44f
        const val EDGE_MARGIN_DP = 6f
        const val TOUCH_WIDTH_DP = 48f
        const val TOUCH_SLOP_DP = 16f
        const val LABEL_GAP_DP = 8f
        const val LABEL_PADDING_HORIZONTAL_DP = 10f
        const val LABEL_PADDING_VERTICAL_DP = 5f
        const val LABEL_RADIUS_DP = 12f
        const val LABEL_TEXT_SP = 14f
        const val THUMB_COLOR = 0xCC424242.toInt()
        const val LABEL_BACKGROUND_COLOR = 0xE6212121.toInt()
        const val FADE_IN_MS = 120L
        const val FADE_OUT_MS = 300L
        const val HIDE_DELAY_MS = 1500L
    }
}
