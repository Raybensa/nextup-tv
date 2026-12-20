package com.nextupkaraoke.tv

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorMessage: TextView
    private lateinit var quickMenuBar: LinearLayout
    private lateinit var btnReload: Button
    private lateinit var btnScale: Button
    private lateinit var btnChangeUrl: Button
    private lateinit var btnDismissMenu: Button
    private lateinit var btnErrorRetry: Button
    private lateinit var btnErrorSetup: Button

    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoRetryDelayMs = 10_000L
    private val menuAutoHideMs = 7_000L

    private var currentUrl: String? = null
    private var hasMainFrameError = false
    private var isMenuVisible = false

    private val autoHideMenuRunnable = Runnable { hideQuickMenu() }
    private val autoRetryRunnable = Runnable {
        if (hasMainFrameError && !isFinishing) {
            reloadTvPage()
        }
    }

    private var connectivityManager: ConnectivityManager? = null
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post {
                if (hasMainFrameError && !isFinishing) {
                    reloadTvPage()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep TV screen awake permanently during karaoke shows
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val savedUrl = TvPrefs.getTvUrl(this)
        if (savedUrl == null) {
            openSetupScreen(finishCurrent = true)
            return
        }

        setContentView(R.layout.activity_main)
        enableImmersiveFullscreen()

        webView = findViewById(R.id.tv_webview)
        loadingOverlay = findViewById(R.id.loading_overlay)
        errorOverlay = findViewById(R.id.error_overlay)
        errorMessage = findViewById(R.id.error_message)
        quickMenuBar = findViewById(R.id.quick_menu_bar)
        btnReload = findViewById(R.id.btn_reload)
        btnScale = findViewById(R.id.btn_scale)
        btnChangeUrl = findViewById(R.id.btn_change_url)
        btnDismissMenu = findViewById(R.id.btn_dismiss_menu)
        btnErrorRetry = findViewById(R.id.btn_error_retry)
        btnErrorSetup = findViewById(R.id.btn_error_setup)
        findViewById<TextView>(R.id.menu_version_text).text = TvPrefs.getAppVersionLabel(this)
        updateScaleButtonLabel()

        currentUrl = savedUrl
        configureWebView()
        wireControls()
        registerNetworkWatcher()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                toggleQuickMenu()
            }
        })

        loadTvUrl(savedUrl)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.setBackgroundColor(Color.BLACK)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = View.OVER_SCROLL_NEVER

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.textZoom = 100
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        // Avoid mobile-only UA detection on TV boxes
        val defaultUa = settings.userAgentString
        if (!defaultUa.isNullOrBlank()) {
            settings.userAgentString = defaultUa
                .replace("; wv", "")
                .replace("Mobile ", "")
                .replace(" Mobile", "")
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                applyDesktopViewport(view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                applyDesktopViewport(view)
                if (!hasMainFrameError) {
                    loadingOverlay.visibility = View.GONE
                    errorOverlay.visibility = View.GONE
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString() ?: "Unable to reach NextUp Karaoke"
                    showErrorOverlay(desc)
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                // Recover automatically if Android TV kills the WebView renderer on low RAM
                recreate()
                return true
            }
        }
    }

    private fun wireControls() {
        btnReload.setOnClickListener {
            hideQuickMenu()
            reloadTvPage()
        }
        btnScale.setOnClickListener {
            val next = TvPrefs.nextViewportWidth(TvPrefs.getViewportWidth(this))
            TvPrefs.saveViewportWidth(this, next)
            updateScaleButtonLabel()
            resetMenuAutoHide()
            reloadTvPage()
        }
        btnChangeUrl.setOnClickListener {
            hideQuickMenu()
            openSetupScreen(finishCurrent = false)
        }
        btnDismissMenu.setOnClickListener {
            hideQuickMenu()
        }
        btnErrorRetry.setOnClickListener {
            reloadTvPage()
        }
        btnErrorSetup.setOnClickListener {
            openSetupScreen(finishCurrent = false)
        }
    }

    private fun updateScaleButtonLabel() {
        btnScale.text = TvPrefs.formatViewportLabel(TvPrefs.getViewportWidth(this))
    }

    /**
     * Android TV boxes (e.g. Xiaomi TV Box) typically report 1920x1080 at xhdpi (2x density),
     * giving WebView a 960x540 CSS viewport and making everything look ~2x too large.
     * Updating the page's viewport meta tag to a desktop width (default 1720) makes Chromium
     * scale the layout cleanly to fit edge-to-edge like a desktop browser tab.
     */
    private fun applyDesktopViewport(view: WebView?) {
        val targetWidth = TvPrefs.getViewportWidth(this)
        if (targetWidth <= 0 || view == null) return

        val js = """
            (function() {
              var meta = document.querySelector('meta[name="viewport"]');
              if (!meta) {
                meta = document.createElement('meta');
                meta.name = 'viewport';
                document.head.appendChild(meta);
              }
              meta.setAttribute('content', 'width=$targetWidth, user-scalable=no');
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    private fun loadTvUrl(url: String) {
        hasMainFrameError = false
        mainHandler.removeCallbacks(autoRetryRunnable)
        loadingOverlay.visibility = View.VISIBLE
        errorOverlay.visibility = View.GONE
        webView.loadUrl(url)
    }

    private fun reloadTvPage() {
        val url = TvPrefs.getTvUrl(this) ?: currentUrl ?: return
        currentUrl = url
        loadTvUrl(url)
    }

    private fun showErrorOverlay(reason: String) {
        hasMainFrameError = true
        loadingOverlay.visibility = View.GONE
        errorOverlay.visibility = View.VISIBLE
        errorMessage.text = "$reason\nRetrying automatically in 10 seconds..."
        btnErrorRetry.requestFocus()
        mainHandler.removeCallbacks(autoRetryRunnable)
        mainHandler.postDelayed(autoRetryRunnable, autoRetryDelayMs)
    }

    private fun toggleQuickMenu() {
        if (isMenuVisible) {
            hideQuickMenu()
        } else {
            showQuickMenu()
        }
    }

    private fun showQuickMenu() {
        isMenuVisible = true
        quickMenuBar.visibility = View.VISIBLE
        btnReload.requestFocus()
        resetMenuAutoHide()
    }

    private fun hideQuickMenu() {
        isMenuVisible = false
        quickMenuBar.visibility = View.GONE
        mainHandler.removeCallbacks(autoHideMenuRunnable)
    }

    private fun resetMenuAutoHide() {
        mainHandler.removeCallbacks(autoHideMenuRunnable)
        mainHandler.postDelayed(autoHideMenuRunnable, menuAutoHideMs)
    }

    private fun openSetupScreen(finishCurrent: Boolean) {
        val intent = Intent(this, SetupActivity::class.java)
        startActivity(intent)
        if (finishCurrent) {
            finish()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU -> {
                    toggleQuickMenu()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (isMenuVisible) {
                        resetMenuAutoHide()
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val latest = TvPrefs.getTvUrl(this)
        if (latest != null && latest != currentUrl) {
            currentUrl = latest
            loadTvUrl(latest)
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        if (::webView.isInitialized) {
            val latest = TvPrefs.getTvUrl(this)
            if (latest == null) {
                openSetupScreen(finishCurrent = true)
                return
            }
            if (latest != currentUrl) {
                currentUrl = latest
                loadTvUrl(latest)
            } else {
                webView.onResume()
            }
        }
    }

    override fun onPause() {
        if (::webView.isInitialized) {
            webView.onPause()
        }
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun registerNetworkWatcher() {
        try {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivityManager = cm
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, networkCallback)
        } catch (_: Exception) {
            // Non-fatal on older/custom TV ROMs
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        try {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
        if (::webView.isInitialized) {
            webView.destroy()
        }
        super.onDestroy()
    }
}
