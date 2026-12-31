# One playlist on 3+ services (N-way groups) — design

Dev note. Status: core engine, the Android UI, the server's page and API (`MultiWeb`, `ApiMulti`) in place.

## The problem

A sync is a pair (source → target), two-way with a twin. Three services today means chained pairs
(A→B, B→C, C→A or three two-way pairs): a circle. Each pair only knows its own two sides, so an
addition or a removal travels round the circle and comes back as news (echoes), and a song missing
on one service blocks or undoes the change for the next.

## Decision: a private shared playlist as the hub

Trackhop already has the engine: a shared playlist (`shared/`) is a list of tracks named by ISRC or
artist+title (not by a service id), and each member is tied to it by a two-way pair of ordinary
syncs run by `SyncEngine`. An N-way group is that, with no one else in it:

- **Group** = a `SharedGroup` with `transport = Invite.LOCAL` (new constant; `LocalGroupTransport`
  reads and publishes nothing). Its event log is the **hub**. It never leaves the device, has no
  invite (`Invite.parse` refuses the transport).
- **Member** = an existing playlist on an account (`PlaylistRef`), with a role:
  - **main**: two syncs, `hub → playlist` and its twin `playlist → hub`, both `twoWayRemovals`.
    Exactly what `SharedGroups.jobsFor` makes for a curator today.
  - **follows**: one sync `hub → playlist`, nothing on the way back. Two modes per follower:
    - *Keep my additions* (default): `twoWayRemovals` with no other half. The engine runs it as
      the half of a pair whose way back never runs: its own state (`PairState` under its id alone)
      is what the hub gave it. Songs the user adds there stay and go nowhere; a song the hub drops
      is removed only if the hub had given it; a group song the user takes out there stays out.
    - *Exact copy*: `mirrorRemovals`. Own additions are taken out, removed songs put back.
- Nothing new is stored: the group is in `StoreData.groups`, the members are derived from the jobs
  whose other side is the group (`Nway.members`). No migration: old stores have no such group.

Code: `shared/Nway.kt` (create, add, remove, setMain, setKeepMine, delete, members, order, run, restore).

Why not a new engine that diffs N snapshots: matching, search pacing, review, misses, removal
caps, locks, reports live in `SyncEngine.plan/apply` for a pair. A second engine would copy or
bypass them. Why not a star around a real playlist (A↔B, A↔C): a song A's service lacks would
never get from B to C. The hub holds any track, so it has no catalogue gaps.

## How a run works

`Nway.run(env, engine, group)` runs the group's syncs in `Nway.order`: every main member's
`playlist → hub` first, then `hub → playlist` for every member. One pass carries a change from any
main member to all. Each sync is an ordinary `engine.run(job)`:

- **Snapshot per member** = the pair's `PairState` (what both sides held after the last complete
  run), already kept by the engine. In it and gone from the playlist → removed there; on the
  playlist and not in it → added there.
- **Additions** on a main member go to the hub (a signed "+" event), then to every other member,
  searched on that member's service.
- **Removals** only come from main members: only they have a way up. The hub gets a "−" event and
  each `hub → playlist` sync takes the track out (main: by pair state; follower: mirror).
- **A follower's own changes** go nowhere. Keeping its additions they stay as the user left them;
  as an exact copy they are undone on its next run, with the usual mirror safety cap.
- **Not found on one service**: stays in the hub and on the others, listed as not found in *that
  member's* `hub → playlist` report (its review). Removing is always an explicit event, never the
  result of a failed search.
