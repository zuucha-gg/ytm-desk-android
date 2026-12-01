package app.ytmdesk.android.core

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException

internal suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { waiting.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) {
            waiting.resume(response) { _, value, _ -> value.close() }
        }
    })
}
