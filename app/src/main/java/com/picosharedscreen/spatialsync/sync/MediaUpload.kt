package com.picosharedscreen.spatialsync.sync

import java.io.File
import java.io.InputStream

/** Only a complete, closed cache file can be registered or queued for playback. */
internal fun saveMediaUpload(input: InputStream, dest: File, length: Long): Boolean {
    require(length > 0)
    var complete = false
    try {
        dest.outputStream().use { output ->
            val buffer = ByteArray(128 * 1024)
            var remaining = length
            while (remaining > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n <= 0) return false
                output.write(buffer, 0, n)
                remaining -= n
            }
        }
        complete = true
        return true
    } finally {
        if (!complete) dest.delete()
    }
}
