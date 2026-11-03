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
    var onSized: (() -> Unit)? = null
    var onAttached: (() -> Unit)? = null

    override fun onAttachedToWindow() { super.onAttachedToWindow(); onAttached?.invoke() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (oldw == 0 || oldh == 0)) onSized?.invoke()
    }
    private fun wrap(callback: ActionMode.Callback?): ActionMode.Callback? =
        if (callback == null || callback is Wrapped) callback else Wrapped(callback)

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? = super.startActionMode(wrap(callback))
    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? = super.startActionMode(wrap(callback), type)

    // Callback, rather than Callback2, silently discards Chromium's selected-text rectangle and
    // anchors a floating toolbar to the WebView bounds. Forward it, including while handles move.
    private inner class Wrapped(private val base: ActionMode.Callback) : ActionMode.Callback2() {
        override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: Rect?) {
            if (base is ActionMode.Callback2) base.onGetContentRect(mode, view, outRect)
            else super.onGetContentRect(mode, view, outRect)
        }
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val created = base.onCreateActionMode(mode, menu)
            if (created) { activeMode = mode; install(menu) }
            return created
        }
        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val prepared = base.onPrepareActionMode(mode, menu)
            install(menu)
            return prepared || menu != null
        }
        private fun install(menu: Menu?) {
            if (menu == null) return
            ACTIONS.forEach { menu.removeItem(it.first) }
            ACTIONS.filter { (_, action, _) -> action != ReaderSelectionAction.EDIT || enableEditing }
                .filter { (_, action, _) -> action != ReaderSelectionAction.ROLE || enableRoleSelection }
                .forEachIndexed { index, (id, action, title) ->
                    menu.add(READING_GROUP, id, index, title).setShowAsAction(
                        if (action == ReaderSelectionAction.NOTE || action == ReaderSelectionAction.EDIT) MenuItem.SHOW_AS_ACTION_ALWAYS else MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
            for (index in 0 until menu.size()) {
                val item = menu.getItem(index)
                if (item.itemId != android.R.id.copy && ACTIONS.none { it.first == item.itemId })
                    item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
            }
            menu.findItem(android.R.id.copy)?.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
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
        val ACTIONS = listOf(
            Triple(0x0EAD, ReaderSelectionAction.NOTE, "笔记"),
            Triple(0x0EAE, ReaderSelectionAction.HIGHLIGHT, "标记"),
            Triple(0x0EAF, ReaderSelectionAction.UNDERLINE, "划线"),
            Triple(0x0EB0, ReaderSelectionAction.EDIT, "编辑"),
            Triple(0x0EB1, ReaderSelectionAction.ROLE, "角色"))
    }
}
