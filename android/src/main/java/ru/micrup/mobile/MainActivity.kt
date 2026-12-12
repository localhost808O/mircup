package ru.micrup.mobile

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.ActivityNotFoundException
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.*
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL

/** Pilot build. The device reaches the development server via adb reverse. */
class MainActivity : Activity() {
    private lateinit var browser: WebView
    private var picker: ValueCallback<Array<Uri>>? = null
    private data class Download(val url: String, val mime: String, val filename: String)

    private var pendingDownload: Download? = null
    private val endpoint = "http://127.0.0.1:8181/"
    private val pdfMime = "application/pdf"
    private val docxMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private val downloadPath = Regex("api/v1/(documents|contracts)/([a-f0-9-]{36})/file\\.(pdf|docx)")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.WHITE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        browser = WebView(this)
        setContentView(browser)
        with(browser.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        browser.setDownloadListener { url, _, _, mime, _ ->
            if (url == null || !url.startsWith(endpoint)) return@setDownloadListener
            val (route, id, extension) = downloadPath.matchEntire(url.removePrefix(endpoint))?.destructured
                ?: return@setDownloadListener
            val file = when {
                route == "documents" && extension == "pdf" && mime == pdfMime -> Download(url, pdfMime, "Micrup-$id.pdf")
                route == "contracts" && extension == "docx" && mime == docxMime -> Download(url, docxMime, "Micrup-contract.docx")
                else -> return@setDownloadListener
            }
            pendingDownload = file
            try {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = file.mime
                    putExtra(Intent.EXTRA_TITLE, file.filename)
                }, 8)
            } catch (_: ActivityNotFoundException) {
                pendingDownload = null
                Toast.makeText(this, "Не удалось открыть выбор папки", Toast.LENGTH_SHORT).show()
            }
        }
        browser.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                if (view.url?.startsWith(endpoint) != true) return false
                picker?.onReceiveValue(null)
                picker = callback
                try {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }, 7)
                } catch (_: ActivityNotFoundException) {
                    picker = null
                    return false
                }
                return true
            }
        }
        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.toString().startsWith(endpoint)) return false
                if (url.scheme == "mailto" || (url.scheme == "https" && url.host == "t.me")) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, url))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this@MainActivity, "Скопируйте контакт вручную", Toast.LENGTH_SHORT).show()
                    }
                }
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) view.loadDataWithBaseURL(null,
                    """<meta name="viewport" content="width=device-width"><body style="font:17px sans-serif;padding:24px">
                    <h2>Micrup</h2>Нет связи с сервером. Проверьте подключение к компьютеру.
                    <p><a href="$endpoint">Повторить</a></p></body>""", "text/html", "utf-8", null)
            }
        }
        browser.loadUrl(endpoint)
    }

    private fun saveFile(file: Download, uri: Uri) {
        val cookie = CookieManager.getInstance().getCookie(file.url).orEmpty()
        Thread {
            val result = runCatching {
                val connection = URL(file.url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 8000
                    connection.readTimeout = 15000
                    connection.instanceFollowRedirects = false
                    connection.setRequestProperty("Cookie", cookie)
                    check(connection.responseCode == 200 && connection.contentType?.substringBefore(';') == file.mime)
                    connection.inputStream.use { input ->
                        checkNotNull(contentResolver.openOutputStream(uri)).use { output -> input.copyTo(output) }
                    }
                } finally {
                    connection.disconnect()
                }
            }
            runOnUiThread {
                val text = if (result.isSuccess) "Файл сохранён" else "Не удалось сохранить файл. Повторите скачивание."
                Toast.makeText(this, text, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 8) {
            val file = pendingDownload
            pendingDownload = null
            val uri = data?.data
            if (resultCode == RESULT_OK && file != null && uri != null && uri.scheme == "content") saveFile(file,uri)
        }
        if (requestCode == 7) {
            val uri = data?.data?.takeIf { resultCode == RESULT_OK && it.scheme == "content" }
            picker?.onReceiveValue(uri?.let { arrayOf(it) })
            picker = null
        }
    }

    @Deprecated("Compatibility with devices from API 26")
    override fun onBackPressed() {
        browser.evaluateJavascript("window.micrupBack?.() === true") { handled ->
            if (handled != "true") moveTaskToBack(true)
        }
    }

    override fun onDestroy() {
        browser.destroy()
        super.onDestroy()
    }
}
