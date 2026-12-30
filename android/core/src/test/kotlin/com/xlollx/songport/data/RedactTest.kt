package com.xlollx.songport.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactTest {
    @Test fun tokensCookiesAndPasswordsAreHidden() {
        val log = """
            [subsonic] GET https://music.example.org/rest/ping?u=lorenzo&t=4f3a9c&s=salt12&v=1.16.1&c=Trackhop -> 200
            [plex] GET http://192.168.1.20:32400/playlists?X-Plex-Token=abcDEF123456 -> 401
            Authorization: Bearer BQ-very-long-access-token-0123456789
            {"AccessToken":"tok-0123456789abcdef","User":{"Id":"u1"},"password":"hunter22"}
            cookie: sp_dc=AQB-secret-cookie; sp_t=device-1; arl=deadbeefcafe
            signed in as someone@example.com, jwt ey${""}JhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.sflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c
        """.trimIndent()
        val out = Redact.text(log, servers = listOf("https://music.example.org"))
        for (secret in listOf("4f3a9c", "salt12", "lorenzo", "abcDEF123456", "BQ-very-long-access-token", "tok-0123456789abcdef",
                "hunter22", "AQB-secret-cookie", "deadbeefcafe", "someone@example.com", "eyJhbGciOiJIUzI1NiJ9", "music.example.org", "192.168.1.20")) {
            assertFalse("$secret still in:\n$out", out.contains(secret))
        }
        assertTrue(out, out.contains("/rest/ping"))
        assertTrue(out, out.contains("-> 401"))
        assertTrue(out, out.contains("v=1.16.1"))
    }

    @Test fun audiomacksSignedRequestsAndSessionAreHidden() {
        // OAuth 1.0a: the token and the signature are in the address, the token's secret in the sign-in's answer and the cookies.
        val log = """
            [audiomack] GET https://api.audiomack.com/v1/user/playlists/page/1?limit=50&oauth_consumer_key=web-k&oauth_nonce=nnnn&oauth_signature=Zm9vYmFyYmF6cXV4&oauth_signature_method=HMAC-SHA1&oauth_timestamp=1&oauth_token=tokenvalue123&oauth_version=1.0 -> 200
            POST /v1/access_token {"oauth_token":"tokenvalue123","oauth_token_secret":"secretvalue456","oauth_token_expiration":31536000,"user":{"url_slug":"someone"}}
            POST /v1/access_token g_access_token=googlevalue789&g_token=googlevalue000
            cookie: otoken=cookietoken111; osecret=cookiesecret222; theme=dark
            oauth_token_secret=querysecret333
        """.trimIndent()
        val out = Redact.text(log)
        for (secret in listOf("tokenvalue123", "secretvalue456", "Zm9vYmFyYmF6cXV4", "googlevalue789", "googlevalue000", "cookietoken111", "cookiesecret222", "querysecret333", "web-k")) {
            assertFalse("$secret still in:\n$out", out.contains(secret))
        }
        // A Cookie line goes whole (review 04/12, point 7): a cookie not in the list is no longer left in it.
        assertTrue(out, out.contains("/v1/user/playlists/page/1") && out.contains("-> 200") && out.contains("cookie: [hidden]") && out.contains("limit=50"))
    }

    @Test fun netEasesSessionIsHidden() {
        val session = "a1B2c3".repeat(20)
        val out = Redact.text("[netease] pasted MUSIC_U=$session; __csrf=tokenvalue123; x=y\nPOST https://music.163.com/weapi/user/playlist?csrf_token=tokenvalue123 -> 200")
        for (secret in listOf(session, "tokenvalue123")) assertFalse("$secret still in:\n$out", out.contains(secret))
        assertTrue(out, out.contains("/weapi/user/playlist") && out.contains("-> 200"))
    }

    @Test fun trackhopsOwnKeysAreHiddenWhereverTheyAre() {
        // Built at run time: nothing shaped like a real secret in the sources.
        val groupKey = "thg_" + "Ab3_-".repeat(8) + "xyz"
        val apiToken = "th_" + "k9".repeat(16)
        val log = "[shared] invite https://trackhop.org/join#g=0123456789abcdef&t=server&s=https%3A%2F%2Fnas&x=$groupKey · token $apiToken · key=$groupKey"
        val out = Redact.text(log)
        assertFalse(out, groupKey.drop(4) in out)
        assertFalse(out, apiToken.drop(3) in out)
        assertTrue(out, "g=0123456789abcdef" in out)
        assertEquals("[shared] the_quick_brown_fox", Redact.text("[shared] the_quick_brown_fox"))
        // An ntfy access token, alone or in a header.
        val ntfy = "tk_" + "a7".repeat(14) + "q"
        val sent = Redact.text("[shared] ntfy token $ntfy, Authorization: Bearer $ntfy")
        assertFalse(sent, ntfy.drop(3) in sent)
    }

    /** Security review 04/12, point 7: an OAuth header and every pair of a Cookie line. */
    @Test fun anOauthHeaderAndAWholeCookieLineAreHidden() {
        val log = """
            [soundcloud] GET /me -> 401, sent Authorization: OAuth 2-123456-7890123-AbCdEfGhIj
            retry with OAuth 2-654321-0987654-ZyXwVuTsRq
            Cookie: theme=dark; my_unlisted_session=s3cr3tvalue42
            Set-Cookie: other_unlisted=abcdef0123456789; Path=/; HttpOnly
            {"cookie":"q1w2e3r4t5"} and OAuth flow started
        """.trimIndent()
        val out = Redact.text(log)
        for (secret in listOf("AbCdEfGhIj", "ZyXwVuTsRq", "s3cr3tvalue42", "abcdef0123456789", "q1w2e3r4t5")) {
            assertFalse("$secret still in:\n$out", out.contains(secret))
        }
        assertTrue(out, out.contains("[soundcloud] GET /me -> 401"))
        assertEquals("GET /v1/me Authorization: [hidden] -> 401", Redact.text("GET /v1/me Authorization: Bearer abc def ghi -> 401"))
        assertTrue(out, out.contains("OAuth flow started"))
    }

    @Test fun anOrdinaryLogLineIsLeftAsItIs() {
        val line = "2026-11-06 10:34:59 [engine] Apple Music (web): 150 searches in 26s (173 ms each), 0 waits"
        assertEquals(line, Redact.text(line))
        val sync = "[sync] end Quirktronica: +143 -0 nf=7 src=150 dst=0"
        assertEquals(sync, Redact.text(sync))
        val plan = "[engine] Malayalam Trending: plan ready in 115s: source 199, not found 0, to review 1, removals held back 0"
        assertEquals(plan, Redact.text(plan))
    }

    @Test fun theUserNameInFolderPathsIsHidden() {
        val log = "[lyrics] /home/lorenzo/Music/a.flac · C:\\Users\\Anna\\AppData\\Trackhop · /Users/marco/Library/Trackhop · file:///C:/Users/luca/x"
        val out = Redact.text(log)
        for (name in listOf("lorenzo", "Anna", "marco", "luca")) assertFalse("$name still in:\n$out", out.contains(name))
        assertTrue(out, out.contains("/home/[user]/Music/a.flac") && out.contains("/Users/[user]/Library/Trackhop") && out.contains("AppData"))
        // A path outside a home folder stays as it is.
        assertEquals("[files] /data/csv/Road trip.csv", Redact.text("[files] /data/csv/Road trip.csv"))
    }

    /** What the person reads on a sync's card or in their own channel: which server failed stays readable, no secret does. */
    @Test fun anErrorForThePersonsOwnEyesKeepsWhichServerFailed() {
        for (line in listOf("Unable to resolve host \"music.example-casa.it\"", "user annarossi not found", "Road Trip.m3u could not be read", "playlist love.me is gone"))
            assertEquals(line, Redact.own(line))
        assertEquals("refused by [server]", Redact.own("refused by http://192.168.1.20:4533"))
        assertFalse("hunter2" in Redact.own("login failed: password=hunter2 for x"))
        assertFalse("anna@example.com" in Redact.own("no account anna@example.com"))
        assertEquals("cannot write /home/[user]/Music", Redact.own("cannot write /home/anna/Music"))
    }

    /** No line keeps a report waiting, however strange: cut between two words, with what was left out said. */
    @Test(timeout = 20_000) fun aVeryLongLineDoesNotHoldTheReport() {
        for (line in listOf("token" + " ".repeat(60_000) + "x", (1..6_000).joinToString(" ") { "/home/u$it/a" }, ("+" + "1".repeat(50) + " ").repeat(2_000), "basic " + " ".repeat(60_000))) {
            val out = Redact.text(line)
            assertTrue(out.length.toString(), out.length < 60_000 && "characters left out here" in out)
        }
        val secret = "a".repeat(3) + "9Zq".repeat(20)
        assertFalse("9Zq9Zq" in Redact.text("x ".repeat(3_990) + "token=" + secret + " y".repeat(3_000)))
    }
}
