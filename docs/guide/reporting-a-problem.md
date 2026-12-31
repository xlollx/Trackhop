---
title: Reporting a problem with Trackhop
description: "How to report a Trackhop problem with its log: what to include, how to export the log without GitHub, and what makes a report useful."
---
# Reporting a problem

1. Reproduce it once if you can, so the log is fresh.
2. *Settings → Advanced → Log → Report on GitHub*: it opens a new GitHub issue with the diagnostic report
   already filled in. Issues are public: read it, remove anything you prefer not to share, add one or two sentences on
   what you were doing, and send it.
3. No GitHub account? *Export log*, on the same page, saves the report and the whole log as a text
   file to attach or send. With *Settings → Advanced → Show developer tools* on, *Share technical
   details* gives the report as text. Of the Trackhop Bridge's own log, if you use it, only the latest 600 lines go in.

The report contains the app and Android version, which connectors are connected, the syncs with their
source and target services, the last runs with counts, and the last log lines. Trackhop takes out what
it recognizes as private: tokens and passwords, the addresses of your own servers, e-mails, account
names and the names in folder paths. It cannot recognize everything, and the names of playlists, songs
and artists stay in the app's report: read it before you post it. (A Trackhop server's report leaves
those names out too, unless you ask for them. A name of one or two letters can still stay: read that report as well.)

## Without an account, from Trackhop

From version 2.6.0, in the app from GitHub or F-Droid, on Desktop and on Docker:

1. Open *Settings → Web plugins* (*Settings → Plugins* on Desktop and Docker) and add **Trackhop Community**. Adding it sends nothing.
2. *Report a problem* is now in the log, in a sync's menu and on the card of a sync that failed.
3. Read the text: it is exactly what leaves. *Points to look at* takes you to what may be personal; *Hide playlist names* and *Include the log* change it.
4. *Approve and send*. You get a code, and the day the report deletes itself, less than 30 days away.

The answer is in Trackhop, under *Already sent*: nobody writes to you. *Delete my report* deletes it at once. At most five reports a day
leave from one installation, and a server that several people use sends none. Uninstalling the app does not delete what you sent: remove the plugin
first, or let the reports expire. What is sent, and who reads it: [privacy policy](/privacy-policy).

If it says that direct sending is not available, nothing was sent: use one of the ways above.

## What makes a report useful

- what you expected, and what happened instead;
- the sync involved and the time it ran (the log is in chronological order);
- for a wrong match: the source track, the track that was picked, and the right one if you know it.

Security issues: see [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md), not a
public issue.

[All guide pages](./)
