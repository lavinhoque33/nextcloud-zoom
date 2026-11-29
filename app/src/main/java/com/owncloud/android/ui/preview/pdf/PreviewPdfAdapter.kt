/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Nextcloud GmbH
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.owncloud.android.databinding.PreviewPdfPageItemBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil

internal class PreviewPdfAdapter(
    private val renderer: PdfPageRenderer,
    private val aspectRatios: DoubleArray,
    private val renderScope: CoroutineScope
) : RecyclerView.Adapter<PreviewPdfAdapter.ViewHolder>() {
    private var viewportWidth = 0

    /** Resolution multiplier for page bitmaps, so zoomed pages stay sharp. */
    private var renderZoom = 1f

    private val renderWidth: Int
        get() = (viewportWidth * renderZoom).toInt()

    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    class ViewHolder(val binding: PreviewPdfPageItemBinding) : RecyclerView.ViewHolder(binding.root) {
        var pageIndex = RecyclerView.NO_POSITION
        var pageWidth = 0
        var renderJob: Job? = null
        private var renderJobWidth = 0

        /** Width the shown bitmap was rendered for, 0 when no page is shown. */
        var shownWidth = 0
            private set

        fun showPage(bitmap: Bitmap, renderWidth: Int) {
            shownWidth = renderWidth
            // Row geometry comes from the PDF metadata; swapping the drawable must not request a layout.
            binding.page.setImageDrawable(object : BitmapDrawable(binding.page.resources, bitmap) {
                override fun getIntrinsicWidth(): Int = -1

                override fun getIntrinsicHeight(): Int = -1
            })
        }

        fun isRendering(renderWidth: Int): Boolean = renderJob?.isActive == true && renderJobWidth == renderWidth

        fun startRender(renderWidth: Int, job: Job) {
            renderJob = job
            renderJobWidth = renderWidth
        }

        fun cancelRender() {
            renderJob?.cancel()
            renderJob = null
        }

        fun unbind() {
            cancelRender()
            pageIndex = RecyclerView.NO_POSITION
            shownWidth = 0
            if (binding.page.drawable != null) binding.page.setImageDrawable(null)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = PreviewPdfPageItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun getItemCount(): Int = if (viewportWidth > 0) aspectRatios.size else 0

    fun updateViewportWidth(width: Int) {
        if (width <= 0 || width == viewportWidth) return
        val wasEmpty = viewportWidth == 0
        viewportWidth = width
        if (wasEmpty) {
            notifyItemRangeInserted(0, itemCount)
        } else {
            notifyItemRangeChanged(0, itemCount)
        }
    }

    /** Re-renders the attached pages for [zoom]; the current bitmaps stay up until the new ones are ready. */
    fun updateRenderZoom(zoom: Float) {
        // Steps of half a zoom level, so small pinch adjustments don't re-render.
        val stepped = ceil(zoom * 2f) / 2f
        if (stepped == renderZoom) return
        renderZoom = stepped
        notifyItemRangeChanged(0, itemCount)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (holder.pageIndex != position || holder.pageWidth != viewportWidth) {
            holder.unbind()
            holder.pageIndex = position
            holder.pageWidth = viewportWidth
            val height = pageHeight(viewportWidth, aspectRatios[position])
            val params = holder.itemView.layoutParams
            if (params.height != height) {
                params.height = height
                holder.itemView.layoutParams = params
            }
        }
        if (holder.itemView.isAttachedToWindow) renderPage(holder)
    }

    override fun onViewAttachedToWindow(holder: ViewHolder) {
        renderPage(holder)
    }

    override fun onViewDetachedFromWindow(holder: ViewHolder) {
        holder.cancelRender()
    }

    override fun onViewRecycled(holder: ViewHolder) {
        holder.unbind()
    }

    private fun renderPage(holder: ViewHolder) {
        val index = holder.pageIndex
        val width = renderWidth
        if (index == RecyclerView.NO_POSITION || holder.pageWidth != viewportWidth ||
            holder.shownWidth == width || holder.isRendering(width)
        ) {
            return
        }
        holder.cancelRender()

        val zoomed = renderZoom > 1f
        val cached = renderer.cachedPage(index, viewportWidth)
        if (cached != null && (!zoomed || holder.shownWidth == 0)) {
            // While zoomed, a cached fit-width page stands in until the sharper one is ready.
            holder.showPage(cached, viewportWidth)
            if (!zoomed) return
        }

        val height = pageHeight(width, aspectRatios[index])
        holder.startRender(
            width,
            renderScope.launch {
                val bitmap = renderer.renderPage(index, width, height, zoomed)
                if (width == renderWidth) holder.showPage(bitmap, width)
            }
        )
    }

    companion object {
        /** Height of a page shown at [width]; the list's scroll geometry depends on it matching the rows. */
        fun pageHeight(width: Int, aspectRatio: Double): Int = (width * aspectRatio).toInt().coerceAtLeast(1)
    }
}
