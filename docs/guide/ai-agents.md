---
bridge: false
title: Use Trackhop from Muse, Grok, Claude Duet or ChatGPT Dots
description: Connect AI agents that run in the cloud (Meta Muse, xAI Grok, Anthropic Claude Duet, OpenAI ChatGPT Dots) to your own Trackhop server or Trackhop Desktop over MCP, sign in on Trackhop's own page, and choose what each one may do.
---

# Use Trackhop from Muse, Grok, Claude Duet or ChatGPT Dots

Some AI assistants now work as agents: you ask in your own words and they use other apps for you.
**Muse** (by Meta), **Grok** (by xAI), **Claude Duet** (by Anthropic) and **ChatGPT Dots** (by
OpenAI) can all add a *custom connector*: an app they reach over the
[Model Context Protocol](https://modelcontextprotocol.io) (MCP). Trackhop is one, so you can ask
"which of my syncs failed this week?", "run Road trip and tell me what it couldn't find" or "add
these five songs to my Focus playlist on Spotify".

These agents are made by other companies, not by Trackhop. Each one runs on its maker's
computers, under its maker's own terms and privacy policy. Trackhop gives an agent only what you
allow, and you can take it back at any time.

> **Preview.** Signing in AI assistants is new. The steps in each agent's app may differ from
> these, and their menus change. Please check what an agent does in Trackhop, and
> [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).

One page for each agent, with its own menus:

- [Meta Muse](meta-muse), with a way through Tailscale and no public address
- [Grok](grok)
- [Claude Duet](claude-duet)
- [ChatGPT Dots](chatgpt-dots)

The rest of this page is the same for all of them.

## What you need

- **Trackhop on a server ([Docker](docker)) or [Trackhop Desktop](desktop).** The Android app
  alone cannot be connected: it has no address an agent can reach. Trackhop Desktop or a server
  can follow the same syncs.
- **An `https://` address that the agent can reach.** These agents run in the cloud, not on your
  computer, so `localhost`, `127.0.0.1` or your home network's address mean nothing to them. Pick
  one of the ways below.
- **The API turned on**, under **Tools › API** on Trackhop's page.

## Give Trackhop an https address

Any one of these works. Whatever the address is, it has to stay the same: an agent remembers it.

- **A reverse proxy** (Caddy, Traefik, nginx) with a domain of yours: see
  [Behind a reverse proxy](docker#behind-a-reverse-proxy).
- **Tailscale Funnel**: `tailscale funnel --bg 8080` on the machine that runs Trackhop gives it a
  public address like `https://trackhop.your-tailnet.ts.net`.
- **Cloudflare Tunnel**: a named tunnel pointed at `http://localhost:8080`, with a name on your
  own domain. (A quick tunnel's address changes each time it starts, so it is no good for this.)
- **Tailscale, with no public address at all**: some agents can join your own Tailscale network.
  Then Trackhop is never on the internet. See [Through Tailscale](#through-tailscale-no-public-address)
  below.

On a server, Funnel, a tunnel and a reverse proxy put Trackhop's page on the internet, so a good
password matters.

### On a server (Docker)

Set `SONGPORT_URL` to that address and `SONGPORT_PASSWORD` to a password, then restart Trackhop:

```yaml
    environment:
      SONGPORT_URL: https://trackhop.example.org
      SONGPORT_PASSWORD: a-long-password-of-yours
```

Without a password, Trackhop will not let an agent in: anyone who reached the page could allow one.

### On Trackhop Desktop

Point the tunnel (or `tailscale serve`, or Funnel) at Trackhop's own address on your computer,
shown on **Tools › API**. Then write the public address under **Tools › API**, *Public address*.
At that address only the agents' sign-in and `/mcp` answer: the rest of Trackhop stays on your
computer. From then on its pages open only in Trackhop's own window, or in the browser that Trackhop
opens (*Open Trackhop* in the tray). When an agent asks to sign in, its page shows a short code: type it in Trackhop's own
window, under **Tools › API**, *An assistant shows you a code?*, then allow the request it opens.

## Connect

1. On Trackhop's page, open **Tools › API**. Make a token if the API is not on yet (you do not have
   to give that token to the agent). Check that *Let AI assistants sign in (OAuth)* is ticked: it
   is, unless you turned it off.
2. Copy the MCP address shown there. It is your address with `/mcp` at the end:
   `https://your-server/mcp`.
3. In the agent, add a custom connector with that address. Each agent's page says where.
4. The agent opens Trackhop's sign-in page. Sign in as usual, then check the page:
   - the agent's name, and the address you go back to afterwards (for example `claude.ai`; for
     Cursor, `cursor://anysphere…`, which opens the Cursor app on your computer). If that is not
     the agent you were setting up, press *Cancel*;
   - **What it may do**: *Read only*, *Run syncs* or *Everything*, or *Custom* to tick them one by
     one.
5. Press *Allow*. You are sent back to the agent, and it can use Trackhop.

No token or password goes through the chat. The agent gets its own key, which lasts an hour and is
renewed by itself: the agent stays connected as long as it uses Trackhop at least once every 30
days. Trackhop keeps only a fingerprint of the key.

On a server shared by several people, each person signs in with their own account and allows their
own agents. They need the *API* permission.

## What it may do

| Choice | What the agent can do |
|---|---|
| *Read only* | See your syncs, runs, playlists and settings. Change nothing. |
| *Run syncs* | Read, and run, stop, pause or resume syncs, and act on what a run left for review. |
| *Everything* | All of the above, and make, change and delete syncs, add and remove tracks in your playlists, change settings, notifications and followed artists. |

With *Custom* you pick the parts: run syncs (`syncs.run`), make and change syncs (`syncs.manage`),
change playlists (`playlists.write`) and settings (`settings`). Reading is always in. If an agent
asks for less, the page offers no more than it asked for.

An agent never sees your passwords or the services' sign-ins, whatever you allow. Signing in to a
service, the configuration, updates and reset stay with you. What each tool does is listed in
[With an AI assistant (MCP)](cli#with-an-ai-assistant-mcp); an agent sees only the tools it is
allowed, and one it is not allowed tells it which permission it lacks.

## Safety

- **Allow only agents you trust.** An agent with *Everything* can change your playlists as you
  could.
- **Tools that remove something are marked as such**, and the agents ask you before they use one.
  Still, read what an agent says it is about to do.
- **See and change your agents** under **Tools › API**, *Connected assistants*: each one, whose it
  is, what it may do (*Change*), when it was connected and last used. *Revoke* stops it at once.
  Turning the API off ends them all.
- From a terminal: `trackhop assistants` lists them, `trackhop assistants revoke <name>` ends one,
  `trackhop assistants allow <name> read,syncs.run` changes what it may do. See
  [the trackhop command](cli).
- **Turn sign-in off** by unticking *Let AI assistants sign in (OAuth)*. On a server,
  `SONGPORT_OAUTH=false` turns it off for everyone.

## Through Tailscale (no public address)

If the agent can join your own [Tailscale](https://tailscale.com) network, Trackhop needs no
public address at all. Today Muse says it can do this; the steps are on
[Muse's page](meta-muse#through-tailscale-no-public-address). The same idea works for any agent
that can.

The address is then the machine's Tailscale name: `https://trackhop.your-tailnet.ts.net` through
`tailscale serve` (set `SONGPORT_URL` to it). On a server, `http://trackhop:8080` may work too, but
some agents refuse a sign-in over plain `http`, so `tailscale serve` is the safer choice. Your own browser signs in
at that same address, so the phone or computer you use for the sign-in has to be on Tailscale too.

## If it does not work

- **The agent says it cannot reach the address.** Open `https://your-server/health` from a phone
  that is not on your home Wi-Fi: it should say `ok`.
- **Tools › API shows a warning about the address.** Trackhop thinks it lives at an address the
  agent cannot reach (`localhost`, or plain `http`). Fix `SONGPORT_URL` (or the *Public address* on
  Trackhop Desktop) and restart.
- **Trackhop is under a sub-path** (`https://host/trackhop`). Some agents look for the sign-in at the
  root of the address: [two more addresses](docker#under-a-sub-path) for your reverse proxy to send to Trackhop.
- **The sign-in page says you cannot allow assistants.** The API is off, sign-in is turned off, the
  server has no password, or your account lacks the *API* permission. The page says which.
- **The agent stopped working after a while.** It may have been revoked, or the API turned off.
  Remove the connector in the agent and add it again.
- **The agent cannot sign in at all.** Some agents may only take an API token. Make a token with
  the permissions you want under **Tools › API** and give it to the agent only where it asks for
  credentials, never in the chat, as `Authorization: Bearer th_…`.
