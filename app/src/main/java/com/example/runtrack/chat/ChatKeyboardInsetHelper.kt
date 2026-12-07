package com.example.runtrack.chat

import android.view.View
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView

object ChatKeyboardInsetHelper {

    fun computeBottomPadding(systemBarBottom: Int, imeBottom: Int): Int {
        return maxOf(0, systemBarBottom, imeBottom)
    }

    fun shouldAutoScrollToLatest(
        itemCount: Int,
        oldBottom: Int,
        newBottom: Int,
        imeJustOpened: Boolean
    ): Boolean {
        if (itemCount <= 0) return false
        return imeJustOpened || (oldBottom > 0 && newBottom < oldBottom)
    }

    fun resolveLatestPosition(itemCount: Int): Int {
        return if (itemCount > 0) itemCount - 1 else -1
    }

    fun applyChatInsetsAndAutoScroll(
        root: View?,
        rvMessages: RecyclerView,
        etInput: EditText
    ) {
        val targetRoot = root ?: return
        attachWindowInsetsListener(targetRoot, rvMessages)
        attachImeAnimationCallback(targetRoot, rvMessages)
        attachScrollTriggers(rvMessages, etInput)
        ViewCompat.requestApplyInsets(targetRoot)
    }

    fun scrollToLatest(rvMessages: RecyclerView, smooth: Boolean = false) {
        val pos = resolveLatestPosition(rvMessages.adapter?.itemCount ?: 0)
        if (pos < 0) return
        if (smooth) {
            rvMessages.smoothScrollToPosition(pos)
        } else {
            rvMessages.scrollToPosition(pos)
        }
    }

    private fun attachWindowInsetsListener(root: View, rvMessages: RecyclerView) {
        var wasImeVisible = false
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            root.setPadding(bars.left, bars.top, bars.right, computeBottomPadding(bars.bottom, ime.bottom))

            val isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val imeJustOpened = !wasImeVisible && isImeVisible
            wasImeVisible = isImeVisible

            val itemCount = rvMessages.adapter?.itemCount ?: 0
            if (shouldAutoScrollToLatest(itemCount, 0, 0, imeJustOpened)) {
                rvMessages.post { scrollToLatest(rvMessages) }
            }
            insets
        }
    }

    private fun attachImeAnimationCallback(root: View, rvMessages: RecyclerView) {
        val callback = object : WindowInsetsAnimationCompat.Callback(
            DISPATCH_MODE_CONTINUE_ON_SUBTREE
        ) {
            override fun onProgress(
                insets: WindowInsetsCompat,
                runningAnimations: MutableList<WindowInsetsAnimationCompat>
            ): WindowInsetsCompat {
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
                root.setPadding(bars.left, bars.top, bars.right, computeBottomPadding(bars.bottom, ime.bottom))
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimationCompat) {
                val isImeOpen = ViewCompat.getRootWindowInsets(root)
                    ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                if (isImeOpen) {
                    rvMessages.post { scrollToLatest(rvMessages) }
                }
            }
        }
        ViewCompat.setWindowInsetsAnimationCallback(root, callback)
    }

    private fun attachScrollTriggers(rvMessages: RecyclerView, etInput: EditText) {
        rvMessages.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, oldBottom ->
            val itemCount = rvMessages.adapter?.itemCount ?: 0
            if (shouldAutoScrollToLatest(itemCount, oldBottom, bottom, imeJustOpened = false)) {
                rvMessages.post { scrollToLatest(rvMessages) }
            }
        }
        etInput.setOnClickListener {
            rvMessages.post { scrollToLatest(rvMessages) }
        }
        etInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                rvMessages.post { scrollToLatest(rvMessages) }
            }
        }
    }
}
