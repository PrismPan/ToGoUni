package com.togouni.core.data.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException

/**
 * Cancellation-safe replacement for Kotlin's [runCatching] inside `suspend` functions.
 * Always rethrows [CancellationException] so structured concurrency is never broken.
 */
inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
  Result.success(block())
} catch (e: CancellationException) {
  throw e
} catch (t: Throwable) {
  Result.failure(t)
}

/**
 * Suspends until this OkHttp [Call] completes and automatically cancels the underlying socket
 * request when the awaiting coroutine is cancelled. Safely closes any [Response] that races
 * with cancellation before dispatch.
 */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
  cont.invokeOnCancellation {
    runCatching { cancel() }
  }
  enqueue(
    object : Callback {
      override fun onResponse(call: Call, response: Response) {
        if (!cont.isActive) {
          response.close()
          return
        }
        cont.resume(response) { _, res, _ ->
          res.close()
        }
      }

      override fun onFailure(call: Call, e: IOException) {
        if (cont.isCancelled || call.isCanceled()) return
        cont.resumeWithException(e)
      }
    },
  )
}
