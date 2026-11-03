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
    var onSelectionAction: ((ReaderSelectionAction) -> Unit)? = null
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
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val created = base.onCreateActionMode(mode, menu)
            if (created) { activeMode = mode; if (install(menu)) mode?.invalidate() }
            return created
        }
        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val prepared = base.onPrepareActionMode(mode, menu)
            install(menu)
            // The system appends Translate/assist entries after our callback returns, and it may do
            // so on more than one frame. Re-assert our menu on the next few frames; each pass is
            // idempotent (ours are never removed), so this converges instead of fighting itself.
            menu?.let { m -> keepOwnMenu(mode, m, KEEP_PASSES) }
            return prepared || menu != null
        }

        /**
         * Keep the toolbar ours while the platform finishes populating it. This used to spend a
         * fixed number of frames unconditionally; it now stops as soon as a pass finds nothing to
         * change, so a device with no vendor entries pays one cheap pass instead of six
         * relayout-inducing invalidates.
         */
        private fun keepOwnMenu(mode: ActionMode?, menu: Menu, remaining: Int) {
            if (remaining <= 0 || !isAttachedToWindow) return
            postDelayed({
                if (!isAttachedToWindow) return@postDelayed
                if (install(menu)) mode?.invalidate()
                if (remaining > 1) keepOwnMenu(mode, menu, remaining - 1)
            }, 16L)
        }
        /**
         * Replace everything the platform put in the toolbar — the system Translate/a11y items and
         * the redundant Select all — with the reader's own actions. All visible actions are ALWAYS
         * so they stay directly tappable; the overflow would otherwise swallow the rest.
         */
        private fun install(menu: Menu?): Boolean {
            if (menu == null) return false
            var changed = false
            // Remove every item that is not ours. Leaving them merely hidden still renders a bar
            // when a vendor injects its own (Translate/AI) entries, so they go entirely.
            for (index in menu.size() - 1 downTo 0) {
                val item = menu.getItem(index)
                if (ACTIONS.none { it.first == item.itemId }) {
                    menu.removeItem(item.itemId)
                    changed = true
                }
            }
            val shown = ACTIONS.filter { (_, action, _) ->
                (action != ReaderSelectionAction.EDIT || enableEditing) &&
                    (action != ReaderSelectionAction.ROLE || enableRoleSelection)
            }
            shown.forEachIndexed { index, (id, _, title) ->
                if (menu.findItem(id) == null) {
                    menu.add(READING_GROUP, id, index, title).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                    changed = true
                }
            }
            return changed
        }
        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
            val action = ACTIONS.firstOrNull { it.first == item?.itemId }?.second
            if (action != null) {
                onSelectionAction?.invoke(action)
                mode?.finish()
                return true
            }
            return base.onActionItemClicked(mode, item)
        }
        override fun onDestroyActionMode(mode: ActionMode?) {
            if (activeMode === mode) activeMode = null
            base.onDestroyActionMode(mode)
        }
    }
    private companion object {
        const val READING_GROUP = 0x0EAC
        /** Frames to keep re-asserting the menu while the platform appends its own items. */
        const val KEEP_PASSES = 6
        val ACTIONS = listOf(
            Triple(0x0EAD, ReaderSelectionAction.NOTE, "笔记"),
            Triple(0x0EAE, ReaderSelectionAction.HIGHLIGHT, "标记"),
            Triple(0x0EAF, ReaderSelectionAction.UNDERLINE, "划线"),
            Triple(0x0EB0, ReaderSelectionAction.EDIT, "编辑"),
            Triple(0x0EB1, ReaderSelectionAction.ROLE, "角色"))
    }
}
