package eu.kanade.tachiyomi.network

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val jsonMime = "application/json; charset=utf-8".toMediaType()

@Deprecated("Use suspend APIs instead")
fun Call.asObservable(): Observable<Response> = Observable.unsafeCreate<Response> { subscriber ->
    val call = clone()
    val started = AtomicBoolean(false)

    fun execute() {
        if (!started.compareAndSet(false, true)) return
        try {
            val response = call.execute()
            if (!subscriber.isUnsubscribed) {
                subscriber.onNext(response)
                subscriber.onCompleted()
            }
        } catch (e: Exception) {
            if (!subscriber.isUnsubscribed) subscriber.onError(e)
        }
    }

    subscriber.add(object : rx.Subscription {
        override fun unsubscribe() {
            call.cancel()
        }

        override fun isUnsubscribed(): Boolean = call.isCanceled()
    })
    subscriber.setProducer(rx.Producer { n -> if (n > 0L) execute() })
}

@Deprecated("Use suspend APIs instead")
fun Call.asObservableSuccess(): Observable<Response> =
    asObservable().doOnNext { response ->
        if (!response.isSuccessful) {
            response.close()
            throw HttpException(response.code)
        }
    }

private suspend fun Call.awaitInternal(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation {
        runCatching { cancel() }
    }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isCancelled) return
            continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, value, _ -> value.close() }
        }
    })
}

suspend fun Call.await(): Response = awaitInternal()

suspend fun Call.awaitSuccess(): Response {
    val response = awaitInternal()
    if (!response.isSuccessful) {
        response.close()
        throw HttpException(response.code)
    }
    return response
}

fun OkHttpClient.newCachelessCallWithProgress(
    request: Request,
    listener: ProgressListener,
    existingSize: Long = 0L,
): Call = newBuilder().cache(null).build().newCall(request)

/**
 * 等待 RxJava 1.x Observable 发出单个值，供 suspend API 默认实现使用。
 */
suspend fun <T> Observable<T>.awaitSingle(): T = suspendCancellableCoroutine { continuation ->
    val subscription = subscribe(object : rx.Subscriber<T>() {
        override fun onNext(value: T) {
            if (continuation.isActive) continuation.resume(value)
        }

        override fun onError(e: Throwable) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onCompleted() = Unit
    })
    continuation.invokeOnCancellation { runCatching { subscription.unsubscribe() } }
}
