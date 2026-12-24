package com.xlollx.songport.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** "Share" on a card: a full phone made it hand over half a picture, or closed the app. */
class CardsShareTest {
    private val dir = Files.createTempDirectory("cards").toFile()
    private val file = File(dir, "card.png")

    @Test fun aPictureThatCouldNotBeWrittenIsNotShared() {
        // Bitmap.compress says false when the disk is full: it does not throw.
        assertFalse(Cards.writeWhole(file) { it.write(ByteArray(10)); false })
        assertFalse(Cards.writeWhole(file) { it.write(ByteArray(10)); throw IOException("no space left") })
        assertFalse(Cards.writeWhole(File(dir, "gone/card.png")) { true })
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
    }

    @Test fun aWholePictureIsThereAndTakesTheOldOnesPlace() {
        file.writeText("the one before")
        assertTrue(Cards.writeWhole(file) { it.write("png".toByteArray()); true })
        assertEquals("png", file.readText())
        assertEquals(listOf("card.png"), dir.list().orEmpty().toList())
    }

    /** Pressing Share must not encode the picture on the main thread: a caller cannot, share suspends and moves it. */
    @Test fun thePictureIsWrittenOffTheMainThread() {
        val share = File("src/main/java/com/xlollx/songport/ui/Cards.kt").readText().substringAfter("fun share(ctx: Context, bmp").substringBefore("fun shareFile")
        assertTrue(share.indexOf("withContext(Dispatchers.IO)") in 0 until share.indexOf("compress("))
    }
}
