---
bridge: false
title: Use Trackhop from Claude Duet
description: Add Trackhop as a custom connector to your Claude account so Claude Duet can use your syncs and playlists, sign in on Trackhop's own page and choose what it may do.
---

# Use Trackhop from Claude Duet

Claude Duet is Anthropic's AI agent. It is made by Anthropic, not by Trackhop, and it runs on
Anthropic's computers, so it needs Trackhop at an `https://` address it can reach: `localhost`
will not do. Duet uses the connectors of your Claude account, so you add Trackhop once, on
claude.ai.

> **Preview.** Signing in AI assistants is new. The steps in each agent's app may differ from
> these, and their menus change. Please check what an agent does in Trackhop, and
> [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).

First read [Use Trackhop from AI agents](ai-agents) for what you need, then come back here.

## Add the connector

1. On Trackhop's page, open **Tools › API** and copy the MCP address: `https://your-server/mcp`.
2. On claude.ai, open **Settings › Connectors** and choose **Add custom connector**.
3. Give it a name (Trackhop) and paste the MCP address. Add it, then press **Connect**.
4. Trackhop's sign-in page opens. Sign in, check that the page names Claude and goes back to
   `claude.ai`, choose what it may do, and press *Allow*.
5. Trackhop is now one of your connectors, and Duet can use it. Ask: "Which of my Trackhop syncs
   failed this week?"

Your Claude plan has to allow custom connectors; on some plans an organisation admin adds them.

Menu names change often; if you can't find it, ask the agent to add a custom MCP connector for this
address.

To take its access back, revoke it under **Tools › API**, *Connected assistants*, and remove the
connector on claude.ai.

Claude Desktop and Claude Code can also start Trackhop on your own computer, with no address
needed: see [With an AI assistant (MCP)](cli#with-an-ai-assistant-mcp).
