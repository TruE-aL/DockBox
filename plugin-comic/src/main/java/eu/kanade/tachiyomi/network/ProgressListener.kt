package eu.kanade.tachiyomi.network

/** 进度监听，与 Mihon 包名/签名一致。 */
fun interface ProgressListener {
    fun update(bytesRead: Long, contentLength: Long, done: Boolean)
}
