package app.ytmdesk.android.core

import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

fun InputStream.readLimited(limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val block = ByteArray(8192)
    while (true) {
        val count = read(block, 0, minOf(block.size, limit - result.size() + 1))
        if (count < 0) return result.toByteArray()
        if (result.size() + count > limit) throw IOException("Input exceeds size limit")
        result.write(block, 0, count)
    }
}
