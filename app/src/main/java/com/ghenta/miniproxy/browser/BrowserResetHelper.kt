package com.ghenta.miniproxy.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import java.io.File

object BrowserResetHelper {

    /**
     * Completely wipes cookies, WebStorage, cache, history, form data, HTTP auth,
     * and the app_webview directory, then invokes onComplete on the main thread.
     */
    fun wipeAll(context: Context, webView: WebView, onComplete: () -> Unit) {
        webView.stopLoading()
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
        webView.clearSslPreferences()

        WebStorage.getInstance().deleteAllData()
        @Suppress("DEPRECATION")
        WebViewDatabase.getInstance(context).apply {
            clearFormData()
            clearHttpAuthUsernamePassword()
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.removeSessionCookies(null)
        cookieManager.removeAllCookies {
            cookieManager.flush()
            deleteAppWebViewDir(context)
            onComplete()
        }
    }

    private fun deleteAppWebViewDir(context: Context) {
        try {
            val dataDir = context.applicationInfo.dataDir
            val appWebViewDir = File(dataDir, "app_webview")
            if (appWebViewDir.exists()) {
                appWebViewDir.deleteRecursively()
            }
            val webViewCacheDir = File(context.cacheDir, "WebView")
            if (webViewCacheDir.exists()) {
                webViewCacheDir.deleteRecursively()
            }
        } catch (_: Exception) {
        }
    }
}