- **Conflicts**: the log is last-writer-wins per track. Removed on A while B still has it → removed
  from B. Added again on any main member after that → back everywhere. Same song added on two
  members → one hub track (same key, or matched by the engine's matcher).
- **Safety**: all existing rules apply per sync — a listing that came short writes no state and
  removes nothing; removals of a quarter or more of what the pair had in common wait for a
  confirmation in the preview; target-shrunk check; target locks (the hub is a lock key, so two
  members never write it at once).

## Why nothing echoes

1. Topology: members only talk to the hub. A tree has one path between two playlists; echoes need a circle.
2. Each spoke has its own pair state, so its own writes are never read back as changes.
3. Hub tracks have service-independent keys and the match cache ties each member's track to one:
   a track that arrives on B is recognised as the hub's when B's way up runs.

## What changed in existing code

- `SyncEngine.plan`: one line. "Another sync writes to this target → no removals" is skipped when
  the target is an N-way hub *and* the run is a two-way half: every main member writes to the hub,
  and a two-way removal only takes tracks this member's own pair held. Any other sync: unchanged.
- `SyncEngine.plan`: the two-way logic is also on for a follower that keeps its additions
  (`Nway.keepsMine`: two-way removals, no other half, source an N-way hub — no sync has that today).
- `FileStore.pairState/putPairState/dropPairState`: a sync with no other half keys its state by
  its own id. No such state exists for any other sync, so they read null as before.
- `ConfigBackup`: see Backups below.
- `Invite.LOCAL`, `LocalGroupTransport`, `SharedTransports.open` case; `SharedGroups.jobsFor`
  private → internal.

Pair syncs, twins and shared playlists with people: untouched code paths. A user's chained pairs
keep running as they are; a group is a new thing made on purpose.

## What each playlist can do: one rule (2.5.0)

`roleOf(provider, playlistId, env?, owned?)` (`providers/PlaylistRole.kt`) says whether a playlist gives,
receives, removes, can be an exact copy, can be kept equal, and for each "no" a `Why` (a value; the words
are the strings `role_why_*`). It asks no service: facts of the connector (`canWrite`, `canRemoveTracks`,
`listsEveryLike`…), of the account (`MusicProvider.limits`) and whose playlist it is, when known.
`serviceRole(env, provider)` is the best of a service's lists, for a picker of services.

- **Only what can be kept equal is a main member** of a group with two or more: it gives, receives,
  removes, is the user's own, and its changes are read back whole. `NwayEdit.problem / checked` refuse a
  new one that is not, for every surface (app, page, API: 400). Only what a draft *changes* is checked:
  a group saved before is saved again as it is, and `NwayEdit.misfits` names what would not pass today.
- The classic two-way pair does not use this rule: two-way without removals stays a choice there.
- Likes that come with no count and not in one answer (Gaana, Audius, Audiomack, Jamendo) give and receive
  and are not equal (`Why.LIKES_NOT_COUNTED`): a short list could not be told from likes taken back. A
  connector says `likesComeWhole` where they can. YouTube's only receive.

## Copy from one: the source is only read (2.5.0)

`SharedGroup.copyOnly`: with one main member, its `hub → playlist` half does nothing (`Nway.onlyRead`):
no songs, repairs, description, name, cover or order written, no error when the playlist is not listed
among the user's. The half stays, being the card the group stands on (`group.jobId`), and 2.4.6 reads it.
`Nway.marked` sets the flag for a new group with one main member and whenever *who is main* changes to
one; a group saved before with the same main member keeps writing to it as it did. `NwayEdit.copyFrom`
makes another one give; an old source that can only be read leaves the group.

## Starting anew without bringing removals back (2.5.0)

A main member with no `PairState` merges: what it has and the hub does not looks added. That is right for
a member that removes (its removals were carried out, so what it has is wanted) and wrong for one that
never does: it still holds what was removed elsewhere. `shared/NwayRestart.kt`:

- Its songs that match a removal in the hub (a tombstone, not older than the song) are **held**: kept
  there, not passed on, noted (`note_multi_held`) and written in `PairState.held` so that they stay so.
- The hub is new here (hand-over, file, lost list: `GroupState.rebuilt`): there are no tombstones, so what
  only such a member has is held, unless it was added after. The hand-over also sends the removals this
  device knows (`removed` in POST /multi, `Nway.leftBehind`).
- Until every main member has given its songs once, new hub or old, an exact copy keeps what the hub lacks
  (`NwayRestart.unanswered`, `note_multi_list_not_whole`), but for what a tombstone says was removed; the
  preview can confirm the rest. A main member that counts more songs than it lists has given them when two
  runs, 6 hours apart, brought all they listed (`ListingGap.gave`): a page that one of them lost is in the
  other. A list file is read twice before it is given up;
  one that is missing or damaged drops the pair states: before, an empty hub next to old states read as
  "all removed".
- Paths that start a member anew: main turned off and on, removed and added again, hand-over and back,
  configuration file, full backup, reinstall, renumbered ids, `dropPairState` on another target.
- Members that remove merge as ever, said by `note_two_way_started`: a removal made on one of them after
  the last run and before it starts anew comes back.

## What is missing and was removed by nobody (2.5.0)

A song not listed is not a song removed. For pairs, multi syncs and mirrors alike:

- **Not listed yet** (`PairState.unseen`, by side): a track Trackhop added and no listing has shown. After
  writing, the playlist is read once more (`listedAfter`), so a real removal made before the next run is
  still seen. Not listed: its link stays and nothing is removed; once listed it is a track like any other.
  The link of a track that was removed goes only when it is no longer listed. A state of before (no key for
  the side) takes `LastWrites.added` instead.
- **A gap** (`ListingGap`, by job): the service counts more than it lists. Above 2 songs and 2% a run stops
  or holds, as before. Below, the songs decide, not their number, because lost pages all have one size: each
  missing song waits (`note_removals_wait_listing`) until it has been missing for 6 hours, whatever the gap
  does meanwhile, and one listed again starts from nothing. Only when none waits any more is the gap taken for
  how the playlist is, and from then on its removals are made at once; a smaller gap takes its place, and so
  many new songs with the same gap (a page back, another one lost) end that trust. A sync of before with no
  record is trusted once.
- **A gap of a playlist opened by its link** (`SyncEngine.byLink`) may be any size, so it never stops a run: the
  same rule holds for it, in a mirror and in a multi sync that copies from it. Above 2% and larger than at the
  last run, a missing song waits 36 hours instead of 6: gone by the third daily run. The same page lost twice,
  hours apart, is so taken for removed songs: a stated limit, of these playlists and of mirrors.
- **A gap of a multi sync's own or followed playlist** (`HiddenSongs`, in `PairState.hidden`) stops no removal by
  itself: a deleted video is counted for good and never listed. The count tells the two apart: a removed song
  leaves it, a hidden one does not. The gap is held against the one of the last state with nothing in doubt, and
  all the songs missing since are judged again at every run. No larger: they were removed, and go by the rule
  above. Larger: some of them are hidden, or all, and they all stay, a lost page included, however often. Said
  once (`note_multi_hidden`); on hold only where more are missing than the gap grew by, as then some were
  removed; the preview can let them go. After 18 hours with nothing new the gap is how the playlist is. If it falls
  back before that, the count only came late: they were removed, and go once it has stayed so for 6 hours.
  A hidden song that is listed again takes its place out of the gap. A smaller gap with nothing more listed may be
  a count that came first: it is believed after 6 hours. No gap at all: every missing song was removed, as before.
  Where the service names what it hides (`MusicProvider.stillCounted`: YouTube's private and deleted videos)
  nothing is guessed: those stay, and are left out of the gap.
  A gap where songs arrive stops nothing. A song removed elsewhere while its page is missing keeps its link.
- **A hidden song whose entry then leaves the playlist** (`HiddenSongs.Why.GONE`): the user tidied it away, or the
  service did. It could not be played there any more and still can elsewhere, so it stays on the others for good:
  until the playlist lists it again, or the user lets it go in the preview, which always offers it. Said once
  (`note_multi_hidden_gone`). Where nothing is named, a song counts as hidden once its gap is settled, and its
  entry as gone once the gap has no room for any. Limit: an entry that leaves the count between the same two runs
  as another song hides looks like a removal of that song. Not on YouTube, where the entries have a name.
  A yes in the preview lets go of every song it lists, those of a lost page included.
  Idea for later: add another version of such a song to the playlist that lost it.
- **A run without a count**, on a playlist whose count was known (`HiddenSongs.counts`): the missing songs wait
  (`note_multi_uncounted`) for the count, or for a second listing 6 hours later. A service that never gives a
  count goes on as before, and so does a state of before that field. Not for playlists opened by their link, nor
  for mirrors.
- **Still strict**, no removal with any gap: a two-way pair outside a multi sync, Liked songs, rows a connector
  knows it could not read (`leftOut`), and a member that holds songs back (`PairState.held`).
- **Count and listing that disagree** (2.6.0, `SyncEngine.readAgain`): in a pair that follows removals and in a multi sync,
  either side is read once more in the same run, inside `FreshRead`, by any difference that the connector does not
  explain (`leftOut`, `unlisted`, the likes skipped). Whatever is decided is decided on that reading. A gap that
  is still there at the second reading is remembered (`known_gaps`, by playlist) and not looked at again until it changes.
  The target of a sync with `TargetSongs` is read again only when a song of the source would be added by what is listed.
- **The target of a sync from one playlist to another** (2.6.0, `TargetSongs`, by job): the same question the other way round,
  as what is not listed would be added a second time. Known songs are those its runs listed or added there, and at first the
  time machine's newest version. `HiddenSongs` marks the missing ones. One waits as long as the
  service counts it and is added once the count has no room for it; the hours (6) decide only without a count, and at the first
  runs, while no listing has had all the known songs (`TargetSongs.unsure`): there the known ones are the time machine's or the
  source's saved matches. Price: a song the user took out waits while as many others are hidden. Exact copies of a multi sync
  are remembered too. Not remembered: servers whose ids change, likes, files, pairs and members with a common state.
- **A question that failed** (`GoneSongs.Word.FAILED`): a limit, an outage, or one song's own error. Nothing is removed for
  that song, the run says so (`note_gone_not_asked`), the next one asks again. A service without a lookup goes on as before.
- **An exact copy nobody confirmed** (`SyncJob.unconfirmedExact`): whatever makes a playlist that exists an
  exact copy, unless it says that the user agreed (`NwayEdit.Item.asked = true`: `confirm`, `--yes`, a yes on the
  page or in the app). What only it has waits until one of those, the preview, or a run that finds nothing of its
  own there. The mark comes back when a main playlist (not one opened by its link) has given all it lists and that
  is over 2 songs and 2% less than it counts: what only the copy has may be the rest, so the user says it once more.
  In a multi sync of 2.4.6 that is its second run after the update. A copy that itself counts more than it lists
  never confirms itself, so it stays "to confirm" until the user does.
  An app or a server before 2.5.0 does not read the mark: there it removes at once.

Way back to 2.4.6: it ignores `copyOnly`, `held` and `rebuilt`. The source is written again (someone
else's gives an error at each run, nothing else), and held songs are passed on to every member.

## Release switch

`Nway.create` and `Nway.add` refuse without `Features.v2`. A group that exists keeps running
(same rule as the other 1.18 features).

## Scheduling, notifications, reports

The group's syncs are ordinary `SyncJob`s (twins marked `twin`, named "<group> · <service>" and
"… ↔"): the existing schedulers (WorkManager, the server's) run them, each with its report and
notification. `create/add` take one `Schedule` for all of them. Run alone and in any order they
are still correct; a change may then take a second round to reach everyone. "Sync now" on the
group should call `Nway.run` (or walk `Nway.order` through the platform's own run path).

## Backups and moving to the server

A configuration file (`.trackhop`, also inside the encrypted full backup, and what the server's
config import takes) carries the local groups (`Snapshot.groups`) and their syncs. Shared
playlists with other people stay out, as before. Not carried: the group's key (keys never travel)
and its list. `Nway.restore` gives the group a new key and an empty list; the first run there
fills the hub again from the main members. Pair states do not travel either, so that run removes
nothing. A group this device still has the key of is left as it is. Group ids from a file are
checked (they name a file on disk). The usual rule for a file from another device applies: its
scheduled syncs arrive turned off.

The one-tap "Hand over to my server" works per sync through `POST /api/v1/syncs` and refuses
two-way pairs today, so it cannot carry a group: that needs a server endpoint (follow-up). Until
then a group reaches the server by importing the configuration file there.

## Server / Desktop

Same core, so the engine is there. Not exposed: the server has no group UI or API at all today
(only mailboxes for other people's groups). Follow-up: `GET/POST/DELETE /api/v1/groups` and a web
page; `SharedGroups.create` only needs the Env's token vault and data folder, which the server has.

## The words and the editor (2.5.0)

No "source" and "targets" in a multi sync's screens any more; they stay in the classic sync, in the
API's fields and in the code (`NwayEdit.Draft`). The engine and what is stored are the same.

- `shared/NwayForm.kt` is the editor over `NwayEdit.Draft`: the choice at the top (`equal`) and one
  flat list. `NwayKind` names a group from its members' ways alone: `FROM_ONE` (one main), `EQUAL`
  (all main), `MIXED`. `changes` and `consequences` are what a change of a saved one is said with.
- "All main" is "Keep them equal"; "Make it the source" is "Starts here" › "Already in this sync"
  (the old start then only receives). The screen before 2.1.1 ("Use the previous screen") is gone:
  the editor and the group's page do all it did.
- App: `ui/NwayEditor.kt`, `NwayPicker.kt` ("Add a playlist"), `NwayParts.kt` (words, arrows, the
  question). Desktop and Docker: `MultiWeb.kt`, the same texts through `env.text`.

What follows is the history of the screens before it.

## The Android UI (as in the approved preview)

`ui/NwayScreen.kt`, wired in `MainActivity` (`nwayOpen`: "" = a new group, else a group's id) and `SyncsScreen`.

- **New sync › "One playlist on several services"**: a card at the top of the editor of a new sync
  (1.18, two services signed in). The page: name, the playlists with their role, "Add a playlist"
  (service, playlist or a new one, Main / Follows, and for Follows "Keep my additions" / "Exact
  copy"), the schedule, Preview.
- **First-run sheet**: per service what the first sync does, counted from the listings with the
  sync's own matcher (`Matcher.TrackIndex`), no search and nothing written: "+N on X" for the main
  ones, the size of a new playlist, what an exact copy would lose. What a service lacks is not
  known before the first run (that needs the searches): it shows on the card afterwards.
  "Create and sync" makes the new playlists, the group, schedules its syncs and runs them in order.
- **One card in Syncs** per group (services by role, schedule and last run, tracks in the group,
  "Not found: N", Open / Sync now). The group's own syncs are taken out of the list the screen
  works on (`NwayUi.memberJobIds`), so counts, search, drag order and Sync all's pill are about the
  user's other syncs; `NwayUi.storeIndex` maps a dropped card's place back to the stored list.
  With no group in the store the screen takes the store's data as it is: the old code path.
- **Group page**: each playlist with role and state (ok, N not found › Review, removals waiting ›
  Preview, error), ⋮ to change role, change the follower's mode, remove from the group; add a
  playlist; schedule, pause, delete group.
- Editing a member sync (a notification, the log) opens the group page. Local groups are not listed
  in Shared playlists, nor counted for the Tools row. The home-screen widget leaves the group's syncs out.
- "Sync now" is `Scheduler.runInSequence(Nway.order)`: one worker. Its hub is a lock with one writer
  or many readers in `ParallelRuns` (2.5.0): the syncs into it run alone and first, the ones from it
  side by side, each to another service. Scheduled runs are still per sync.
- Every dialog and sheet keeps its state with `rememberSaveable`; `NwayFlowTest` (androidTest)
  recreates the activity under each. Not run here: this machine has no emulator.

Still to do: the same page on the Desktop/Docker web (the server has no group page to copy), a
group's rows in the widget and in "Trackhop in numbers", scheduled runs as one ordered run.

## What the UI must offer (the list the UI above was built from)

1. Create a group: name, pick 2+ playlists (account + playlist, or "create new" → the UI creates
   it first), role per member (main / follows), at least one main; one schedule. Per follower:
   "Keep my additions" (default) or "Exact copy" (`setKeepMine`).
2. A warning before the first run: main members' current tracks are merged; an exact-copy
   follower's extra tracks are removed (behind the usual confirmation when many); a follower
   keeping its additions loses nothing.
3. A group card in Syncs: the member services, roles, last run, one "Sync now" for the group,
   combined progress. The member syncs and "↔" twins hidden behind it (not as 2N−1 cards).
4. Group page: members with role switch (`setMain`), add / remove member, schedule, enable/disable,
   delete group (playlists stay).
5. Per member: its review (not found / to check) and removals waiting for confirmation, reached
   from the group; a combined summary ("+3 everywhere, 1 not on TIDAL").
6. The hub's history ("+ Band – Song", "− …") is available from the log if wanted.
7. Keep local groups out of the Shared playlists screen (`Nway.isGroup`): no invite, members,
   transport there. Editing a member sync opens the group page.
8. Optional: spot a circle of pair syncs and offer to turn it into a group.
9. Server web page: the same list of needs.

## Open questions / known limits

- A removal answered but not carried out by the time a normal member (one that removes) starts anew is
  not remembered for it: the song comes back (`held` is only for members that never remove).
- Nothing ties a pair state to the hub it was read with: a run under way while the hub's file is given up
  can still write a state against the old one.
- Services with no sign-in read by a link (`LinkSources`) give no count, so a gap there is not seen.

- One-tap hand-over of a group to the server: needs a server endpoint (see Backups).
- A follower keeping its additions reuses the two-way notes ("two-way state noted", removals held
  back when a quarter of what it shares with the group goes at once): the wording says "two-way".
  New strings wanted with the UI.
- A song the follower added itself that a main member later adds too becomes the group's: it then
  goes when the group drops it.
- A Trackhop older than this reading a file with a group gets the syncs without the group: they
  fail with "group gone" until updated. Files without groups are unchanged.
- Order is not kept the same (the hub has no order); only membership.
- A main member's playlist is read twice per group run (way up, way down). Fine for now; a group
  runner sharing one read is possible later.
- A member playlist that is also the target of another sync keeps the existing rule there (no
  removals on a shared target).
