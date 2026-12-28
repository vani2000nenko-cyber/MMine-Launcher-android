package com.mmine.launcher

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Landscape fullscreen game screen.
 *
 * The native Zalith Launcher 2 `SurfaceView` + renderer (MobileGlues / Zink / GL4ES)
 * attaches beneath the transparent touch-control overlay. The overlay reuses the
 * exact photo-style layout (`controls.html` / `MobileControls.jsx`):
 *   - D-pad cross bottom-left (up / left / sneak center / right / down)
 *   - Jump button bottom-right
 *   - Top-center buttons (inventory / chat / pause)
 *   - 9-slot hotbar bottom-center
 */
class GameActivity : AppCompatActivity() {

    private lateinit var overlayView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        setContentView(R.layout.activity_game)

        overlayView = findViewById(R.id.controls_overlay)
        overlayView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        with(overlayView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = true
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        overlayView.addJavascriptInterface(ControlInputBridge(), "GameControlBridge")
        overlayView.loadUrl(MainActivity.ASSET_BASE_URL + "controls.html")
    }

    private inner class ControlInputBridge {
        @JavascriptInterface
        fun onControl(action: String, pressed: Boolean) {
            // Hook for Zalith Launcher 2 native LayerController / GLFW key dispatch.
            // Expected actions: forward, back, left, right, sneak, jump,
            // inventory, chat, pause, slot1..slot9.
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
        overlayView.removeJavascriptInterface("GameControlBridge")
        overlayView.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_LAUNCH_CONFIG = "launch_config_json"
    }
}
