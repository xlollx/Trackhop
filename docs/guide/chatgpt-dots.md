---
bridge: false
title: Use Trackhop from ChatGPT Dots
description: Add Trackhop to ChatGPT as a custom app over MCP, sign in on Trackhop's own page, choose what it may do, and turn it on for a Dot.
---

# Use Trackhop from ChatGPT Dots

Dots are OpenAI's AI agents in ChatGPT. They are made by OpenAI, not by Trackhop, and they run on
OpenAI's computers, so they need Trackhop at an `https://` address they can reach: `localhost`
will not do.

> **Preview.** Signing in AI assistants is new. The steps in each agent's app may differ from
> these, and their menus change. Please check what an agent does in Trackhop, and
> [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).

First read [Use Trackhop from AI agents](ai-agents) for what you need, then come back here.

## Add Trackhop to ChatGPT

1. On Trackhop's page, open **Tools › API** and copy the MCP address: `https://your-server/mcp`.
2. In ChatGPT, open **Settings › Apps** (or *Plugins*) **› Advanced** and turn on **Developer
   mode**.
3. Add a custom app (connector): name it Trackhop, paste the MCP address, and choose **OAuth** to
   sign in.
4. Trackhop's sign-in page opens. Sign in, check that the page names ChatGPT, choose what it may
   do, and press *Allow*.

## Turn it on for a Dot

Open the Dot's **Customize › Plugins** and turn Trackhop on. Then ask it: "Which of my Trackhop
syncs failed this week?"

Developer mode and custom apps are not on every ChatGPT plan or in every region. If you cannot
see them, your plan or country may not have them yet.

Menu names change often; if you can't find it, ask the agent to add a custom MCP connector for this
address.

To take its access back, revoke it under **Tools › API**, *Connected assistants*, and remove the
app in ChatGPT.
