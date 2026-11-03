package com.eyue.reader.engine

import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView

/** Keep Chromium's selection geometry and handles; only replace the reading actions. */
internal class ReaderWebView(context: Context) : WebView(context) {
    private var activeMode: ActionMode? = null
    var enableEditing = false
        set(value) { if (field != value) { field = value; activeMode?.invalidate() } }
    var enableRoleSelection = false
        set(value) { if (field != value) { field = value; activeMode?.invalidate() } }
    /**
     * The action mode is always accepted. Declining it (returning null) makes Chromium tear the
     * selection down, which removes the text highlight AND the drag handles — verified on device.
     * The stock toolbar is instead emptied from the inside: [Wrapped] forces every item to
     * SHOW_AS_ACTION_NEVER, so the floating menu measures to nothing while the mode stays alive and
     * the handles survive. The reader paints its own sheet from the live selection rectangle.
     */
    var onSized: (() -> Unit)? = null
    var onAttached: (() -> Unit)? = null

    override fun onAttachedToWindow() { super.onAttachedToWindow(); onAttached?.invoke() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (oldw == 0 || oldh == 0)) onSized?.invoke()
    }
    /**
     * Chromium tears its text selection (highlight AND drag handles) down whenever the action mode
     * it requests is refused — verified on device for both `return null` and `onCreate → false`.
     * The platform toolbar therefore cannot be removed while keeping selectable text, so it is kept
     * and repurposed: its items are ours, and 标记/划线 open the reader's own themed sheet (colour
     * palette, underline style) instead of committing straight away.
     */
    private fun wrap(callback: ActionMode.Callback?): ActionMode.Callback? =
        if (callback == null || callback is Wrapped) callback else Wrapped(callback)

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? = super.startActionMode(wrap(callback))
    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? = super.startActionMode(wrap(callback), type)

    /**
     * Chromium's selection lives in the child view hosting the iframe, so the action mode request
     * arrives through this overload rather than the WebView-level ones. Without this override the
     * stock Translate/三点 menu survives untouched — verified on device (the wrapped callback's
     * onCreate never ran while the system toolbar was on screen).
     */
    override fun startActionModeForChild(
        originalView: View?,
        callback: ActionMode.Callback?,
        type: Int,
    ): ActionMode? = super.startActionModeForChild(originalView, wrap(callback), type)

    // Callback, rather than Callback2, silently discards Chromium's selected-text rectangle and
    // anchors a floating toolbar to the WebView bounds. Forward it, including while handles move.
    private inner class Wrapped(private val base: ActionMode.Callback) : ActionMode.Callback2() {
        override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: Rect?) {
            if (base is ActionMode.Callback2) base.onGetContentRect(mode, view, outRect)
            else super.onGetContentRect(mode, view, outRect)
        }
        /**
         * Leave the menu completely empty. A menu with zero items makes the platform skip drawing
         * its floating container entirely — that container is the white rounded box behind the
         * sheet — while `return true` keeps the action mode (and therefore Chromium's selection
         * highlight and drag handles) alive.
         *
         * Returning false, or refusing in startActionMode, kills the selection instead; and filling
         * the menu with our own items (the previous approach) forces the container to be drawn so
         * it can host them. Empty is the only state that gives a selection with no platform chrome.
         */
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val created = base.onCreateActionMode(mode, menu)
            menu?.clear()
            if (created) activeMode = mode
            return created
        }

        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            base.onPrepareActionMode(mode, menu)
            // The platform re-populates the menu before every prepare; clear it again and always
            // report true so the mode survives.
            menu?.clear()
            return true
        }

        // The platform menu is empty, so no item can ever be clicked here. Selection actions come
        // from the reader's own sheet via the live-selection bridge instead.
        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean = false
        override fun onDestroyActionMode(mode: ActionMode?) {
            if (activeMode === mode) activeMode = null
            base.onDestroyActionMode(mode)
        }
    }
}
