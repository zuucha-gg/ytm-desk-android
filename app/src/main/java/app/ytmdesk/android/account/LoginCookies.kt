package app.ytmdesk.android.account

private val sessionCookieNames = setOf("SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID")

internal fun hasSupportedLoginCookie(header: String): Boolean = header.split(';').any { entry ->
    val (name, value) = entry.trim().split('=', limit = 2).let { it.first() to it.getOrElse(1) { "" } }
    name in sessionCookieNames && value.isNotBlank()
}
