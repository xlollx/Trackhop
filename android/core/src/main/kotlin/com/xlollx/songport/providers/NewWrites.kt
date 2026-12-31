package com.xlollx.songport.providers

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env

/**
 * Writing that a connector has from a service's documentation and that nobody has tried on a real
 * account yet ([MusicProvider.hasNewWrites]): off until the person reads what it means on the account's
 * card and turns it on, account by account. Reading never waits for it. The choice stays on this device.
 */
object NewWrites {
    private fun kv(ctx: Env) = ctx.keyValues("new_writes")

    fun allowed(ctx: Env, p: MusicProvider): Boolean = !p.hasNewWrites || kv(ctx)[p.id] == "1"

    fun allow(ctx: Env, p: MusicProvider, on: Boolean) {
        kv(ctx)[p.id] = if (on) "1" else ""
        ctx.log(p.id, "new writing turned ${if (on) "on" else "off"}")
    }

    /** Before anything is sent: refuses, saying where to turn it on. */
    fun check(ctx: Env, p: MusicProvider) {
        if (!allowed(ctx, p)) throw ProviderException(ctx.text("new_writes_off", p.displayName))
    }
}
