package app.ytmdesk.android.catalog

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import app.ytmdesk.android.core.Diagnostics
import app.ytmdesk.android.core.ProxyConfig
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Mints BotGuard PoTokens locally in an isolated WebView for `WEB_REMIX` and `TV` InnerTube requests.
 */
internal class BotGuardTokenProvider(
    private val context: Context,
) : TokenProvider {
    private val lock = Mutex()
    private val http = OkHttpClient.Builder()
        .proxySelector(ProxyConfig.selector)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private var webView: WebView? = null
    private var sessionVisitorData: String? = null
    private var sessionToken: String? = null
    private var expiresAtMs: Long = 0L

    override val capabilities = TokenProviderCapabilities(
        providers = setOf(PoTokenProviderKind.WEB_BOTGUARD),
        usesWebView = true,
    )

    override suspend fun getPoToken(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? = lock.withLock {
        try {
            withTimeout(BUDGET_MS) {
                val effVisitor = visitorData.ifBlank { sessionVisitorData.orEmpty() }
                if (webView == null || sessionToken.isNullOrBlank() ||
                    sessionVisitorData != effVisitor || System.currentTimeMillis() >= expiresAtMs
                ) {
                    bootstrap(effVisitor)
                }
                val videoToken = mint(videoId)
                PoTokenResult(
                    playerRequestToken = checkNotNull(sessionToken),
                    streamingDataToken = videoToken,
                    visitorData = effVisitor,
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException && e !is TimeoutCancellationException) throw e
            Diagnostics.record("potoken.failed", e)
            close()
            null
        }
    }

    override suspend fun invalidateAttestation() {
        lock.withLock {
            close()
        }
    }

    override suspend fun close() {
        val view = webView ?: return
        webView = null
        sessionToken = null
        expiresAtMs = 0L
        withContext(Dispatchers.Main) {
            runCatching {
                view.loadUrl("about:blank")
                view.destroy()
            }
        }
    }

    private suspend fun bootstrap(visitorData: String) {
        close()
        val bridge = Bridge()
        val view = withContext(Dispatchers.Main) { newWebView(bridge) }
        webView = view
        bridge.pageReady.await()

        val challenge = parseChallenge(post(CREATE_URL, "[\"$REQUEST_KEY\"]"))
        evaluate(
            view,
            """try {
                runBotGuard($challenge).then(function (r) {
                    window.webPoSignalOutput = r.webPoSignalOutput
                    $BRIDGE.onBotguard(r.botguardResponse)
                }, function (e) { $BRIDGE.onError(String(e)) })
            } catch (e) { $BRIDGE.onError(String(e)) }""",
        )
        val botguardResponse = bridge.botguard.await()

        val generated = Json.parseToJsonElement(
            post(GENERATE_IT_URL, "[\"$REQUEST_KEY\",\"$botguardResponse\"]"),
        ).jsonArray
        val integrityToken = youtubeBase64(generated[0].jsonPrimitive.content)
        val ttlSeconds = generated[1].jsonPrimitive.long
        val made = evaluate(
            view,
            "(function(){try{window.poMinter = webPoSignalOutput[0](${uint8Array(integrityToken)});" +
                "return typeof poMinter}catch(e){return 'error: '+e}})()",
        )
        check(made == "\"function\"") { "no minter: $made" }

        expiresAtMs = System.currentTimeMillis() + (ttlSeconds - 600).coerceAtLeast(300) * 1000L
        sessionVisitorData = visitorData
        sessionToken = if (visitorData.isNotEmpty()) mint(visitorData) else mint("CgtsbG11c2ljGAE%3D")
        Diagnostics.record("potoken.ready", operation = "it_${integrityToken.size}b")
    }

    private suspend fun mint(identifier: String): String {
        val view = checkNotNull(webView) { "BotGuard not initialized" }
        val bytes = identifier.encodeToByteArray()
        val res = evaluate(
            view,
            "(function(){try{var t = poMinter(${uint8Array(bytes)});" +
                "if (!(t instanceof Uint8Array)) return 'error: not Uint8Array';" +
                "return Array.from(t).join(',')}catch(e){return 'error: '+e}})()",
        )?.removeSurrounding("\"")
        check(res != null && res.isNotEmpty() && !res.startsWith("error")) { "minting: $res" }
        val token = res.split(',').map { it.trim().toInt().toByte() }.toByteArray()
        return Base64.getUrlEncoder().encodeToString(token)
    }

    private class Bridge {
        val pageReady = CompletableDeferred<Unit>()
        val botguard = CompletableDeferred<String>()

        @JavascriptInterface
        fun onPageReady() {
            pageReady.complete(Unit)
        }

        @JavascriptInterface
        fun onBotguard(response: String) {
            botguard.complete(response)
        }

        @JavascriptInterface
        fun onError(error: String) {
            val e = IllegalStateException("BotGuard: $error")
            pageReady.completeExceptionally(e)
            botguard.completeExceptionally(e)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(bridge: Bridge): WebView =
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.userAgentString = USER_AGENT
            settings.blockNetworkLoads = true
            settings.safeBrowsingEnabled = false
            addJavascriptInterface(bridge, BRIDGE)
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    if (message.message().contains("Uncaught")) bridge.onError(message.message())
                    return super.onConsoleMessage(message)
                }
            }
            loadDataWithBaseURL(
                "https://www.youtube.com",
                HARNESS.replaceFirst("</script>", "\n$BRIDGE.onPageReady()</script>"),
                "text/html",
                "utf-8",
                null,
            )
        }

    private suspend fun evaluate(view: WebView, js: String): String? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont -> view.evaluateJavascript(js) { cont.resume(it) } }
        }

    private suspend fun post(url: String, body: String): String =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("x-goog-api-key", GOOGLE_API_KEY)
                .header("x-user-agent", "grpc-web-javascript/0.1")
                .post(body.toRequestBody("application/json+protobuf".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "${url.substringAfterLast('/')} HTTP ${resp.code}" }
                resp.body.string()
            }
        }

    private companion object {
        const val BUDGET_MS = 18_000L
        const val BRIDGE = "DeskBotGuard"
        const val CREATE_URL = "https://www.youtube.com/api/jnn/v1/Create"
        const val GENERATE_IT_URL = "https://www.youtube.com/api/jnn/v1/GenerateIT"
        const val GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
        const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun parseChallenge(raw: String): String {
            val scrambled = Json.parseToJsonElement(raw).jsonArray
            val data = if (scrambled.size > 1 && (scrambled[1] as? JsonPrimitive)?.isString == true) {
                val descrambled = youtubeBase64(scrambled[1].jsonPrimitive.content)
                    .map { (it + 97).toByte() }
                    .toByteArray()
                Json.parseToJsonElement(descrambled.decodeToString()).jsonArray
            } else {
                scrambled[0].jsonArray
            }
            fun text(i: Int) = (data.getOrNull(i) as? JsonPrimitive)?.contentOrNull
            fun firstText(i: Int) = (data.getOrNull(i) as? JsonArray)
                ?.firstOrNull { it is JsonPrimitive && it.isString }
                ?.jsonPrimitive
                ?.content
            return buildJsonObject {
                put("messageId", text(0))
                putJsonObject("interpreterJavascript") {
                    put("privateDoNotAccessOrElseSafeScriptWrappedValue", firstText(1))
                    put("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue", firstText(2))
                }
                put("interpreterHash", text(3))
                put("program", text(4))
                put("globalName", text(5))
                put("clientExperimentsStateBlob", text(7))
            }.toString()
        }

        fun youtubeBase64(text: String): ByteArray =
            Base64.getDecoder().decode(text.replace('-', '+').replace('_', '/').replace('.', '='))

        fun uint8Array(bytes: ByteArray) =
            bytes.joinToString(",", "new Uint8Array([", "])") { it.toUByte().toString() }

        const val HARNESS = """<!DOCTYPE html>
<html lang="en"><head><title></title><script>
function loadBotGuard(challengeData) {
  this.vm = this[challengeData.globalName];
  this.program = challengeData.program;
  this.vmFunctions = {};
  if (!this.vm || !this.vm.a) throw new Error('BotGuard VM missing');
  const cb = function (asyncFn) { this.vmFunctions = { asyncSnapshotFunction: asyncFn }; };
  this.vm.a(this.program, cb, true, this.userInteractionElement, function () {}, [ [], [] ]);
  return new Promise(function (resolve, reject) {
    var i = 0;
    var id = setInterval(function () {
      if (this.vmFunctions && this.vmFunctions.asyncSnapshotFunction) {
        clearInterval(id);
        resolve(this);
      } else if (++i >= 10000) {
        clearInterval(id);
        reject("asyncSnapshotFunction timeout");
      }
    }, 1);
  });
}
function snapshot(args) {
  return new Promise(function (resolve, reject) {
    if (!this.vmFunctions.asyncSnapshotFunction) return reject(new Error('No snapshot fn'));
    this.vmFunctions.asyncSnapshotFunction(function (resp) { resolve(resp); }, [
      args.contentBinding, args.signedTimestamp, args.webPoSignalOutput, args.skipPrivacyBuffer
    ]);
  });
}
function runBotGuard(challengeData) {
  const code = challengeData.interpreterJavascript.privateDoNotAccessOrElseSafeScriptWrappedValue;
  if (!code) throw new Error('Missing BotGuard script');
  new Function(code)();
  const webPoSignalOutput = [];
  return loadBotGuard({ globalName: challengeData.globalName, globalObj: this, program: challengeData.program })
    .then(function (bg) { return bg.snapshot({ webPoSignalOutput: webPoSignalOutput }); })
    .then(function (resp) { return { webPoSignalOutput: webPoSignalOutput, botguardResponse: resp }; });
}
</script></head><body></body></html>"""
    }
}
