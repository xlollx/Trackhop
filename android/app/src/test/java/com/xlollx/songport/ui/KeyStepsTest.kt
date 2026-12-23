package com.xlollx.songport.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The way to a key, a screen at a time: the order of the screens, and what is found again of one begun. */
class KeyStepsTest {
    private val now = 1_800_000_000_000L
    private val day = 24L * 3600 * 1000
    private fun step(n: Int) = KeyPlace(KeyStage.STEP, n)
    private fun progress(service: String = "spotify", place: String = "step:3", at: Long = now, hidden: Boolean = false) =
        KeyProgress(service, place, clientId = "abc", secret = "", at = at, hidden = hidden)

    @Test fun theStepsAreForMakingAKeyNotForChangingOne() {
        for (s in listOf("spotify", "youtube", "tidal")) {
            assertTrue(s, KeySteps.apply(s, ownKey = false))
            assertFalse(s, KeySteps.apply(s, ownKey = true))
        }
        for (s in listOf("apple", "deezer", "jamendo", "lastfm", "kkbox")) assertFalse(s, KeySteps.apply(s, ownKey = false))
    }

    @Test fun spotifyAsksForPremiumFirstTheOthersBeginAtStepOne() {
        assertEquals(KeyPlace(KeyStage.QUESTION), KeySteps.first("spotify"))
        assertEquals(step(1), KeySteps.first("youtube"))
        assertEquals(step(1), KeySteps.first("tidal"))
    }

    @Test fun backGoesOneScreenAtATimeAndThenLeaves() {
        assertEquals(step(4), KeySteps.back("spotify", step(5)))
        assertEquals(KeyPlace(KeyStage.QUESTION), KeySteps.back("spotify", step(1)))
        assertEquals(KeyPlace(KeyStage.NO_PREMIUM), KeySteps.back("spotify", KeyPlace(KeyStage.SHARED)))
        assertEquals(KeyPlace(KeyStage.QUESTION), KeySteps.back("spotify", KeyPlace(KeyStage.NO_PREMIUM)))
        assertNull(KeySteps.back("spotify", KeyPlace(KeyStage.QUESTION)))
        assertNull(KeySteps.back("youtube", step(1)))
        assertNull(KeySteps.back("tidal", step(1)))
    }

    private val spotifyId = "0123456789abcdef0123456789ABCDEF"
    private val googleId = "123456789012-a1b2c3d4.apps.googleusercontent.com"

    @Test fun anIdIsTakenAsItIsOrOutOfWhatItWasCopiedWith() {
        for (text in listOf(spotifyId, "  $spotifyId\n", "Client ID: $spotifyId", "client_id=$spotifyId", "https://developer.spotify.com/dashboard/$spotifyId", "https://developer.spotify.com/dashboard/$spotifyId/settings?x=1"))
            assertEquals(text, spotifyId, KeyId.of("spotify", text))
        for (text in listOf(googleId, "$googleId ", "Client ID $googleId", "https://console.cloud.google.com/auth/clients/$googleId?project=mine", """{"client_id":"$googleId", "client_secret":"GOCSPX-abc"}"""))
            assertEquals(text, googleId, KeyId.of("youtube", text))
        assertEquals("another form is Google's to judge", "123-abc.apps.example", KeyId.of("youtube", "123-abc.apps.example"))
        assertEquals("AbC-12_x", KeyId.of("tidal", " AbC-12_x "))
        assertEquals("nothing is known of a TIDAL id's form", "GOCSPX-abc", KeyId.of("tidal", "GOCSPX-abc"))
    }

    @Test fun whatCannotBeAnIdIsRefused() {
        val other = spotifyId.reversed()
        for (text in listOf("", " ", "abc123", spotifyId.dropLast(1), spotifyId + "0", spotifyId.replace('a', 'g'), spotifyId.chunked(16).joinToString(" "),
            "$spotifyId $other", "Client secret: $spotifyId", "https://developer.spotify.com/dashboard", "me@example.com"))
            assertNull(text, KeyId.of("spotify", text))
        for (text in listOf("GOCSPX-abc", " GOCSPX-abc ", "Client secret GOCSPX-abc", "123 456", "https://console.cloud.google.com/auth/clients", "$googleId 9$googleId"))
            assertNull(text, KeyId.of("youtube", text))
        for (text in listOf("ab cd", "ab\u00a0cd", "https://developer.tidal.com/dashboard/abc")) assertNull(text, KeyId.of("tidal", text))
    }

