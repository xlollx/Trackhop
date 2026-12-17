---
bridge: false
title: Use Trackhop from Meta Muse
description: Add Trackhop to Meta Muse as a custom connector, sign in on Trackhop's own page and choose what Muse may do, over a public https address or through your own Tailscale network.
---

# Use Trackhop from Meta Muse

Muse is Meta's AI agent; it came to the EU on 7 December 2026. It is made by Meta, not by
Trackhop, and it runs on Meta's computers. So it cannot reach `localhost` or your home network's
address: Trackhop needs an `https://` address, or a way in through Tailscale (below).

> **Preview.** Signing in AI assistants is new. The steps in each agent's app may differ from
> these, and their menus change. Please check what an agent does in Trackhop, and
> [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).

First read [Use Trackhop from AI agents](ai-agents) for what you need, then come back here.

## Connect with a public address

1. On Trackhop's page, open **Tools › API** and copy the MCP address: `https://your-server/mcp`.
2. In a chat with Muse, ask it to **create a custom connector** for that address, for example:
   "Create a custom connector called Trackhop for https://your-server/mcp".
3. Muse opens Trackhop's sign-in page. Sign in, check that the page names Muse, choose what it may
   do, and press *Allow*.
4. Ask Muse something: "Which of my Trackhop syncs failed this week?"

If Muse asks for credentials instead of opening a sign-in page, make a token under **Tools › API**
(with only the permissions you want) and type it **only in Muse's secure credential prompt, never
in the chat**, as `Authorization: Bearer th_…`.

The connectors from Meta's own list are under **Settings › Connectors** in Muse. Trackhop is not in
that list: you add it by asking in the chat, as above.

Menu names change often; if you can't find it, ask the agent to add a custom MCP connector for this
address.

## Through Tailscale (no public address)

Muse says it can join a [Tailscale](https://tailscale.com) network by itself. Then Trackhop does
not have to be on the internet at all. This comes from Muse's own description of what it can do,
and may change.

1. **Tag the machine that runs Trackhop** `tag:trackhop`, and **let only that one port in**. In the
   Tailscale admin console, *Access controls*, add the two tags and a rule so that `tag:muse` can
   reach only Trackhop's port. For example:

   ```
   {
     "tagOwners": {
       "tag:muse":     ["autogroup:admin"],
       "tag:trackhop": ["autogroup:admin"]
     },
     "grants": [
       // You and your own devices keep reaching everything.
       { "src": ["autogroup:member"], "dst": ["*"], "ip": ["*"] },
       // Muse reaches Trackhop's port, and nothing else.
       { "src": ["tag:muse"], "dst": ["tag:trackhop"], "ip": ["tcp:443"] }
     ]
   }
   ```

   If your policy still has the rule that lets everything reach everything (`"src": ["*"]`), Muse
   could reach every device: replace that rule, as above. Use `tcp:8080` instead of `tcp:443` if
   you go for the `http://` address below. Then tag the Trackhop machine in the admin console:
   *Machines*, its menu, *Edit ACL tags*, `tag:trackhop`. A tagged machine belongs to the tailnet
   rather than to you; if that does not suit (your own laptop with Trackhop Desktop, for example),
   put the machine's Tailscale address in `dst` instead of the tag: `"dst": ["100.x.y.z"]`.

2. **Give Trackhop its Tailscale address.** On the Trackhop machine, `tailscale serve --bg 8080`
   gives it `https://trackhop.your-tailnet.ts.net` (the machine's MagicDNS name, with HTTPS
   certificates turned on in the admin console). Set `SONGPORT_URL` to it (on
   [Trackhop Desktop](desktop), write it as the *Public address* under **Tools › API**) and
   restart Trackhop. On a server (Docker), without `tailscale serve`, the address can also be
   `http://trackhop:8080`; Trackhop warns about plain `http`, and some agents refuse to sign in
   over it, so `tailscale serve` is the safer choice. Trackhop Desktop needs the `https` address.

3. **Make a key for Muse.** In the admin console, *Settings › Keys › Generate auth key*: turn on
   *Ephemeral* (Muse's device is removed when it goes away) and *Pre-approved*, and add the tag
   `tag:muse`. Leave *Reusable* off.

4. **Let Muse join.** Ask Muse to join your Tailscale network. Give it the key **only in Muse's
   secure credential prompt, never in the chat**.

5. **Connect.** Ask Muse to create a custom connector for
   `https://trackhop.your-tailnet.ts.net/mcp` (or `http://trackhop:8080/mcp`). Sign in on
   Trackhop's page and allow it, as above. Your own browser opens that page too, so the phone or
   computer you use has to be on Tailscale. Or make a token and give it in the secure prompt.

To end it, remove Muse's device in the Tailscale admin console, and revoke Muse under
**Tools › API**, *Connected assistants*.

**If Muse cannot join a tailnet**, [Tailscale Funnel](https://tailscale.com/kb/1223/funnel)
(`tailscale funnel --bg 8080`) puts the same `https://trackhop.your-tailnet.ts.net` address on the
internet instead. Then follow [Connect with a public address](#connect-with-a-public-address), and
set a good password.
