package app.ytmdesk.android.catalog

import com.metrolist.innertubex.InnerTubeHttpException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HomeFallbackTest {
    private val empty = CatalogPage(emptyList(), emptyList(), null)
    private val badRequest = InnerTubeHttpException("browse", HttpStatusCode.BadRequest)

    @Test fun guestHomeRetriesOnceAfterRenewingItsVisitor() = runBlocking {
        var calls = 0
        val result = recoverGuestHome(
            home = { if (++calls == 1) throw badRequest else empty },
            renew = { true },
            explore = { error("Explore should not be called") },
        )
        assertEquals(2, calls)
        assertFalse(result.homeFromExplore)
    }

    @Test fun repeatedGuestRejectionCanShowExploreWithoutReusingItsPageToken() = runBlocking {
        var calls = 0
        val track = Track("abcdefghijk", "Song", "Artist")
        val result = recoverGuestHome(
            home = { calls++; throw badRequest },
            renew = { true },
            explore = { empty.copy(tracks = listOf(track), continuation = "explore-token") },
        )
        assertEquals(2, calls)
        assertEquals(listOf(track), result.tracks)
        assertTrue(result.homeFromExplore)
        assertNull(result.continuation)
    }

    @Test fun unrelatedGuestErrorsArePropagatedWithoutRefreshing() = runBlocking {
        val limited = InnerTubeHttpException("browse", HttpStatusCode.TooManyRequests)
        val outcome = runCatching {
            recoverGuestHome(home = { throw limited }, renew = { error("Unexpected refresh") },
                explore = { error("Unexpected fallback") })
        }
        assertSame(limited, outcome.exceptionOrNull())
    }

    @Test fun signedInHomeCanFallBackToGuestAfterRejection() = runBlocking {
        val requests = mutableListOf<Boolean>()
        val page = loadHomeWithGuestFallback(signedIn = true, continuation = null) { login ->
            requests.add(login)
            if (login) throw InnerTubeHttpException("browse", HttpStatusCode.Forbidden)
            empty
        }
        assertEquals(listOf(true, false), requests)
        assertTrue(page.guestFallback)
    }

    @Test fun guestErrorsAndRateLimitsDoNotTriggerExtraRequests() = runBlocking {
        for ((signedIn, status) in listOf(false to HttpStatusCode.Forbidden, true to HttpStatusCode.TooManyRequests)) {
            var requests = 0
            val rejection = InnerTubeHttpException("browse", status)
            val outcome = runCatching {
                loadHomeWithGuestFallback(signedIn = signedIn, continuation = null) {
                    requests++
                    throw rejection
                }
            }
            assertSame(rejection, outcome.exceptionOrNull())
            assertEquals(1, requests)
        }
    }

    @Test fun authenticatedContinuationIsNotReusedAsGuest() = runBlocking {
        val rejection = InnerTubeHttpException("browse", HttpStatusCode.Unauthorized)
        val requests = mutableListOf<Boolean>()
        val outcome = runCatching {
            loadHomeWithGuestFallback(signedIn = true, continuation = "signed-token") { login ->
                requests.add(login)
                throw rejection
            }
        }
        assertSame(rejection, outcome.exceptionOrNull())
        assertEquals(listOf(true), requests)
    }
}