    @Test fun onlyGooglesSecretIsKnownForWhatItIs() {
        assertTrue(KeyId.isSecret("youtube", " GOCSPX-abc"))
        assertFalse(KeyId.isSecret("youtube", googleId))
        assertFalse(KeyId.isSecret("spotify", "GOCSPX-abc"))
        assertFalse(KeyId.isSecret("tidal", "GOCSPX-abc"))
    }

    @Test fun nextStopsAtTheLastStep() {
        assertEquals(step(2), KeySteps.next(step(1)))
        assertEquals(step(5), KeySteps.next(step(5)))
    }

    @Test fun everyScreenIsFoundAgainByItsName() {
        for (p in (1..KeySteps.COUNT).map(::step) + listOf(KeyStage.QUESTION, KeyStage.NO_PREMIUM, KeyStage.SHARED).map { KeyPlace(it) }) assertEquals(p, KeyPlace.of(p.key))
        for (wrong in listOf(null, "", "step", "step:", "step:0", "step:-2", "step:x", "elsewhere")) assertNull(wrong, KeyPlace.of(wrong))
    }

    @Test fun whatWasTypedAndTheStepComeBack() {
        val p = KeyProgress("youtube", "step:5", clientId = "123-abc.apps.example", secret = "typed \"half\"", at = now - day)
        assertEquals(p, KeySteps.decode(KeySteps.encode(p), now))
    }

    @Test fun aWrongOrOldStateStartsAgain() {
        for (bad in listOf(null, "", "{", "[]", "null", "42", "{\"service\":\"spotify\"}", "{\"service\":7,\"place\":{}}")) assertNull(bad, KeySteps.decode(bad, now))
        assertNull("a service without steps", KeySteps.decode(KeySteps.encode(progress(service = "deezer")), now))
        assertNull("a screen that is not there", KeySteps.decode(KeySteps.encode(progress(place = "step:0")), now))
        assertNull("the question is Spotify's", KeySteps.decode(KeySteps.encode(progress(service = "tidal", place = "shared")), now))
        assertNull("months ago", KeySteps.decode(KeySteps.encode(progress(at = now - 91 * day)), now))
        assertEquals("a week ago", "step:3", KeySteps.decode(KeySteps.encode(progress(at = now - 7 * day)), now)?.place)
    }

    @Test fun anotherVersionsStateIsReadAsFarAsItGoes() {
        assertEquals("a step past the last is the last", "step:5", KeySteps.decode(KeySteps.encode(progress(place = "step:9")), now)?.place)
        assertEquals("fields it does not know are left out", "step:2", KeySteps.decode("""{"service":"spotify","place":"step:2","at":$now,"later":true}""", now)?.place)
    }

    @Test fun theSyncsTabContinuesTheLastOneTouchedStillWithoutAKey() {
        val spotify = progress(at = now - day)
        val tidal = progress(service = "tidal", place = "step:1", at = now)
        assertEquals("tidal", KeySteps.toContinue(listOf(spotify, tidal)) { false }?.service)
        assertEquals("a key saved since", "spotify", KeySteps.toContinue(listOf(spotify, tidal)) { it == "tidal" }?.service)
        assertNull("put away", KeySteps.toContinue(listOf(progress(hidden = true))) { false })
        assertNull("only the question was seen", KeySteps.toContinue(listOf(progress(place = "question"))) { false })
        assertEquals("waiting for someone else's key", "shared", KeySteps.toContinue(listOf(progress(place = "shared"))) { false }?.place)
        assertNull(KeySteps.toContinue(emptyList()) { false })
    }

    /** Five titles, five texts, in every language; the button the texts name is the one on the screen. */
    @Test fun everyLanguageHasItsFiveStepsAndTheButtonTheyName() {
        val files = File("src/main/res").listFiles()!!.map { File(it, "strings.xml") }.filter { it.exists() }
        assertEquals(12, files.size)
        for (f in files) {
            val text = f.readText()
            fun array(name: String) = Regex("""<string-array name="$name">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL).find(text)!!.groupValues[1].split("</item>").size - 1
            fun string(name: String) = Regex("""<string name="$name">(.*?)</string>""").find(text)!!.groupValues[1]
            for (a in listOf("key_titles_spotify", "key_bodies_spotify", "key_titles_youtube", "key_bodies_youtube", "key_titles_tidal", "setup_steps_tidal")) assertEquals("${f.path} $a", KeySteps.COUNT, array(a))
            assertTrue(f.path, string("key_here_again").contains(string("key_next")))
        }
    }
}
