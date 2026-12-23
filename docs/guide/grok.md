---
bridge: false
title: Use Trackhop from Grok
description: Add Trackhop to Grok as a custom connector over MCP, sign in on Trackhop's own page and choose what Grok may do with your syncs and playlists.
---

# Use Trackhop from Grok

Grok is xAI's AI assistant. It is made by xAI, not by Trackhop, and it runs on xAI's computers, so
it needs Trackhop at an `https://` address it can reach: `localhost` will not do.

> **Preview.** Signing in AI assistants is new. The steps in each agent's app may differ from
> these, and their menus change. Please check what an agent does in Trackhop, and
> [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).

First read [Use Trackhop from AI agents](ai-agents) for what you need, then come back here.

## On grok.com

1. On Trackhop's page, open **Tools › API** and copy the MCP address: `https://your-server/mcp`.
2. On grok.com, open **Connectors** ([grok.com/connectors](https://grok.com/connectors)), then
   **New Connector › Custom**.
3. Paste the MCP address and save. Grok opens Trackhop's sign-in page.
4. Sign in, check that the page names Grok, choose what it may do, and press *Allow*.
5. Ask Grok something: "Which of my Trackhop syncs failed this week?"

## In the Grok bot

Open **Connect apps › Add a custom connector** and paste the same address. It takes only remote
`https://` addresses.

Menu names change often; if you can't find it, ask the agent to add a custom MCP connector for this
address.

To take Grok's access back, revoke it under **Tools › API**, *Connected assistants*, and remove the
connector in Grok.
