package com.tchello.edisciplinas.ui

import android.app.Application
import android.os.Bundle
import android.view.View
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Process-local and initialized once, including across Activity recreation.
private val isolatedProfile by lazy {
    runCatching {
        WebView.setDataDirectorySuffix("pdfweb")
        CookieManager.getInstance().setAcceptCookie(false)
    }.isSuccess
}

class PdfWebActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.getStringExtra(PDF_WEB_URL)?.let(::safePdfLink)
        if (link == null || Application.getProcessName() != "$packageName:pdfweb") {
            finish()
            return
        }
        val isolated = isolatedProfile
        enableEdgeToEdge()
        val mode = Appearance.read(intent.getIntExtra(PDF_APPEARANCE, 0))
        setContent {
            CampusTheme(window, mode) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().imePadding()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { finish() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar")
                            }
                            Text(URI(link).host, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { copyPdfLink(link) }) {
                                Icon(Icons.Rounded.ContentCopy, "Copiar link")
                            }
                        }
                        if (isolated) PdfWebDocument(link)
                        else Text("Navegador indisponível", Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfWebDocument(link: String) {
    val dark = LocalAppearance.current.dark(isSystemInDarkTheme())
    var restorePosition by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var next by remember { mutableStateOf<String?>(null) }
    next?.let { PdfWebLink(it) { next = null } }
    key(attempt) {
        var html by remember { mutableStateOf<String?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(link) {
            try {
                html = withContext(Dispatchers.IO) { pdfWebPage(link) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
        val page = html
        when {
            failed -> Column(Modifier.padding(16.dp)) {
                Text("Não foi possível abrir a página.")
                TextButton(onClick = { attempt++ }) { Text("Tentar novamente") }
            }
            page == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        isSaveEnabled = false
                        isSaveFromParentEnabled = false
                        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                        settings.apply {
                            blockNetworkLoads = true
                            blockNetworkImage = true
                            javaScriptEnabled = false
                            javaScriptCanOpenWindowsAutomatically = false
                            domStorageEnabled = false
                            allowContentAccess = false
                            allowFileAccess = false
                            setGeolocationEnabled(false)
                            setSupportMultipleWindows(true)
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            builtInZoomControls = true
                            displayZoomControls = false
                        }
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        setDownloadListener { _, _, _, _, _ -> failed = true }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                val (x, y) = restorePosition ?: return
                                restorePosition = null
                                view.post { view.scrollTo(x, y) }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (request.isForMainFrame && request.hasGesture() && request.method == "GET") {
                                    next = request.url.toString()
                                }
                                return true
                            }

                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                                WebResourceResponse("text/plain", "UTF-8", null)

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) failed = true
                            }

                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                failed = true
                                return true
                            }
                        }
                    }
                },
                update = { view ->
                    if (view.tag != dark) {
                        if (view.tag != null) restorePosition = view.scrollX to view.scrollY
                        view.tag = dark
                        view.loadDataWithBaseURL(link, themedPdfPage(page, dark), "text/html", "UTF-8", null)
                        view.setBackgroundColor(if (dark) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                },
                onReset = null,
                onRelease = { it.destroy() }
            )
        }
    }
}
