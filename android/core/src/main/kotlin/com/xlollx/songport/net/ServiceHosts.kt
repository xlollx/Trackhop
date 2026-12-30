package com.xlollx.songport.net

/**
 * The hosts Trackhop itself talks to or reads links of: the services' APIs, pages and short links,
 * the databases, the notification services with a fixed address. One list for everything that must
 * tell "a service" from "somebody's own server": a technical report keeps only these names readable
 * ([com.xlollx.songport.data.Redact]). A domain stands for its subdomains too.
 *
 * A new host in the sources goes here (ServiceHostsTest reads them), unless it is the user's own.
 */
object ServiceHosts {
    val DOMAINS: Set<String> = (
        // Services, their APIs and content servers.
        "1001albumsgenerator.com 163.com 163cn.tv 7digital.com amazon.com anghami.com apple.com audiomack.com " +
            "audioscrobbler.com audius.co bandcamp.com awa.fm awa.io beatleader.xyz beatport.com beatsaver.com boomplay.com deezer.com discogs.com " +
            "dzcdn.net emby.media funkwhale.audio gaana.com ibroadcast.com jamendo.com jellyfin.org jiosaavn.com saavn.com kkbox.com " +
            "kkbox.codes kodi.tv kodi.wiki koel.dev last.fm libre.fm line.me listenbrainz.org liveone.com lyrion.org mopidy.com migu.cn musicbrainz.org " +
            "coverartarchive.org pandora.com plex.tv ppy.sh qobuz.com qq.com scoresaber.com setlist.fm shazam.com song.link soundcloud.com " +
            "sndcdn.com spotify.com scdn.co spotifycdn.com subsonic.org tidal.com tunefind.com wikidata.org wikipedia.org yandex.com " +
            "youtube.com youtube-nocookie.com ytimg.com googlevideo.com google.com googleapis.com googleusercontent.com gstatic.com " +
            "lrclib.net radio-browser.info xspf.org " +
            // Short links.
            "amzn.to amzn.eu a.co spotify.link spoti.fi spotify.app.link apple.co deezer.page.link tidal.link youtu.be lin.ee " +
            // Concerts, records, shops.
            "bandsintown.com ebay.com eventim.de oeticket.com seated.com shopify.com ticketcorner.ch ticketmaster.com ticketone.it " +
            "vivaticket.com lnk.to ffm.to fanlink.tv " +
            // Assistants, notifications, search, the project's own pages.
            "anthropic.com openai.com openrouter.ai groq.com chatgpt.com api.cloudflare.com developers.cloudflare.com discord.com " +
            "discordapp.com slack.com telegram.org t.me pushover.net ntfy.sh matrix.org duckduckgo.com github.com githubusercontent.com " +
            "readthedocs.io trackhop.org xlollx.github.io ko-fi.com simpleicons.org tiktok.com captcha-delivery.com androidplatform.net apache.org w3.org x.org xml.org " +
            // Amazon Music's sites, one per country.
            "amazon.co.uk amazon.de amazon.fr amazon.it amazon.es amazon.ca amazon.com.au amazon.co.jp amazon.com.br amazon.com.mx amazon.in " +
            "amazon.nl amazon.se amazon.pl amazon.dev a2z.com " +
            // Link makers, artists' pages and shops, a video's song.
            "app.link page.link onelink.me branch.io smarturl.it orcd.co bfan.link bigcartel.com squarespace.com squarespace-cdn.com shopifysvc.com shop.app " +
            "facebook.com instagram.com twitter.com x.com bsky.app threads.net twitch.tv snapchat.com discord.gg " +
            "tiktokcdn.com tiktokcdn-eu.com tiktokcdn-us.com tiktokv.com ttwstatic.com muscdn.com byteoversea.com ibytedtos.com ibyteimg.com " +
            "schema.org claude.ai ghcr.io microsoft.com android.com"
        ).split(' ').toSet()

    /** The domains of connectors in modules of their own, which a build without them must not name (ConnectorModule). */
    @Volatile var added: Set<String> = emptySet()

    /** [host] (any case, with or without its final dot) is one of [DOMAINS] or [added], or a name under one. */
    fun known(host: String): Boolean {
        if (host.length > 253) return false
        var h = host.lowercase().trimEnd('.')
        while (true) {
            if (h in DOMAINS || h in added) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }
}
