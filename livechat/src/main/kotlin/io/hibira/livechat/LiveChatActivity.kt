package io.hibira.livechat

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * The chat, full screen, in a web view. Start it with [HibiraLiveChat.open].
 * It finishes when the visitor closes the chat or presses Back.
 */
class LiveChatActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var options: LiveChatOptions
    private var files: ValueCallback<Array<Uri>>? = null

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        files?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        files = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        options = (if (Build.VERSION.SDK_INT >= 33) {
            intent.getSerializableExtra(EXTRA_OPTIONS, LiveChatOptions::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra(EXTRA_OPTIONS) as? LiveChatOptions
        }) ?: return finish()

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        // The visitor's chat continues on the next open: keep the page's storage.
        web.settings.domStorageEnabled = true
        web.settings.setSupportMultipleWindows(true)
        web.addJavascriptInterface(Bridge(), "HibiraAndroid")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val url = req.url.toString()
                if (!req.isForMainFrame || LiveChatUrls.staysInChat(url, options)) return false
                openOutside(req.url)
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                files?.onReceiveValue(null)
                files = cb
                return try {
                    pick.launch(params.createIntent())
                    true
                } catch (e: ActivityNotFoundException) {
                    files = null
                    false
                }
            }

            // Links that open a new window (target=_blank) go to the system.
            override fun onCreateWindow(view: WebView, dialog: Boolean, gesture: Boolean, msg: Message): Boolean {
                val probe = WebView(view.context)
                probe.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        openOutside(r.url)
                        v.destroy()
                        return true
                    }
                }
                (msg.obj as WebView.WebViewTransport).webView = probe
                msg.sendToTarget()
                return true
            }
        }
        setContentView(web)
        // Edge to edge (target SDK 35): keep the chat clear of the bars and the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(web) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finish()
        })
        web.loadUrl(LiveChatUrls.url(options, packageName))
    }

    private fun openOutside(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            // nothing can open it
        }
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.removeJavascriptInterface("HibiraAndroid")
            web.destroy()
        }
        super.onDestroy()
    }

    private inner class Bridge {
        @JavascriptInterface
        fun postMessage(json: String) {
            val e = LiveChatUrls.event(json) ?: return
            runOnUiThread {
                HibiraLiveChat.emit(e)
                if (e is LiveChatEvent.Close) finish()
            }
        }
    }

    companion object {
        const val EXTRA_OPTIONS = "io.hibira.livechat.options"
    }
}
