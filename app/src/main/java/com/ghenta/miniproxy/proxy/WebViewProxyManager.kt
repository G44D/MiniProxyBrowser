package com.ghenta.miniproxy.proxy

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Coordinates the local 127.0.0.1 TCP relay and androidx.webkit.ProxyController.
 */
class WebViewProxyManager {

    private val executor: Executor = Executors.newSingleThreadExecutor()
    private var localProxyServer: LocalProxyServer? = null

    var isProxyActive: Boolean = false
        private set

    var activeConfig: ProxyConfigData? = null
        private set

    fun applyProxy(
        config: ProxyConfigData,
        onResult: (success: Boolean, message: String) -> Unit
    ) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onResult(false, "WebView ProxyController is not supported on this device")
            return
        }

        try {
            localProxyServer?.stop()
            val relay = LocalProxyServer(config)
            val localPort = relay.start()
            localProxyServer = relay

            val proxyConfig = ProxyConfig.Builder()
                .addProxyRule("http://127.0.0.1:$localPort")
                .build()

            ProxyController.getInstance().setProxyOverride(
                proxyConfig,
                executor
            ) {
                isProxyActive = true
                activeConfig = config
                onResult(true, "Connected via 127.0.0.1:$localPort -> ${config.toDisplayString()}")
            }
        } catch (e: Exception) {
            localProxyServer?.stop()
            localProxyServer = null
            isProxyActive = false
            activeConfig = null
            onResult(false, e.message ?: "Failed to start local proxy relay")
        }
    }

    fun clearProxy(onComplete: () -> Unit = {}) {
        localProxyServer?.stop()
        localProxyServer = null
        isProxyActive = false
        activeConfig = null

        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            ProxyController.getInstance().clearProxyOverride(executor) {
                onComplete()
            }
        } else {
            onComplete()
        }
    }
}
