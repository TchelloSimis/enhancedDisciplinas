package com.tchello.edisciplinas.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Message
import android.view.View
import android.view.WindowManager
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tchello.edisciplinas.Campus
import com.tchello.edisciplinas.MainActivity
import com.tchello.edisciplinas.Portal
import com.tchello.edisciplinas.auth.*
import java.io.ByteArrayInputStream

/** Only the fixed Moodle and USP IdP origins; never hands off login redirects to the OS. */
@SuppressLint("SetJavaScriptEnabled")
@Composable internal fun PortalView(campus:Campus,target:Portal) {
    val activity=LocalContext.current as MainActivity
    var host by remember(target) { mutableStateOf(MOODLE_HOST) }
    var loading by remember(target) { mutableStateOf(true) }
    var problem by remember(target) { mutableStateOf<String?>(null) }
    val web=remember(target) { WebView(activity) }
    DisposableEffect(web) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            web.stopLoading(); web.webViewClient=WebViewClient();web.webChromeClient=null
            web.clearHistory();web.removeAllViews();web.destroy()
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    BackHandler { if(!target.signingIn && web.canGoBack()) web.goBack() else campus.closePortal() }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton({campus.closePortal()}) { Icon(Icons.Rounded.Close,"Fechar") }
            Text(host,Modifier.weight(1f),style=type.titleMedium)
            IconButton({
                problem=null
                if(target.signingIn) { campus.closePortal();campus.signIn() } else web.loadUrl(target.start)
            }) { Icon(Icons.Rounded.Refresh, if (target.signingIn) "Reiniciar login" else "Reabrir página") }
        }
        if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        problem?.let { Text(it,Modifier.padding(16.dp),color=c.error,style=type.bodyMedium) }
        AndroidView(modifier=Modifier.fillMaxWidth().weight(1f), factory={
            web.apply {
                isSaveEnabled=false;isSaveFromParentEnabled=false
                importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                settings.apply {
                    javaScriptEnabled=true;domStorageEnabled=true
                    javaScriptCanOpenWindowsAutomatically=false;setSupportMultipleWindows(true)
                    allowContentAccess=false;allowFileAccess=false;setGeolocationEnabled(false)
                    mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW;safeBrowsingEnabled=true
                    cacheMode=WebSettings.LOAD_NO_CACHE
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                webChromeClient=object:WebChromeClient() {
                    override fun onConsoleMessage(message:ConsoleMessage?)=true
                    override fun onCreateWindow(view:WebView?,dialog:Boolean,gesture:Boolean,result:Message?)=false
                }
                setDownloadListener { _,_,_,_,_ ->
                    loading=false;problem="Para salvar o PDF, abra-o no leitor."
                }
                webViewClient=object:WebViewClient() {
                    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                        val raw=request.url.toString()
                        if (officialHost(raw)!=null) return false
                        if(request.isForMainFrame) {
                            loading=false
                            if(target.signingIn && request.url.scheme in setOf(MoodleMobileSso.SCHEME,"moodlemobile")) {
                                campus.receive(target,raw,true,request.isRedirect)
                            } else problem="Link bloqueado: fora do login e do Moodle da USP."
                        }
                        return true
                    }
                    override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
                        if(officialHost(request.url.toString())!=null) return null
                        return WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),ByteArrayInputStream(ByteArray(0)))
                    }
                    override fun onPageStarted(view:WebView,url:String?,icon:Bitmap?) {
                        val domain=url?.let(::officialHost)
                        if(domain==null) {view.stopLoading();loading=false;return}
                        host=domain;loading=true;problem=null
                        if(domain==LOGIN_HOST) target.seenIdp=true
                    }
                    override fun onPageFinished(view:WebView,url:String?) {
                        if(campus.portal !== target || url==null || url!=view.url) return
                        val domain=officialHost(url)?:return
                        host=domain;loading=false
                        if(domain!=MOODLE_HOST || problem!=null) return
                        if(!target.signingIn) return
                        val path=android.net.Uri.parse(url).path
                        if(path=="/acessar/" && !target.forwarded && !target.seenIdp) {
                            target.forwarded=true
                            view.loadUrl("$SITE/auth/shibboleth")
                        } else if(target.seenIdp && !target.resumed && path in setOf("/","/my/","/my/courses.php","/index.php")) {
                            target.resumed=true;view.loadUrl(target.start)
                        }
                    }
                    override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError) {
                        if(request.isForMainFrame) {loading=false;problem="Não foi possível abrir a página. Confira a conexão e tente novamente."}
                    }
                    override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,error:WebResourceResponse) {
                        if(request.isForMainFrame) {loading=false;problem="A USP não concluiu o acesso (HTTP ${error.statusCode})."}
                    }
                }
                loadUrl(target.start)
            }
        })
        if(target.signingIn && target.seenIdp && host==MOODLE_HOST && !loading) {
            TextButton({web.loadUrl(target.start)},Modifier.align(Alignment.CenterHorizontally)) { Text("Voltar ao aplicativo") }
        }
    }
}
