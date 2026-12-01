package app.ytmdesk.android.playback

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException

internal class MusicAdBlocked : IOException("Known music ad request blocked")

internal class MusicAdFilter(private val enabled: () -> Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (enabled() && isMusicAdRequest(request.url)) throw MusicAdBlocked()
        return chain.proceed(request)
    }
}

internal fun OkHttpClient.Builder.filterMusicAds(filter: MusicAdFilter): OkHttpClient.Builder =
    addInterceptor(filter).addNetworkInterceptor(filter)

private val adDomains = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com")

internal fun isMusicAdRequest(url: HttpUrl): Boolean {
    val host = url.host.trimEnd('.')
    fun onDomain(domain: String) = host == domain || host.endsWith(".$domain")
    if (adDomains.any(::onDomain)) return true
    val path = url.pathSegments
    if (onDomain("youtube.com"))
        return path.firstOrNull() == "pagead" || path.take(3) == listOf("api", "stats", "ads")
    return onDomain("googlevideo.com") && path == listOf("videoplayback") &&
        url.queryParameterValues("adformat").any { !it.isNullOrBlank() }
}
