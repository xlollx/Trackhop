package com.xlollx.songport.server

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyCharts

/**
 * Spotify's own charts (charts.spotify.com) in the Charts source, read with the user's Spotify (web)
 * cookies (SpotifyWebServer.kt), as the app does with its built-in connectors. Installed unless the
 * server is set to official routes only; the person turns it on, and accepts the site's terms, on the
 * Charts page (Web.kt).
 */
internal object SpotifyChartsServer : SpotifyCharts.Reader {
    private fun account(ctx: Env): SpotifyWebServerProvider? =
        Providers.connectors().filterIsInstance<SpotifyWebServerProvider>().firstOrNull { it.isConnected(ctx) }

    private suspend fun <T> call(ctx: Env, block: (com.xlollx.songport.ytmbridge.SpotifyWebClient) -> T): T =
        (account(ctx) ?: throw com.xlollx.songport.model.ProviderException(ctx.text("error_not_connected", "Spotify (web)"))).io(ctx, block)

    override fun available(ctx: Env) = account(ctx) != null
    override suspend fun overview(ctx: Env, country: String) = call(ctx) { it.chartsOverview(country).toString() }
    override suspend fun chart(ctx: Env, alias: String) = call(ctx) { it.chart(alias).toString() }
    override suspend fun onboarded(ctx: Env) = call(ctx) { it.chartsOnboarded() }
    override suspend fun accept(ctx: Env) = call(ctx) { it.chartsAccept() }
}
