package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import com.xlollx.songport.sync.ServerLocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What this device or server keeps never gets into a report, wherever a line repeats it. */
class PrivateDataTest {
    private val env = ContractEnv()

    private fun clean(s: String) = PrivateData.of(env).clean(s)

    @Test fun serversKeysAndAccountsAreHiddenWhereverTheyAppear() {
        env.tokens.set("jellyfin", Tokens("jellytoken12345", userId = "0f1e2d3c4b5a", userName = "Giulia Bianchi", extra = mapOf("url" to "http://nasgiulia:8096", "url2" to "https://jf.bianchi.example.org/jf",
            "headers" to "CF-Access-Client-Secret: cf-secret-1")))
        env.tokens.set("lastfm", Tokens("lastfmsessionk3y", userName = "giulia84@example.org", extra = mapOf("webCookies" to "sessionid=.eJw9abcdef1; other=zz99yy88", "webUserAgent" to "Mozilla/5.0 (Linux; Android 15) Chrome/140.0.0.0")))
        env.tokens.set("lidarr", Tokens("lidarrkey9876", extra = mapOf("url" to "http://lidarr.bianchi.example.org:8686", "root" to "/music")))
        env.tokens.set("__ai__", Tokens("aikey-555-xyz", extra = mapOf("vendor" to "OPENAI", "model" to "llama3.1:8b-instruct", "baseUrl" to "http://ollamabox:11434")))
        ServerLocks.save(env, ServerLocks.Config("https://trackhop.bianchi.example.org", "th_serverapitoken"))
        Notify.put(env, Notify.Channel("n1", Notify.Kind.NTFY, "Telefono di Paolo", true, setOf(Notify.Event.FAILED), mapOf("server" to "https://push.paolo.example.org", "topic" to "casa-bianchi", "token" to "tk_1")))
        Notify.put(env, Notify.Channel("t1", Notify.Kind.TELEGRAM, "Chat", true, setOf(Notify.Event.FAILED), mapOf("token" to "1:BOTSECRET", "chat" to "777888999")))
        val out = clean(
            """
            jellytoken12345 0f1e2d3c4b5a Giulia Bianchi's nasgiulia: http://nasgiulia:8096/x JF.bianchi.example.org cf-secret-1
            lastfmsessionk3y giulia84 said .eJw9abcdef1 and zz99yy88
            lidarrkey9876 at lidarr.bianchi.example.org:8686, aikey-555-xyz at ollamabox:11434
            trackhop.bianchi.example.org th_serverapitoken; to Telefono di Paolo at push.paolo.example.org casa-bianchi, 1:BOTSECRET 777888999
            """.trimIndent(),
        )
        for (p in listOf("jellytoken", "0f1e2d3c", "iulia", "ianchi", "cf-secret", "lastfmsession", "eJw9", "zz99", "lidarrkey", "aikey", "ollamabox", "serverapi", "aolo", "casa-", "BOTSECRET", "7778"))
            assertFalse("$p in:\n$out", p in out)
    }

    /** The words of the log, the versions and the services' names stay though an account has them too. */
    @Test fun whatIsKeptDoesNotSpoilTheLog() {
        env.tokens.set("spotify", Tokens("token", userName = "Spotify", extra = mapOf("webUserAgent" to "Mozilla/5.0 (X11; Linux x86_64)", "v" to "1.16.1")))
        env.tokens.set("lidarr", Tokens("", extra = mapOf("url" to "http://lidarr:8686", "quality" to "Lossless", "metadata" to "Standard", "root" to "/music", "auto" to "true")))
        env.tokens.set("__ai__", Tokens("anonymous", extra = mapOf("vendor" to "OPENAI", "model" to "llama3.1:8b-instruct", "baseUrl" to "https://api.openai.com/v1")))
        val line = "[spotify] Spotify: token refused, anonymous, Linux x86_64, 1.16.1 Lossless Standard llama3.1:8b-instruct; lidarr said true at https://api.openai.com/v1/models"
        assertEquals(line, clean(line))
    }

    @Test fun aSharedPlaylistsServerChannelAndMembersAreHidden() {
        val key = SharedTransports.newGroupKey()
        env.tokens.set(SharedGroups.tokenKey("g1"), Tokens("privatekeyofg1", extra = mapOf(SharedTransports.GROUP_KEY to key)))
        env.store.update { it.copy(groups = listOf(SharedGroup("g1", "Party", "c", "m", "https://ntfy.rossi.example.org", "ntfy.rossi.example.org", "Marta R.", transport = Invite.NTFY))) }
        val topic = com.xlollx.songport.shared.NtfyKey(com.xlollx.songport.shared.B64.decode(key)!!).topic
        val out = clean("Party: ntfy.rossi.example.org/$topic answered 429 to Marta R., key $key, privatekeyofg1")
        for (p in listOf("rossi", topic, "Marta", key, "privatekeyofg1")) assertFalse(out, p in out)
        assertTrue(out, "Party: " in out && "429" in out)
    }

    @Test fun aVaultThatCannotBeReadStillGivesAReport() {
        assertEquals("[x] ok", clean("[x] ok"))
    }
}
