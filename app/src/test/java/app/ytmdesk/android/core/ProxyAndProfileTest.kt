package app.ytmdesk.android.core

import app.ytmdesk.android.catalog.CatalogParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Proxy
import java.net.URI

class ProxyAndProfileTest {
    @Test
    fun `proxy validator normalizes schemes and rejects invalid urls`() {
        assertEquals("", ProxyConfig.validate("   "))
        assertEquals("http://127.0.0.1:7890", ProxyConfig.validate("127.0.0.1:7890"))
        assertEquals("http://proxy.local:8080", ProxyConfig.validate("http://proxy.local"))
        assertEquals("socks5://127.0.0.1:1080", ProxyConfig.validate("socks5://127.0.0.1"))
        assertNull(ProxyConfig.validate("ftp://127.0.0.1:21"))
        assertNull(ProxyConfig.validate("http://"))
    }

    @Test
    fun `proxy selector bypasses loopback and routes public urls`() {
        ProxyConfig.currentProxyUrl = "http://127.0.0.1:7890"
        try {
            assertEquals(Proxy.NO_PROXY, ProxyConfig.resolveProxy(URI("http://127.0.0.1:38243/ws")))
            assertEquals(Proxy.NO_PROXY, ProxyConfig.resolveProxy(URI("http://192.168.1.25:38243/pair")))
            val remote = ProxyConfig.resolveProxy(URI("https://music.youtube.com/"))
            assertEquals(Proxy.Type.HTTP, remote.type())
        } finally {
            ProxyConfig.currentProxyUrl = ""
        }
    }

    @Test
    fun `account profile strips generic avatar menu placeholders`() {
        val placeholderJson = """
            {"activeAccountHeaderRenderer":{"accountName":{"runs":[{"text":"打开头像菜单"}]},"channelHandle":{"runs":[{"text":"@user"}]}}}
        """.trimIndent()
        val profile = CatalogParser.parseAccountProfile(placeholderJson)
        assertEquals("", profile.name)
        assertEquals("@user", profile.handle)

        val validJson = """
            {"activeAccountHeaderRenderer":{"accountName":{"runs":[{"text":"Alice"}]},"channelHandle":{"runs":[{"text":"@alice"}]}}}
        """.trimIndent()
        val valid = CatalogParser.parseAccountProfile(validJson)
        assertEquals("Alice", valid.name)
    }
}
