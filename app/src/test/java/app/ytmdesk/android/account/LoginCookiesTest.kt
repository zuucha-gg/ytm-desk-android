package app.ytmdesk.android.account

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginCookiesTest {
    @Test fun recognizesTheSessionVariantsSupportedByTheYouTubeClient() {
        for (name in listOf("SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID")) {
            assertTrue(hasSupportedLoginCookie("PREF=lang; $name=session-test"))
        }
    }

    @Test fun ignoresPreferencesEmptyValuesAndLookalikes() {
        assertFalse(hasSupportedLoginCookie("PREF=lang; SAPISID= ; __Secure-1PAPISID; OTHER=SAPISID=pretend"))
    }
}
