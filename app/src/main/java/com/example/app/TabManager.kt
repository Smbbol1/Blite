package com.example.app

import android.view.ViewGroup
import android.webkit.WebView

data class BrowserTab(
    val id: Long = System.nanoTime(),
    var title: String = "Nueva pestaña",
    var url: String = "",
    var isLocked: Boolean = false,
    var isIncognito: Boolean = false,
    var webView: WebView? = null
)

class TabManager {
    val tabs = mutableListOf<BrowserTab>()
    var activeIndex: Int = 0

    fun currentTab(): BrowserTab? = tabs.getOrNull(activeIndex)

    fun addTab(tab: BrowserTab, select: Boolean = true): BrowserTab {
        tabs.add(tab)
        if (select) activeIndex = tabs.lastIndex
        return tab
    }

    fun closeTab(index: Int): Boolean {
        val tab = tabs.getOrNull(index) ?: return false
        if (tab.isLocked) return false
        destroyWebView(tab)
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            activeIndex = 0
        } else if (activeIndex >= tabs.size) {
            activeIndex = tabs.lastIndex
        }
        return true
    }

    fun destroyWebView(tab: BrowserTab) {
        tab.webView?.let { wv ->
            try {
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.removeAllViews()
                wv.destroy()
            } catch (_: Exception) { }
        }
        tab.webView = null
    }

    fun sweepUnlockedRam(): Pair<Int, Int> {
        var freedTabs = 0
        var protectedTabs = 0
        val current = currentTab()
        for (tab in tabs) {
            if (tab.isLocked) {
                protectedTabs++
                continue
            }
            if (tab != current && tab.webView != null) {
                destroyWebView(tab)
                freedTabs++
            }
        }
        System.gc()
        return Pair(freedTabs, protectedTabs)
    }
}
