package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The MusicBrainz recording id in the files Trackhop writes, and in those of others that it reads. */
class MbidFilesTest {
    private val id = "0f3a1c2e-1111-4222-8333-444455556666"
    private fun song(title: String, vararg mbids: String, unsure: Boolean = false) = CsvCodec.withStableId(Track(id = "", title = title, artists = listOf("Nora Vale"), mbids = mbids.toList(), mbidUnsure = unsure))

    @Test fun ourCsvGoesThereAndBack() {
        val csv = CsvCodec.encode(listOf(song("Tide", id, "99999999-1111-4222-8333-444455556666"), song("Lamp")))
        assertEquals("title,artist,album,duration_ms,isrc,recording_mbid", csv.lines()[0])
        assertEquals("Tide,Nora Vale,,,,$id", csv.lines()[1])
        assertEquals(listOf(listOf(id), emptyList()), CsvCodec.parse(csv).map { it.mbids })
        // The song is the same song: its id, by which syncs know it, does not change.
        assertEquals(song("Tide").id, CsvCodec.parse(csv)[0].id)
    }

    @Test fun aFileWithoutOneStaysByteForByteAsItWas() {
        assertEquals("title,artist,album,duration_ms,isrc\r\nLamp,Nora Vale,,,\r\n", CsvCodec.encode(listOf(song("Lamp"))))
        // Perhaps a release's track, not a recording: not written as one.
        assertEquals("title,artist,album,duration_ms,isrc\r\nLamp,Nora Vale,,,\r\n", CsvCodec.encode(listOf(song("Lamp", id, unsure = true))))
        assertFalse("musicbrainz" in PlaylistFiles.toJspf("P", listOf(song("Lamp", id, unsure = true), song("Tide"))))
        assertFalse("identifier" in PlaylistFiles.toXspf("P", listOf(song("Lamp"))))
    }

    @Test fun theColumnsOfOtherToolsAreRead() {
        for (name in listOf("recording_mbid", "mb_trackid", "musicbrainz_trackid", "MusicBrainz Recording Id")) {
            assertEquals(name, listOf(id), CsvCodec.parse("title,artist,$name\nTide,Nora Vale,${id.uppercase()}\n")[0].mbids)
            assertEquals(name, listOf(id), PlaylistFiles.parseJson("""[{"title":"Tide","artist":"Nora Vale","$name":"$id"}]""")[0].mbids)
        }
        // Not an id, or one of something else: left out, the song stays.
        assertEquals(listOf(emptyList<String>()), CsvCodec.parse("title,artist,recording_mbid\nTide,Nora Vale,12\n").map { it.mbids })
        assertEquals(emptyList<String>(), CsvCodec.parse("title,artist,artist_mbid,release_mbid\nTide,Nora Vale,$id,$id\n")[0].mbids)
    }

    @Test fun jspfAndXspfNameTheRecordingAsListenBrainzDoes() {
        val url = "https://musicbrainz.org/recording/$id"
        val songs = listOf(song("Tide", id).copy(isrc = "ITABC2600001"), song("Lamp"))
        // The song's page is that address already when the list comes from ListenBrainz: once.
        val jspf = PlaylistFiles.toJspf("P", songs) { url.takeIf { _ -> it.title == "Tide" } }
        assertEquals(1, Regex(Regex.escape(url)).findAll(jspf).count())
        assertEquals(listOf(listOf(id), emptyList()), PlaylistFiles.parseJson(jspf).map { it.mbids })
        val xspf = PlaylistFiles.toXspf("P", songs) { url.takeIf { _ -> it.title == "Tide" } }
        assertEquals(1, Regex(Regex.escape(url)).findAll(xspf).count())
        PlaylistFiles.parseXspf(xspf).let { t -> assertEquals(listOf(listOf(id), emptyList()), t.map { it.mbids }); assertEquals("ITABC2600001", t[0].isrc) }
        assertTrue(PlaylistFiles.parseXspf(xspf.replace("/recording/", "/release/"))[0].mbids.isEmpty())
    }
}
