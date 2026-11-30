/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Nextcloud GmbH
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import android.os.Bundle
import android.view.GestureDetector
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import androidx.annotation.StringRes
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnAttach
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.recyclerview.widget.RecyclerView
import com.nextcloud.utils.MenuUtils
import com.nextcloud.utils.SnackbarUtil
import com.nextcloud.utils.extensions.getParcelableArgument
import com.owncloud.android.R
import com.owncloud.android.databinding.PreviewPdfFragmentBinding
import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.lib.common.utils.Log_OC
import com.owncloud.android.ui.activity.BaseActivity
import com.owncloud.android.ui.activity.FileDisplayActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt

class PreviewPdfFragment : Fragment(R.layout.preview_pdf_fragment) {
    private lateinit var file: OCFile
    private var restoreReadingChrome: (() -> Unit)? = null
    private val readingCopy: PdfReadingCopyViewModel by viewModels()

    companion object {
        private const val ARG_FILE = "FILE"
        private const val STATE_FULLSCREEN = "pdfFullscreen"

        @JvmStatic
        fun newInstance(file: OCFile): PreviewPdfFragment = PreviewPdfFragment().apply {
            arguments = Bundle().apply {
                putParcelable(ARG_FILE, file)
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val binding = PreviewPdfFragmentBinding.bind(view)
        val recycler = binding.pdfRecycler
        val owner = viewLifecycleOwner
        file = requireArguments().getParcelableArgument(ARG_FILE, OCFile::class.java)!!
        recycler.contentDescription = file.fileName
        bindReadingGestures(recycler)
        if (savedInstanceState?.getBoolean(STATE_FULLSCREEN) == true) {
            recycler.doOnAttach { hideReadingChrome() }
        }
        owner.lifecycleScope.launch {
            val path = if (file.isDown) file.storagePath else readingCopyPath(binding)
            path ?: return@launch
            try {
                PdfPageRenderer.withDocument(path) { renderer ->
                    displayPages(recycler, binding.pdfPageScrubber, renderer, renderer.readPageAspectRatios())
                }
            } catch (e: SecurityException) {
                Log_OC.e(this@PreviewPdfFragment, "Trying to open a password-protected PDF", e)
                owner.lifecycle.withResumed { closeWithError(R.string.pdf_password_protected) }
            } catch (e: IOException) {
                Log_OC.e(this@PreviewPdfFragment, "Unable to read PDF", e)
                owner.lifecycle.withResumed { closeWithError(R.string.pdf_unreadable) }
            }
        }
    }

    /**
     * Opens a PDF that is not on the device from the reading cache, downloading it first with a progress bar when the
     * cache has no copy of its current version. Returns the copy's path, or null after closing the reader when the
     * download failed.
     */
    private suspend fun readingCopyPath(binding: PreviewPdfFragmentBinding): String? {
        val progress = binding.pdfDownloadProgress
        val user = (activity as? BaseActivity)?.user?.orElse(null)
        if (user == null) {
            viewLifecycleOwner.lifecycle.withResumed { closeWithError(R.string.pdf_download_failed) }
            return null
        }
        readingCopy.load(user, file)
        progress.isIndeterminate = file.fileLength <= 0
        val state = readingCopy.state
            .onEach { state ->
                progress.isVisible = state is PdfReadingCopyViewModel.State.Downloading
                (state as? PdfReadingCopyViewModel.State.Downloading)?.percent?.let {
                    progress.setProgressCompat(it, true)
                }
            }
            .first { it is PdfReadingCopyViewModel.State.Ready || it is PdfReadingCopyViewModel.State.Failed }
        return when (state) {
            is PdfReadingCopyViewModel.State.Ready -> state.path

            else -> {
                viewLifecycleOwner.lifecycle.withResumed { closeWithError(R.string.pdf_download_failed) }
                null
            }
        }
    }

    private fun bindReadingGestures(recycler: PdfZoomRecyclerView) {
        val lifecycle = viewLifecycleOwner.lifecycle
        val taps = GestureDetector(
            recycler.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && restoreReadingChrome == null) {
                        recycler.keepReadingPosition { hideReadingChrome() }
                    }
                    return true
                }

                override fun onDoubleTapEvent(e: MotionEvent): Boolean {
                    // Moving the toolbar on the second DOWN moves the list under the finger before UP.
                    if (e.actionMasked == MotionEvent.ACTION_UP && restoreReadingChrome != null) {
                        recycler.keepReadingPosition { showReadingChrome() }
                    }
                    return true
                }
            }
        )
        recycler.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, event: MotionEvent): Boolean {
                val doubleTap = taps.onTouchEvent(event)
                return doubleTap && event.actionMasked == MotionEvent.ACTION_DOWN
            }

            override fun onTouchEvent(rv: RecyclerView, event: MotionEvent) {
                // The second DOWN was already delivered by onInterceptTouchEvent.
                if (event.actionMasked != MotionEvent.ACTION_DOWN) taps.onTouchEvent(event)
            }
        })
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideReadingChrome()
            }
        })
    }

    /** Keeps the page in the middle of the screen at the same height on screen while the chrome changes. */
    private inline fun PdfZoomRecyclerView.keepReadingPosition(changeChrome: () -> Unit) {
        // At the document start, let the first page sit directly below the toolbar.
        val page = if (canScrollVertically(-1)) {
            findChildViewUnder(layoutX(width / 2f), layoutY(height / 2f))
        } else {
            null
        }
        if (page == null) {
            changeChrome()
            return
        }
        val position = getChildAdapterPosition(page)
        val location = IntArray(2)
        getLocationInWindow(location)
        val pageTop = location[1] + page.top * zoom
        changeChrome()
        doOnPreDraw {
            val anchor = layoutManager?.findViewByPosition(position) ?: return@doOnPreDraw
            getLocationInWindow(location)
            val anchorTop = location[1] + anchor.top * zoom
            scrollBy(0, ((anchorTop - pageTop) / zoom).roundToInt())
        }
    }

    private fun hideReadingChrome() {
        if (restoreReadingChrome != null) return
        val host = activity as? FileDisplayActivity ?: return
        val toolbar = host.findViewById<View>(R.id.toolbar_frame)
        val controller = WindowCompat.getInsetsController(host.window, host.window.decorView)
        val previousBehavior = controller.systemBarsBehavior
        val previousVisibility = toolbar.visibility
        restoreReadingChrome = {
            toolbar.visibility = previousVisibility
            controller.systemBarsBehavior = previousBehavior
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        toolbar.isVisible = false
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showReadingChrome() {
        restoreReadingChrome?.invoke()
        restoreReadingChrome = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_FULLSCREEN, restoreReadingChrome != null)
    }

    override fun onDestroyView() {
        showReadingChrome()
        super.onDestroyView()
    }

    private suspend fun displayPages(
        recycler: PdfZoomRecyclerView,
        scrubber: PdfPageScrubber,
        renderer: PdfPageRenderer,
        aspectRatios: DoubleArray
    ): Unit = withContext(Dispatchers.Main.immediate) {
        val adapter = PreviewPdfAdapter(renderer, aspectRatios, this)
        val resizeListener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            adapter.updateViewportWidth(view.width - view.paddingLeft - view.paddingRight)
        }
        adapter.updateViewportWidth(recycler.width - recycler.paddingLeft - recycler.paddingRight)
        recycler.itemAnimator = null
        recycler.adapter = adapter
        recycler.addOnLayoutChangeListener(resizeListener)
        recycler.onZoomSettled = adapter::updateRenderZoom
        scrubber.attach(recycler, aspectRatios)
        try {
            awaitCancellation()
        } finally {
            scrubber.detach()
            recycler.onZoomSettled = null
            recycler.removeOnLayoutChangeListener(resizeListener)
            recycler.adapter = null
        }
    }

    private fun closeWithError(@StringRes message: Int) {
        parentFragmentManager.popBackStack()
        SnackbarUtil.show(activity, message)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setHasOptionsMenu(true)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        MenuUtils.hideAll(menu)
    }

    override fun onResume() {
        super.onResume()
        val parent = activity
        if (parent is FileDisplayActivity) {
            parent.showSortListGroup(false)
            parent.updateActionBarTitleAndHomeButton(file)
        }
    }
}
