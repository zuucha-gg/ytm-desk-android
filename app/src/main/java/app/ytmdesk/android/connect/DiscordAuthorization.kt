package app.ytmdesk.android.connect

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.net.Uri
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.ytmdesk.android.MainActivity
import app.ytmdesk.android.core.Diagnostics
import app.ytmdesk.android.core.awaitResponse
import app.ytmdesk.android.core.readLimited
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

internal class DiscordAuthorization {
    enum class Phase { IDLE, AWAITING, VERIFYING, FINISHED, SETUP_REQUIRED }
    data class Status(val phase: Phase = Phase.IDLE, val message: String = "")

    private data class Pending(val state: String, val verifier: String, val expiresAt: Long)
    private var pending: Pending? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var expiration: Job? = null
    private val random = SecureRandom()
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).followRedirects(false).build()
    private val mutableStatus = MutableStateFlow(Status())
    val status = mutableStatus.asStateFlow()

    fun begin(): Uri? {
        val phase = mutableStatus.value.phase
        if (phase == Phase.AWAITING || phase == Phase.VERIFYING) return null
        expiration?.cancel()
        val request = Pending(randomValue(), randomValue(), SystemClock.elapsedRealtime() + AUTHORIZATION_TIMEOUT_MS)
        pending = request
        expiration = scope.launch {
            delay(AUTHORIZATION_TIMEOUT_MS)
            if (pending === request) {
                pending = null
                if (mutableStatus.value.phase == Phase.AWAITING) authorizationExpired()
            }
        }
        Diagnostics.record("discord.oauth.started")
        mutableStatus.value = Status(Phase.AWAITING, "请在 Discord 页面完成登录和授权。")
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(request.verifier.toByteArray()))
        return Uri.parse("https://discord.com/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id", APPLICATION_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", CALLBACK)
            .appendQueryParameter("scope", "openid $PRESENCE_SCOPE")
            .appendQueryParameter("state", request.state)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .build()
    }

    fun browserUnavailable() {
        pending = null
        expiration?.cancel()
        Diagnostics.record("discord.oauth.browser_unavailable")
        finish("无法打开浏览器。")
    }

    fun browserClosed() {
        if (pending == null) return
        // On older browsers the tab can close just before Android delivers the redirect intent.
        Diagnostics.record("discord.oauth.browser_closed")
        finish("授权页面已关闭，可以重新登录。")
    }

    fun cancel() {
        if (pending == null) return
        pending = null
        expiration?.cancel()
        Diagnostics.record("discord.oauth.cancelled")
        finish("已取消本次 Discord 授权。")
    }

    suspend fun complete(uri: Uri): Boolean {
        val request = pending ?: return false
        if (!uri.isHierarchical || uri.scheme != CALLBACK_SCHEME || uri.authority != null ||
            uri.path != "/authorize/callback" || uri.getQueryParameter("state") != request.state) {
            Diagnostics.record("discord.oauth.callback_rejected")
            return false
        }
        pending = null
        expiration?.cancel()
        Diagnostics.record("discord.oauth.callback_received")
        if (SystemClock.elapsedRealtime() >= request.expiresAt) {
            authorizationExpired()
            return true
        }
        val error = uri.getQueryParameter("error")
        val code = uri.getQueryParameter("code")
        if (error != null || code.isNullOrBlank()) {
            val (reason, message) = when (error) {
                "access_denied" -> "access_denied" to "Discord 拒绝了授权（access_denied）。"
                "invalid_scope" -> "invalid_scope" to "Discord 不接受这项状态权限（invalid_scope）。"
                "unauthorized_client" -> "unauthorized_client" to "Discord 不允许此应用申请这项授权（unauthorized_client）。"
                "invalid_request" -> "invalid_request" to "Discord 认为授权请求格式有误（invalid_request）。"
                "server_error", "temporarily_unavailable" -> "provider_unavailable" to "Discord 授权服务暂时不可用。"
                null -> "missing_code" to "Discord 已返回，但回跳链接没有授权码。"
                else -> "provider_error" to "Discord 返回了授权错误。"
            }
            Diagnostics.record("discord.oauth.$reason")
            val phase = if (error == "invalid_scope" || error == "unauthorized_client") Phase.SETUP_REQUIRED else Phase.FINISHED
            mutableStatus.value = Status(phase, message)
            return true
        }
        mutableStatus.value = Status(Phase.VERIFYING, "正在确认 Discord 授权…")
        try {
            val granted = withContext(Dispatchers.IO) {
                val body = FormBody.Builder().add("grant_type", "authorization_code")
                    .add("client_id", APPLICATION_ID).add("redirect_uri", CALLBACK)
                    .add("code", code).add("code_verifier", request.verifier).build()
                val exchange = Request.Builder().url("https://discord.com/api/v10/oauth2/token").post(body).build()
                http.newCall(exchange).awaitResponse().use { response ->
                    if (!response.isSuccessful) {
                        Diagnostics.record("discord.oauth.http_${response.code}")
                        return@withContext null
                    }
                    val raw = checkNotNull(response.body).byteStream().readLimited(64_000).toString(Charsets.UTF_8)
                    val result = JSONObject(raw)
                    result.optString("access_token").isNotBlank() &&
                        PRESENCE_SCOPE in result.optString("scope").split(' ')
                }
            }
            finish(when (granted) {
                true -> "Discord 状态权限已验证。手机独立发布尚未启用。"
                false -> "授权已返回，Discord 未授予状态发布权限。"
                null -> "Discord 拒绝换取授权，请检查公共客户端和回调设置。"
            })
            if (granted != null) Diagnostics.record(if (granted) "discord.oauth.granted" else "discord.oauth.scope_missing")
        } catch (error: CancellationException) {
            finish("授权验证已中断，请重新登录。")
            throw error
        } catch (error: Exception) {
            Diagnostics.record("discord.oauth.exchange_failed", error)
            finish("无法完成 Discord 授权，请检查网络后重试。")
        }
        return true
    }

    private fun finish(message: String) {
        mutableStatus.value = Status(Phase.FINISHED, message)
    }

    private fun authorizationExpired() {
        Diagnostics.record("discord.oauth.expired")
        finish("授权已过期，请重新登录。")
    }

    private fun randomValue() = encode(ByteArray(32).also(random::nextBytes))
    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    companion object {
        private const val APPLICATION_ID = "1564484730005626991"
        const val CALLBACK_SCHEME = "discord-$APPLICATION_ID"
        private const val CALLBACK = "$CALLBACK_SCHEME:/authorize/callback"
        private const val PRESENCE_SCOPE = "sdk.social_layer_presence"
        private const val AUTHORIZATION_TIMEOUT_MS = 180_000L
    }
}

class DiscordAuthorizationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val callback = intent.data
        if (callback == null) { finish(); return }
        val desk = application as app.ytmdesk.android.DeskApplication
        lifecycleScope.launch {
            try {
                if (desk.discordAuthorization.complete(callback)) {
                    startActivity(Intent(this@DiscordAuthorizationActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            } finally {
                finish()
            }
        }
    }
}
