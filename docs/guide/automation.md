---
title: Run playlist syncs from Tasker, MacroDroid or a shortcut
description: Start Trackhop syncs from Tasker, MacroDroid, Automate or Samsung Modes and Routines, and react when a sync ends. Free and open source.
---

# Automation on Android

Trackhop's Android app can take commands from automation apps (Tasker, MacroDroid, Automate…)
and tell them when a sync ends. It is **off until you turn it on**: any app on your phone can send
these commands, so Trackhop ignores them unless you choose otherwise.

Turn it on in **Settings › Notifications › Automation**.

## Commands

Send a *broadcast intent* (in Tasker: Task › System › Send Intent, target *Broadcast Receiver*):

| Action | Extra | What it does |
|---|---|---|
| `com.xlollx.songport.action.RUN_ALL` | none | Runs every sync |
| `com.xlollx.songport.action.RUN` | `sync` = the sync's name (any case) or its id | Runs that sync |
| `com.xlollx.songport.action.RUN` | `group` = the name (any case) or id of a multi sync | Runs that multi sync: its syncs that are turned on, one after the other, as one run. A name that is no sync's but a multi sync's works in `sync` too |
| `com.xlollx.songport.action.RUN` | `tag` = `genre=metal` (or a key alone, `gym`) and/or `label` = a label's name | Runs the syncs with that tag or label that are turned on |

A command sent while automation is off is ignored, and the log says so (Settings › Advanced › Sync log › Export log).

## The end of a sync

When a sync ends, Trackhop sends the broadcast `com.xlollx.songport.event.SYNC_FINISHED` with
these extras: `sync` (name), `id`, `added`, `removed`, `notFound`, `toReview` (numbers), `ok`
(true/false) and `error` (the first part of the error, when it failed, without the addresses of
your own servers and your accounts' names). In Tasker: Event › System ›
Intent Received, action `com.xlollx.songport.event.SYNC_FINISHED`; the extras are local variables
(`%added`, `%ok`…). Nothing about your tracks or accounts is sent; any
app on the phone can read the event, the sync's name included, while automation is on.

### When a multi sync ends

A multi sync run (from `group`, Sync all, its Sync now or its shortcut) sends the broadcast
`com.xlollx.songport.event.GROUP_FINISHED` once all its syncs are over, with the totals: `sync`
(the multi sync's name), `id`, `ran` (how many of its syncs ran), `failed` (how many of them failed),
`added`, `removed`, `notFound` (numbers) and `ok` (true when at least one ran and none failed).
It is not sent when the run was stopped. `SYNC_FINISHED` is still sent for each of its syncs.

## Shortcuts

Long-press Trackhop's icon: besides *Sync all* and *New sync*, the syncs you ran last have their
own shortcut (a multi sync has one shortcut for the whole group, which runs all its syncs). Drag one to the home screen, or start it from Samsung Modes and Routines, Google
Assistant or any launcher that opens app shortcuts. Shortcuts work whether automation is on or not:
only you can tap them.

On Trackhop Desktop and the Docker server, the same is done with [the `trackhop` command](cli)
and the REST API: `trackhop run --tag …`, `trackhop multi run <multi>` and `POST /api/v1/multi/{id}/run`
start the same things, and the `multi.finished` webhook (see the Docker guide) event carries the same totals as `GROUP_FINISHED`.
