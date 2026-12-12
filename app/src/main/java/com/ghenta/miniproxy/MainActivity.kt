package com.ghenta.miniproxy

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ghenta.miniproxy.browser.BrowserResetHelper
import com.ghenta.miniproxy.browser.SpeedDialHtml
import com.ghenta.miniproxy.browser.TimezoneSpoofer
import com.ghenta.miniproxy.databinding.ActivityMainBinding
import com.ghenta.miniproxy.proxy.ProxyConfigData
import com.ghenta.miniproxy.proxy.WebViewProxyManager
import com.ghenta.miniproxy.ui.ProxyTimezoneBottomSheet
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : AppCompatActivity(), ProxyTimezoneBottomSheet.Listener {

    private lateinit var binding: ActivityMainBinding
    private val proxyManager = WebViewProxyManager()
    private val timezoneSpoofer = TimezoneSpoofer()

    private var savedRawProxyUrl: String = ""
    private var isDesktopMode: Boolean = false
    private var defaultMobileUa: String = ""
    private var isLoadingPage: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupWebView()
        setupTopBar()
        setupBottomBar()
        setupBackNavigation()

        updateProxyIndicator()
        updateTimezoneBadge()
        loadSpeedDial()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings = binding.webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        @Suppress("DEPRECATION")
        settings.databaseEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        defaultMobileUa = settings.userAgentString

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(binding.webView, true)

        binding.webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                return !url.startsWith("http://") && !url.startsWith("https://")
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                isLoadingPage = true
                if (url != null && url != SpeedDialHtml.BASE_URL) {
                    binding.etUrl.setText(url)
                } else {
                    binding.etUrl.setText("")
                }
                updateNavButtons()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                isLoadingPage = false
                binding.progressBar.visibility = View.GONE
                binding.btnGoRefresh.setImageResource(R.drawable.ic_refresh)
                updateNavButtons()
            }
        }

        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    binding.progressBar.visibility = View.VISIBLE
                    binding.progressBar.progress = newProgress
                } else {
                    binding.progressBar.visibility = View.GONE
                }
            }
        }

        binding.webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            try {
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val request = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimeType)
                    addRequestHeader("User-Agent", userAgent)
                    CookieManager.getInstance().getCookie(url)?.let { cookie ->
                        addRequestHeader("Cookie", cookie)
                    }
                    setTitle(fileName)
                    setDescription("Downloading via MiniProxyBrowser")
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                }
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(
                    this,
                    getString(R.string.download_started, fileName),
                    Toast.LENGTH_SHORT
                ).show()
            } catch (_: Exception) {
                Toast.makeText(this, getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupTopBar() {
        binding.etUrl.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                navigateToInput(binding.etUrl.text?.toString().orEmpty())
                true
            } else {
                false
            }
        }

        binding.etUrl.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                binding.btnGoRefresh.setImageResource(R.drawable.ic_go)
            } else {
                binding.btnGoRefresh.setImageResource(R.drawable.ic_refresh)
            }
        }

        binding.btnGoRefresh.setOnClickListener {
            if (binding.etUrl.hasFocus()) {
                navigateToInput(binding.etUrl.text?.toString().orEmpty())
            } else {
                val current = binding.webView.url
                if (current == null || current == SpeedDialHtml.BASE_URL) {
                    loadSpeedDial()
                } else {
                    binding.webView.reload()
                }
            }
        }

        binding.btnUaToggle.setOnClickListener {
            isDesktopMode = !isDesktopMode
            binding.webView.settings.userAgentString = if (isDesktopMode) {
                DESKTOP_USER_AGENT
            } else {
                defaultMobileUa
            }
            binding.btnUaToggle.setImageResource(
                if (isDesktopMode) R.drawable.ic_desktop else R.drawable.ic_smartphone
            )
            binding.btnUaToggle.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    this,
                    if (isDesktopMode) R.color.accent_secondary else R.color.text_secondary
                )
            )
            Toast.makeText(
                this,
                if (isDesktopMode) getString(R.string.ua_desktop) else getString(R.string.ua_mobile),
                Toast.LENGTH_SHORT
            ).show()
            if (binding.webView.url != null && binding.webView.url != SpeedDialHtml.BASE_URL) {
                binding.webView.reload()
            }
        }

        binding.tvTimezoneBadge.setOnClickListener {
            openProxyTimezoneModal()
        }
    }

    private fun setupBottomBar() {
        binding.btnBack.setOnClickListener {
            if (binding.webView.canGoBack()) {
                binding.webView.goBack()
            }
        }

        binding.btnForward.setOnClickListener {
            if (binding.webView.canGoForward()) {
                binding.webView.goForward()
            }
        }

        binding.btnHome.setOnClickListener {
            loadSpeedDial()
        }

        binding.btnProxySettings.setOnClickListener {
            openProxyTimezoneModal()
        }

        binding.btnReset.setOnClickListener {
            confirmResetBrowser()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun navigateToInput(rawInput: String) {
        hideKeyboard()
        binding.etUrl.clearFocus()

        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            loadSpeedDial()
            return
        }

        val targetUrl = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            !trimmed.contains(" ") && trimmed.contains(".") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
        binding.webView.loadUrl(targetUrl)
    }

    private fun loadSpeedDial() {
        val summary = proxyManager.activeConfig?.toDisplayString() ?: "Direct connection"
        val tzLabel = timezoneSpoofer.activeTimezoneId ?: "System Default"
        val html = SpeedDialHtml.build(
            proxyActive = proxyManager.isProxyActive,
            proxySummary = summary,
            timezoneLabel = tzLabel
        )
        binding.etUrl.setText("")
        binding.webView.loadDataWithBaseURL(
            SpeedDialHtml.BASE_URL,
            html,
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun openProxyTimezoneModal() {
        ProxyTimezoneBottomSheet.newInstance(
            proxyUrl = savedRawProxyUrl,
            isProxyActive = proxyManager.isProxyActive,
            timezoneId = timezoneSpoofer.activeTimezoneId
        ).show(supportFragmentManager, "ProxyTimezoneBottomSheet")
    }

    private fun confirmResetBrowser() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reset_dialog_title)
            .setMessage(R.string.reset_dialog_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.reset_confirm) { _, _ ->
                BrowserResetHelper.wipeAll(this, binding.webView) {
                    runOnUiThread {
                        Toast.makeText(this, "Browser data wiped", Toast.LENGTH_SHORT).show()
                        loadSpeedDial()
                        updateNavButtons()
                    }
                }
            }
            .show()
    }

    private fun updateNavButtons() {
        val canBack = binding.webView.canGoBack()
        val canForward = binding.webView.canGoForward()
        binding.btnBack.isEnabled = canBack
        binding.ivBack.alpha = if (canBack) 1.0f else 0.35f
        binding.btnForward.isEnabled = canForward
        binding.ivForward.alpha = if (canForward) 1.0f else 0.35f
    }

    private fun updateProxyIndicator() {
        val colorRes = if (proxyManager.isProxyActive) R.color.status_green else R.color.status_red
        binding.proxyStatusDot.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
        binding.ivProxy.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(
                this,
                if (proxyManager.isProxyActive) R.color.status_green else R.color.text_primary
            )
        )
    }

    private fun updateTimezoneBadge() {
        binding.tvTimezoneBadge.text = timezoneSpoofer.shortBadgeText()
        val isCustom = timezoneSpoofer.activeTimezoneId != null
        binding.tvTimezoneBadge.setTextColor(
            ContextCompat.getColor(
                this,
                if (isCustom) R.color.accent_secondary else R.color.text_secondary
            )
        )
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.etUrl.windowToken, 0)
    }

    override fun onApplyProxy(rawProxyUrl: String, config: ProxyConfigData) {
        savedRawProxyUrl = rawProxyUrl
        proxyManager.applyProxy(config) { success, message ->
            runOnUiThread {
                updateProxyIndicator()
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                if (success) {
                    if (binding.webView.url == null || binding.webView.url == SpeedDialHtml.BASE_URL) {
                        loadSpeedDial()
                    } else {
                        binding.webView.reload()
                    }
                }
            }
        }
    }

    override fun onDisableProxy() {
        proxyManager.clearProxy {
            runOnUiThread {
                updateProxyIndicator()
                Toast.makeText(this, "Proxy disabled", Toast.LENGTH_SHORT).show()
                if (binding.webView.url == null || binding.webView.url == SpeedDialHtml.BASE_URL) {
                    loadSpeedDial()
                } else {
                    binding.webView.reload()
                }
            }
        }
    }

    override fun onApplyTimezone(timezoneId: String?) {
        timezoneSpoofer.applyTimezone(binding.webView, timezoneId)
        updateTimezoneBadge()
        val label = timezoneSpoofer.activeTimezoneId ?: "System default"
        Toast.makeText(this, "Timezone: $label", Toast.LENGTH_SHORT).show()
        if (binding.webView.url == null || binding.webView.url == SpeedDialHtml.BASE_URL) {
            loadSpeedDial()
        } else {
            binding.webView.reload()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        proxyManager.clearProxy()
    }

    companion object {
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
