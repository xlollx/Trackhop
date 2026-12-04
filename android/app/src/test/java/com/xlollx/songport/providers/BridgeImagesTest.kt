package com.xlollx.songport.providers

import com.xlollx.songport.net.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The playlist picture the Bridge sends from 2.3 on (`image`), read by every Bridge connector's playlist rows. */
class BridgeImagesTest {
    @Test fun aNewBridgesPictureIsRead() {
        assertEquals("https://i.scdn.co/image/abc", BridgeImages.of(parseJson("""{"id":"1","name":"A","count":3,"owned":true,"description":"","image":"https://i.scdn.co/image/abc"}""")))
    }

    @Test fun anOlderBridgeSendsNoneAndNothingButHttpsIsTaken() {
        assertNull(BridgeImages.of(parseJson("""{"id":"1","name":"A","count":3}""")))
        assertNull(BridgeImages.of(parseJson("""{"id":"1","name":"A","image":null}""")))
        assertNull(BridgeImages.of(parseJson("""{"id":"1","name":"A","image":"http://plain.example/x.jpg"}""")))
        assertNull(BridgeImages.of(parseJson("""{"id":"1","name":"A","image":"javascript:x"}""")))
    }
}
