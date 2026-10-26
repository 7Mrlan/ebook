package com.eyue.reader.engine

import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.webkit.WebView

/**
 * WebView 的文本选择菜单由它自己开 ActionMode，宿主只能覆写 startActionMode 追加条目。
 * 回调用可变属性而不是构造参数传递：lint 的 Kotlin 分析器在「构造参数直接成为属性」的
 * WebView 子类上会崩（KaFirKotlinPropertyKtParameterBasedSymbol），拆成属性可以绕开。
 */
internal class ReaderWebView(context: Context) : WebView(context) {
    var onHighlight: (() -> Unit)? = null

    /** 首次拿到非零尺寸时通知宿主：foliate 的分栏必须知道视口大小，0×0 分出来是空页。 */
    var onSized: (() -> Unit)? = null
    var onAttached: (() -> Unit)? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        onAttached?.invoke()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (oldw == 0 || oldh == 0)) onSized?.invoke()
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        if (callback == null) return super.startActionMode(null, type)
        return super.startActionMode(Wrapped(callback), type)
    }

    private inner class Wrapped(private val base: ActionMode.Callback) : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val created = base.onCreateActionMode(mode, menu)
            menu?.add(0, HIGHLIGHT_ITEM, 0, "高亮 / 批注")
            return created
        }

        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val prepared = base.onPrepareActionMode(mode, menu)
            menu?.removeItem(HIGHLIGHT_ITEM)
            menu?.add(0, HIGHLIGHT_ITEM, 0, "高亮 / 批注")
            return prepared
        }

        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
            if (item?.itemId == HIGHLIGHT_ITEM) {
                onHighlight?.invoke()
                mode?.finish()
                return true
            }
            return base.onActionItemClicked(mode, item)
        }

        override fun onDestroyActionMode(mode: ActionMode?) = base.onDestroyActionMode(mode)
    }

    private companion object {
        const val HIGHLIGHT_ITEM = 0x0EAD
    }
}
