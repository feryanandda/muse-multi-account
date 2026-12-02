package com.fery.musemulti

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Layar satu akun Muse. Tiap subclass (Acc0..Acc9) jalan di proses sendiri,
 * jadi cookie, cache, dan localStorage-nya terpisah dari akun lain.
 */
abstract class MuseActivity : ComponentActivity() {

    abstract val slot: Int

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var errorView: LinearLayout
    private lateinit var switcher: TextView

    private var ready = false
    private var accountName = ""
    private var foreground = false

    // Posisi tombol pindah akun, disimpan sebagai pecahan (0..1) dari area layar supaya aman saat HP diputar.
    private var fx = 0.86f
    private var fy = 0.07f

    private val handler = Handler(Looper.getMainLooper())
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private class PendingDownload(val sink: DownloadSink, val name: String, val mime: String)

    private val pending = ConcurrentHashMap<Int, PendingDownload>()
    private val blobSeq = AtomicInteger(0)

    // Deteksi "Muse selesai menjawab"
    private var busyTicks = 0
    private var idleTicks = 0
    private var armed = false

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            fileCallback?.onReceiveValue(uris)
            fileCallback = null
        }

    private val wipeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(AccountRegistry.EXTRA_SLOT, -1) == slot) wipeAndQuit()
        }
    }

    private val poller = object : Runnable {
        override fun run() {
            pollMuse()
            handler.postDelayed(this, 1500)
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val name = AccountStore.nameOf(this, slot)
        if (name == null) {
            // Akun sudah dihapus (misalnya dibuka dari notifikasi lama): kembali ke menu utama.
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finishAndRemoveTask()
            return
        }
        accountName = name

        WindowCompat.setDecorFitsSystemWindows(window, false)
        Notifier.ensureChannels(this)

        val prefs = getSharedPreferences("pos_acc$slot", MODE_PRIVATE)
        fx = prefs.getFloat("fx", fx)
        fy = prefs.getFloat("fy", fy)

        buildUi()
        setupWebView()
        applyTaskLabel()

        ContextCompat.registerReceiver(
            this, wipeReceiver, IntentFilter(AccountRegistry.ACTION_WIPE), ContextCompat.RECEIVER_NOT_EXPORTED
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(AccountRegistry.START_URL)
        }

        ready = true
        handler.postDelayed(poller, 3000)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (ready) webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!ready) return
        foreground = true
        webView.onResume()
        // Nama bisa diganti dari menu utama selagi proses ini hidup.
        AccountStore.nameOf(this, slot)?.let {
            if (it != accountName) {
                accountName = it
                switcher.text = "$it ▾"
                applyTaskLabel()
            }
        }
        Notifier.cancelReply(this, slot)
        root.post { applyPosition() }
    }

    override fun onPause() {
        foreground = false
        // webView.onPause() sengaja tidak dipanggil: supaya deteksi "selesai menjawab" tetap jalan di latar belakang.
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (ready) {
            try { unregisterReceiver(wipeReceiver) } catch (_: Exception) {}
            fileCallback?.onReceiveValue(null)
            fileCallback = null
            root.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun applyTaskLabel() {
        setTaskDescription(ActivityManager.TaskDescription(accountName))
    }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Palette.BG) }

        webView = WebView(this).apply { setBackgroundColor(Palette.BG) }
        root.addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(progress, FrameLayout.LayoutParams(MATCH_PARENT, dp(3)).apply { gravity = Gravity.TOP })

        errorView = buildErrorView()
        root.addView(errorView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        switcher = buildSwitcher()
        root.addView(switcher, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        // Layar penuh (edge-to-edge): beri ruang untuk status bar, navigation bar, notch, dan keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val i = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPosition() }
        switcher.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPosition() }

        setContentView(root)
    }

    private fun buildErrorView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Palette.BG)
        visibility = View.GONE
        isClickable = true
        setPadding(dp(32), dp(32), dp(32), dp(32))

        addView(TextView(context).apply {
            text = "Gagal memuat halaman"
            setTextColor(Palette.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        addView(TextView(context).apply {
            text = "Periksa koneksi internetmu lalu coba lagi."
            setTextColor(Palette.MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(20))
        })
        addView(Button(context).apply {
            text = "Coba lagi"
            setOnClickListener {
                errorView.visibility = View.GONE
                if (webView.url.isNullOrEmpty()) webView.loadUrl(AccountRegistry.START_URL) else webView.reload()
            }
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildSwitcher(): TextView = TextView(this).apply {
        text = "$accountName ▾"
        setTextColor(Palette.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = roundRect(0xE61F1F33.toInt(), dp(20).toFloat(), 0x668B5CF6, dp(1))
        elevation = dp(6).toFloat()
        setOnTouchListener(DragListener())
    }

    /** Ketuk = buka menu pindah akun. Tahan lalu seret = pindahkan tombol. */
    private inner class DragListener : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0f
        private var startY = 0f
        private var dragging = false
        private var moved = false
        private val slop = ViewConfiguration.get(this@MuseActivity).scaledTouchSlop

        private val longPress = Runnable {
            dragging = true
            switcher.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            switcher.alpha = 0.85f
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = v.x
                    startY = v.y
                    dragging = false
                    moved = false
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    v.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging) {
                        if (abs(dx) > slop || abs(dy) > slop) {
                            moved = true
                            handler.removeCallbacks(longPress)
                        }
                    } else {
                        v.x = (startX + dx).coerceIn(minX(), maxX())
                        v.y = (startY + dy).coerceIn(minY(), maxY())
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    v.alpha = 1f
                    if (dragging) savePosition() else if (!moved) showSwitcherMenu()
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    v.alpha = 1f
                    if (dragging) savePosition()
                }
            }
            return true
        }
    }

    private fun minX() = root.paddingLeft.toFloat()
    private fun minY() = root.paddingTop.toFloat()
    private fun maxX() = (root.width - root.paddingRight - switcher.width).toFloat().coerceAtLeast(minX())
    private fun maxY() = (root.height - root.paddingBottom - switcher.height).toFloat().coerceAtLeast(minY())

    private fun applyPosition() {
        if (!ready || root.width == 0 || switcher.width == 0) return
        val aw = (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(1)
        val ah = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(1)
        switcher.x = (root.paddingLeft + fx * aw - switcher.width / 2f).coerceIn(minX(), maxX())
        switcher.y = (root.paddingTop + fy * ah - switcher.height / 2f).coerceIn(minY(), maxY())
    }

    private fun savePosition() {
        val aw = (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(1)
        val ah = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(1)
        fx = ((switcher.x + switcher.width / 2f - root.paddingLeft) / aw).coerceIn(0f, 1f)
        fy = ((switcher.y + switcher.height / 2f - root.paddingTop) / ah).coerceIn(0f, 1f)
        getSharedPreferences("pos_acc$slot", MODE_PRIVATE).edit()
            .putFloat("fx", fx).putFloat("fy", fy).apply()
    }

    private fun showSwitcherMenu() {
        val accounts = AccountStore.list(this)
        val labels = accounts.map { (if (it.slot == slot) "● " else "") + it.name } + "☰ Menu utama"
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Pindah akun")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == accounts.size) {
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    val target = accounts[which]
                    if (target.slot != slot) {
                        startActivity(
                            Intent(this, AccountRegistry.activityClass(target.slot))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
            .show()
    }

    // ---------------------------------------------------------------- WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = true
        s.javaScriptCanOpenWindowsAutomatically = true
        s.setSupportMultipleWindows(false)
        // Hilangkan penanda "; wv" supaya login (misalnya lewat Google) tidak ditolak sebagai WebView.
        s.userAgentString = s.userAgentString
            .replace("; wv", "")
            .replace(Regex("Version/\\d+\\.\\d+\\s"), "")

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(DownloadBridge(), "MuseAndroid")
        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            handleDownload(url, userAgent, contentDisposition, mimetype)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                return when (uri.scheme) {
                    "http", "https", "about", "blob", "data", "javascript", null -> false
                    else -> {
                        try {
                            val intent = if (uri.scheme == "intent") {
                                Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                                    addCategory(Intent.CATEGORY_BROWSABLE)
                                    component = null
                                    selector = null
                                }
                            } else {
                                Intent(Intent.ACTION_VIEW, uri)
                            }
                            startActivity(intent)
                        } catch (_: Exception) {
                        }
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                errorView.visibility = View.GONE
                progress.progress = 0
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progress.visibility = View.GONE
                injectPageScripts()
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) errorView.visibility = View.VISIBLE
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null) return false
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback

                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    val types = fileChooserParams?.acceptTypes?.filter { it.contains('/') }.orEmpty()
                    if (types.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                    putExtra(
                        Intent.EXTRA_ALLOW_MULTIPLE,
                        fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                    )
                }
                return try {
                    filePicker.launch(Intent.createChooser(intent, "Pilih file"))
                    true
                } catch (_: Exception) {
                    fileCallback = null
                    filePathCallback.onReceiveValue(null)
                    false
                }
            }
        }
    }

    private fun injectPageScripts() {
        val flag = if (Settings.enterNewline(this)) "true" else "false"
        webView.evaluateJavascript("window.__museEnterNewline=$flag;", null)
        webView.evaluateJavascript(ENTER_JS, null)
    }

    // ---------------------------------------------------------------- notifikasi "selesai menjawab"

    private fun pollMuse() {
        if (!ready) return
        webView.evaluateJavascript(POLL_JS) { raw ->
            try {
                val inner = JSONTokener(raw).nextValue() as? String
                if (inner != null) {
                    val o = JSONObject(inner)
                    onPoll(o.optBoolean("busy"), o.optString("text"))
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun onPoll(busy: Boolean, text: String) {
        if (busy) {
            busyTicks++
            idleTicks = 0
            if (busyTicks >= 2) armed = true
        } else {
            busyTicks = 0
            if (armed) {
                idleTicks++
                if (idleTicks >= 2) {
                    armed = false
                    idleTicks = 0
                    if (!foreground && Settings.notifyOnReply(this)) {
                        Notifier.replyDone(
                            this, slot, accountName,
                            text.replace(Regex("\\s+"), " ").trim().take(120)
                        )
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- hapus akun

    private fun wipeAndQuit() {
        try {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
            WebStorage.getInstance().deleteAllData()
            webView.clearCache(true)
            webView.clearHistory()
        } catch (_: Exception) {
        }
        finishAndRemoveTask()
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 500)
    }

    // ---------------------------------------------------------------- unduhan

    private fun toast(msg: String) {
        runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun handleDownload(url: String, userAgent: String?, contentDisposition: String?, mime: String?) {
        val type = mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        when {
            url.startsWith("blob:") ->
                downloadBlob(url, URLUtil.guessFileName("file", contentDisposition, type), type)
            url.startsWith("data:") ->
                downloadDataUrl(url, URLUtil.guessFileName("file", contentDisposition, type))
            else -> downloadHttp(url, userAgent, URLUtil.guessFileName(url, contentDisposition, type), type)
        }
    }

    private fun downloadHttp(url: String, userAgent: String?, name: String, mime: String) {
        try {
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setMimeType(mime)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
            if (!userAgent.isNullOrBlank()) req.addRequestHeader("User-Agent", userAgent)
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("Mengunduh $name")
        } catch (e: Exception) {
            toast("Gagal mengunduh: ${e.message}")
        }
    }

    private fun downloadDataUrl(url: String, name: String) {
        Thread {
            try {
                val comma = url.indexOf(',')
                val meta = url.substring(5, comma)
                val payload = url.substring(comma + 1)
                val bytes = if (meta.endsWith(";base64")) {
                    Base64.decode(payload, Base64.DEFAULT)
                } else {
                    Uri.decode(payload).toByteArray()
                }
                val mime = meta.substringBefore(';').ifBlank { "application/octet-stream" }
                val sink = DownloadStore.open(this, name, mime)
                sink.out.write(bytes)
                val uri = sink.finish()
                Notifier.downloadDone(this, name, uri, mime)
            } catch (e: Exception) {
                toast("Gagal menyimpan file")
            }
        }.start()
    }

    /** File blob: dibaca di halaman lalu dikirim ke aplikasi per potongan ~768 KB. */
    private fun downloadBlob(url: String, name: String, mime: String) {
        val id = blobSeq.incrementAndGet()
        val js = BLOB_JS
            .replace("%ID%", id.toString())
            .replace("%URL%", JSONObject.quote(url))
            .replace("%NAME%", JSONObject.quote(name))
            .replace("%MIME%", JSONObject.quote(mime))
        webView.evaluateJavascript(js, null)
        toast("Menyimpan $name")
    }

    private inner class DownloadBridge {
        @JavascriptInterface
        fun begin(id: Int, name: String, mime: String) {
            try {
                pending[id] = PendingDownload(DownloadStore.open(this@MuseActivity, name, mime), name, mime)
            } catch (e: Exception) {
                toast("Gagal menyimpan file")
            }
        }

        @JavascriptInterface
        fun chunk(id: Int, base64: String) {
            try {
                pending[id]?.sink?.out?.write(Base64.decode(base64, Base64.DEFAULT))
            } catch (e: Exception) {
                pending.remove(id)?.sink?.abort()
                toast("Gagal menyimpan file")
            }
        }

        @JavascriptInterface
        fun end(id: Int) {
            val p = pending.remove(id) ?: return
            try {
                val uri = p.sink.finish()
                Notifier.downloadDone(this@MuseActivity, p.name, uri, p.mime)
                toast("Tersimpan di Downloads: ${p.name}")
            } catch (e: Exception) {
                toast("Gagal menyimpan file")
            }
        }

        @JavascriptInterface
        fun fail(id: Int, message: String) {
            pending.remove(id)?.sink?.abort()
            toast("Gagal mengunduh file")
        }
    }

    companion object {
        /** Enter di textarea / kolom ketik = baris baru, bukan kirim. Dikirim lewat tombol kirim di layar. */
        private val ENTER_JS = """
            (function(){
              if (window.__museEnterFix) return;
              window.__museEnterFix = true;
              document.addEventListener('keydown', function(e){
                if (!window.__museEnterNewline) return;
                if (e.key !== 'Enter' || e.shiftKey || e.isComposing) return;
                var t = e.target;
                if (!t) return;
                var isTextarea = t.tagName === 'TEXTAREA';
                if (!isTextarea && !t.isContentEditable) return;
                e.preventDefault();
                e.stopImmediatePropagation();
                if (isTextarea) { document.execCommand('insertText', false, '\n'); }
                else { document.execCommand('insertLineBreak'); }
              }, true);
            })();
        """.trimIndent()

        /**
         * Menebak status dari halaman muse.ai: tombol Stop ada selama Muse masih menjawab.
         * Kalau tampilan muse.ai berubah, daftar selector di sini yang perlu disesuaikan.
         */
        private val POLL_JS = """
            (function(){
              var stopSel = 'button[aria-label*="stop" i],button[aria-label*="berhenti" i],button[title*="stop" i],[data-testid*="stop" i]';
              var busy = !!document.querySelector(stopSel);
              var text = '';
              try {
                var nodes = document.querySelectorAll('[data-message-author-role="assistant"],[data-role="assistant"],.assistant,.markdown,.prose');
                if (nodes.length) { text = (nodes[nodes.length - 1].innerText || '').trim(); }
              } catch (e) {}
              return JSON.stringify({busy: busy, text: text.slice(0, 200)});
            })();
        """.trimIndent()

        private val BLOB_JS = """
            (async function(){
              var id = %ID%;
              try {
                var r = await fetch(%URL%);
                var b = await r.blob();
                MuseAndroid.begin(id, %NAME%, b.type || %MIME%);
                var step = 786432;
                for (var o = 0; o < b.size; o += step) {
                  var d = await new Promise(function(res, rej){
                    var fr = new FileReader();
                    fr.onload = function(){ res(fr.result); };
                    fr.onerror = rej;
                    fr.readAsDataURL(b.slice(o, o + step));
                  });
                  MuseAndroid.chunk(id, d.substring(d.indexOf(',') + 1));
                }
                MuseAndroid.end(id);
              } catch (e) {
                MuseAndroid.fail(id, String(e));
              }
            })();
        """.trimIndent()
    }
}
