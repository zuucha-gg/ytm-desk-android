package app.ytmdesk.android.lyrics

import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import app.ytmdesk.android.ui.DeskLanguage
import app.ytmdesk.android.ui.DeskStrings
import app.ytmdesk.android.ui.DeskText
import app.ytmdesk.android.ui.DeskTheme
import app.ytmdesk.android.ui.LocalDeskStrings
import app.ytmdesk.android.core.Diagnostics
import kotlinx.coroutines.*
import org.json.JSONTokener

class LyricsAuthActivity : ComponentActivity() {
    private lateinit var browser: WebView
    private var submitting = false
    private var failure by mutableStateOf<String?>(null)
    private var checking by mutableStateOf(false)
    private val sources by lazy { LyricsSources(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val language = DeskLanguage.load(this)
        val strings = DeskStrings.load(this, language)
        val theme = DeskTheme.fromPreference(getSharedPreferences("appearance", MODE_PRIVATE).getString("theme", null))
        browser = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isChallenge()) loadFailed()
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isChallenge()) loadFailed()
                }
            }
        }
        setContent {
            MaterialTheme(colorScheme = remember { theme.colors() }) {
                CompositionLocalProvider(LocalDeskStrings provides strings) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                            Column(Modifier.widthIn(max = 500.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically) {
                                    DeskText("Better Lyrics", style = MaterialTheme.typography.titleLarge)
                                    TextButton(onClick = { finish() }) { DeskText("关闭") }
                                }
                                DeskText(failure ?: if (checking) "正在验证…" else "完成 Better Lyrics 验证后会自动返回",
                                    color = if (failure != null) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant)
                                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                                if (failure != null) OutlinedButton(onClick = { loadChallenge(language) }) { DeskText("重试") }
                                AndroidView(factory = { browser }, modifier = Modifier.fillMaxWidth().height(300.dp))
                            }
                        }
                    }
                }
            }
        }
        loadChallenge(language)
        lifecycleScope.launch {
            while (isActive) {
                delay(600)
                if (!submitting && failure == null) browser.evaluateJavascript("window.ytmChallenge||null") { encoded ->
                    val token = runCatching { JSONTokener(encoded).nextValue() as? String }.getOrNull()
                    if (token != null && token.length in 10..8192 && !submitting && failure == null) {
                        submitting = true
                        checking = true
                        lifecycleScope.launch {
                            try {
                                sources.authorize(token)
                                Diagnostics.record("lyrics.auth.ok")
                                setResult(RESULT_OK)
                                finish()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                Diagnostics.record("lyrics.auth.failed", e)
                                checking = false
                                failure = "验证失败，请重试。"
                            }
                        }
                    }
                }
            }
        }
    }

    private fun WebResourceRequest.isChallenge() = url.host == "lyrics.api.dacubeking.com" && url.path == "/challenge"
    private fun loadFailed() {
        if (!submitting) {
            failure = "无法加载 Better Lyrics 验证，请重试。"
            Diagnostics.record("lyrics.auth.page_failed")
        }
    }

    private fun loadChallenge(language: DeskLanguage) {
        failure = null
        checking = false
        submitting = false
        browser.loadDataWithBaseURL("http://127.0.0.1/", """
            <!doctype html><html lang="${language.tag}"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>body{margin:0}iframe{display:block;width:100%;height:275px;border:0}</style>
            <iframe id="challenge" src="https://lyrics.api.dacubeking.com/challenge"></iframe>
            <script>window.addEventListener('message',function(e){
              if(e.origin==='https://lyrics.api.dacubeking.com' && e.source===document.getElementById('challenge').contentWindow &&
                 e.data && e.data.type==='turnstile-token' && typeof e.data.token==='string')window.ytmChallenge=e.data.token;
            });</script>
        """.trimIndent(), "text/html", "UTF-8", null)
    }
    override fun onDestroy() { browser.stopLoading(); browser.destroy(); sources.close(); super.onDestroy() }
}
