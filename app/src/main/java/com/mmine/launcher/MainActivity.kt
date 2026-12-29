package com.mmine.launcher

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.mmine.launcher.bridge.MMineBridge
import com.mmine.launcher.storage.InstanceStorage
import org.json.JSONObject

/**
 * Main launcher screen: full-screen landscape WebView displaying the static
 * MMine Launcher Lite bundle from `app/src/main/assets/mmine/`.
 *
 * Security notes:
 * - `allowFileAccessFromFileURLs` and `allowUniversalAccessFromFileURLs` are disabled.
 * - Only `https://appassets.androidplatform.net/assets/mmine/` is loaded into the WebView; external URLs
 *   are rejected inside [WebViewClient.shouldOverrideUrlLoading].
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var bridge: MMineBridge
    private lateinit var storage: InstanceStorage

    // ES-module bundles (Vite) are blocked over file:// by WebView (CORS), so the
    // assets are served from a virtual https origin instead.
    private val assetLoader by lazy {
        WebViewAssetLoader.Builder()
            .setDomain(ASSET_DOMAIN)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    private var pendingImportType: String = ""
    private var pendingImportLoader: String = ""
    private var pendingImportVersion: String = ""

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) {
            emitEvent(
                JSONObject()
                    .put("type", "FILE_IMPORTED")
                    .put("success", false)
                    .put("message", "Выбор файла отменён")
            )
            return@registerForActivityResult
        }
        val result = when (pendingImportType) {
            "mod" -> storage.importMod(this, uri, pendingImportLoader, pendingImportVersion)
            "world" -> storage.importWorldZip(this, uri, pendingImportLoader, pendingImportVersion)
            else -> Result.failure(IllegalArgumentException("Неизвестный тип импорта: $pendingImportType"))
        }
        result.fold(
            onSuccess = { name ->
                emitEvent(
                    JSONObject()
                        .put("type", "FILE_IMPORTED")
                        .put("success", true)
                        .put("targetType", pendingImportType)
                        .put("fileName", name)
                        .put("message", getString(R.string.import_done) + ": $name")
                )
            },
            onFailure = { err ->
                emitEvent(
                    JSONObject()
                        .put("type", "FILE_IMPORTED")
                        .put("success", false)
                        .put("targetType", pendingImportType)
                        .put("message", err.message ?: getString(R.string.import_failed))
                )
            }
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        setContentView(R.layout.activity_main)

        storage = InstanceStorage(this)
        webView = findViewById(R.id.webview)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? = request?.url?.let { assetLoader.shouldInterceptRequest(it) }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString().orEmpty()
                return !url.startsWith(ASSET_BASE_URL)
            }
        }

        bridge = MMineBridge(
            context = this,
            storage = storage,
            onRequestImport = { targetType, loader, version ->
                pendingImportType = targetType
                pendingImportLoader = loader
                pendingImportVersion = version
                val mimeTypes = when (targetType) {
                    "mod" -> arrayOf("application/java-archive", "application/octet-stream")
                    "world" -> arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
                    else -> arrayOf("*/*")
                }
                runOnUiThread {
                    openDocumentLauncher.launch(mimeTypes)
                }
            },
            onLaunchGame = { configJson ->
                runOnUiThread {
                    val intent = Intent(this, GameActivity::class.java).apply {
                        putExtra(GameActivity.EXTRA_LAUNCH_CONFIG, configJson)
                    }
                    startActivity(intent)
                }
            },
            onEvent = ::emitEvent
        )

        webView.addJavascriptInterface(bridge, "AndroidBridge")
        webView.loadUrl(ASSET_INDEX_URL)
    }

    /** Sends a structured event to `window.onNativeEvent(...)` inside WebView. */
    fun emitEvent(event: JSONObject) {
        val escaped = JSONObject.quote(event.toString())
        runOnUiThread {
            if (::webView.isInitialized) {
                webView.evaluateJavascript(
                    "if (typeof window.onNativeEvent === 'function') { window.onNativeEvent($escaped); }",
                    null
                )
            }
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onDestroy() {
        webView.removeJavascriptInterface("AndroidBridge")
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        const val ASSET_DOMAIN = "appassets.androidplatform.net"
        const val ASSET_BASE_URL = "https://$ASSET_DOMAIN/assets/mmine/"
        const val ASSET_INDEX_URL = "${ASSET_BASE_URL}index.html"
    }
}
