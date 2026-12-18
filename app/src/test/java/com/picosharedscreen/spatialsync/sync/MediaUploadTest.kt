package com.picosharedscreen.spatialsync.sync

import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaUploadTest {
    @get:Rule val temp = TemporaryFolder()
    private val file get() = File(temp.root, "sample.mp4")

    @Test fun deletesIncompleteFileOnEofOrException() {
        assertFalse(saveMediaUpload("partial".byteInputStream(), file, 1024))
        assertFalse(file.exists())
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("connection lost")
        }
        assertThrows(IOException::class.java) { saveMediaUpload(broken, file, 1024) }
        assertFalse(file.exists())
    }

    @Test fun readsExactlyTheDeclaredBody() {
        val input = "contentMORE".byteInputStream()
        assertTrue(saveMediaUpload(input, file, 7))
        assertEquals("content", file.readText())
        assertEquals(4, input.available())
    }
}
