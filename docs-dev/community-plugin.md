# Trackhop Community: "Report a problem"

An optional plugin, built into Trackhop (id `org.trackhop.community`), with one function: a user reads a
technical report, approves it, and it goes to the developer's database (`community/`). Android, Desktop and
Docker, from the same code in `:core`. The user adds it on the plugins page; until then nothing names it.

Seen only where web plugins are (`PluginsSwitch`): the store builds too (`STORES`). Reports are taken only while
https://trackhop.org/community/status.json says so (`CommunityStatus`): without the file, or with one more than 48 hours old, the plugin
can be added and says that direct sending is not available. `.github/workflows/community-status.yml` writes it: it asks
the database every four hours, which also keeps the project awake, and commits when the answer changes, else once a day. To close
the reports: `report_open` in the database, or that workflow disabled.

The owner's steps on Supabase, in order, with what to press and what to see: [`community/README.md`](../community/README.md).
There is no other list.

## The rules

- The text on screen is the text sent: `ReportText.build` makes it once, the page keeps that object, `Community.send`
  takes it. Another choice is another text, read again from its top.
- The text is built from a list of what may be in it (fixed fields, connector ids, the log's known areas), then cleaned
  (`HiddenNames`, `PrivateData`, `Redact`, `ReportNames`). It is never "the log minus what we recognize". A new log area does not enter
  until it is added to the list in `ReportText`.
- With "Hide playlist names" on, no name of a sync, playlist or collection leaves, however it is written
  (`HiddenNames`: words compared without case, accents and what stands between them). A name that is an ordinary word,
  a number or one or two letters is hidden where the log writes names, and pointed at anywhere else: hidden everywhere,
  "error" would take the report's own words with it. Private data is cleaned between two reads of the names, so that "Rossi"
  does not cut `music.rossi.it` in two before it is known for the user's server.
- A web plugin added by its address is never named (`AddedPlugins`): its id, its name and its address say who runs it or uses it. That
  holds for every report, names shown or not: this one, the GitHub issue of the app and of the server, `GET /diagnostics`. One of
  the list is public and stays. "Export log" and "Send to my server" too: the server gives that log as a file. Only an automation of the person's own phone is told, and the server's own page of its log, for its admin. A new log line of the
  plugins' code goes into `AddedPluginsTest`, which fails until it is there.
- With the same switch on, a playlist's id goes too: those of the syncs, shared playlists and collections, and whatever follows "playlist" or looks like
  one of YouTube's `PL…`. An unlisted playlist opens with its id alone. Those a service publishes (`37i9dQZ…`, `OLAK5uy_…`) stay.
- What a service answered is in the text only as the fields error, message, code, status and reason of some JSON; a page or a text is its length.
- `ReportShapes` takes out what no other log of Trackhop loses, by its shape. Its lines are in `core/src/test/resources/community/shapes.tsv`: a new
  leak is a new line there first, and those that stay are there too, with their kind.
- The plugin app's log is asked from the version whose every line was read on (`PluginReports.FIRST_READ`, its version code). When a later one
  writes new lines, they are read before it is released.
- The note leaves as `Note: ` and what was typed (`ReportText.noteSent`), with the label in view: nothing stored starts
  like a formula, and the database refuses what does.
- A Desktop or Docker page about reports takes no word and no number from its address, and opening one asks the database
  nothing: the answer is read with a button.
- A server several people use sends no report (`ServerCommunity.alone`): its log is about all of them, for a day after the last
  of the others is gone too. What was sent before can still be read and deleted.
- One tap sends one report. No retry, no queue, no background work, no notice.
- At most 5 reports a day leave from one installation (`CommunityDay`), so that one person, or a mistake of ours, does not use up the
  100 a day of everybody. The count is a day (UTC, the database's) and a number in the plugin's folder: never sent, in no backup, and it
  stops nobody who means harm. A report counts before it leaves; one that was refused or never left is given back, one that may have arrived
  is not, nor one deleted since. On a server the page, the API and the command line share one count. Removing the plugin removes the count.
- A report whose key cannot be read is never said to be deleted: it stays in "Already sent", and removing the plugin with its reports counts it as not deleted.
- The delete key is on the device before the report leaves; nothing leaves when it cannot be written. When no answer comes, the
  report stays in "Already sent" as "not known whether it arrived" (`SentReport.pending`): it is looked for when the person says so,
  and can be deleted, with an empty code and its key. Not found, it is said to have never arrived only ten minutes after the sending.
- The answer is a state and a question number; the words are ours. Text or links from the database are never shown.
- Trackhop asks trackhop.org, not the database, whether reports are open: with the plugin list, when the plugin is added,
  and when the page is opened while they look closed.
- Paused, slow, full, closed or five sent today: one line, and the two buttons there have always been (GitHub issue, export the log).
- No MCP tool and no unattended command: an assistant with Trackhop's tools cannot send. The API needs a full-access key, the
  draft's token and the `sha256` of its text: a script that holds such a key can do it, as it can do anything else.

## Where

| Part | Files |
|---|---|
| Text, network, status, answer, history | `android/core/src/main/kotlin/com/xlollx/songport/community/`, `data/ReportNames.kt` |
| Android | `android/app/src/main/java/com/xlollx/songport/ui/CommunityScreen.kt`, `plugins/AppPlugins.kt`; entries in `PluginsScreen.kt`, `LogScreen.kt`, `SyncsScreen.kt` |
| Desktop, Docker, API, command line | `server/src/main/kotlin/com/xlollx/songport/server/CommunityWeb.kt` (+ hooks in `PluginsWeb`, `ApiParity`, `ApiDocs`, `Cli`, `CliCommands`, `Runner`, `Web`) |
| Names, characters | `community/HiddenNames.kt`, `community/ReportMarks.kt` (the database has the same two lists of characters: **D** compares them) |
| Database and its attacks | `community/schema.sql`, `community/attack_test.py` (run by `build.yml`) |
| Texts | `community_*` in the 12 `strings.xml` |

## Release conditions

The numbers are those of the security review of 22/12/2026. Tests: **R** `ReportTextTest`, **C** `CommunityContractTest`,
**D** `CommunityDatabaseTest` (real PostgreSQL; all three in `android/core/src/test/.../community/`), **W** `CommunityWebTest` (server),
**E** `CommunityEntryTest`, **U** `CommunityFlowTest` (app, on an emulator), **A** `community/attack_test.py`.

| # | Condition | Enforced in | Tested by |
|---|---|---|---|
| 1 | None of the review's 74 lines leaves a marked piece | `ReportText`, `PrivateData`, `Redact`, `ReportNames` | R `nothingMarkedInTheReviewsLinesIsInAReport`, `norWhenTheyComeTogether`, `theReviewsLinesAreReallyRead`; U `theReviewsLinesLeaveNothingOnAPhone` |
| 2 | The bytes sent are the bytes shown, built once | `ReportText.Built`, `Community.send`, `ServerCommunity` drafts | C `theBodyIsTheTextShownAndNothingElse`; D `sentReadAnsweredDeleted`; W `aTokenSendsItsOwnTextOnce`; U `theWholePath…` |
| 3 | Hidden characters are shown, or not there | `ReportText` (text, `note`); `community._clean` refuses the rest | R `everyHiddenCharacterIsWrittenOut`, `aHiddenCharacterDoesNotSaveANameFromTheCleaning`, `theNoteHoldsWhatTheFieldShows`; A section 3; U (the note field) |
| 4 | The answer's `sha256` is compared and kept | `Community.send`, `SentReport.identical` | C `aTextThatWasNotKeptAsSentIsSaid` |
| 5 | Only the expected keys and headers | `Community.send`, `CommunityNet` | C `theBodyIsTheTextShownAndNothingElse`, `onlyTheExpectedHeaders`; U (keys) |
| 6 | No screen promises that names are all gone; the warning says what may stay | `community_warning`, `community_leaves_*`, `community_never_*` | read by hand; `StoreTextsTest` for what store builds may name |
| 7 | "Include the log" is on only while 1 holds | R and U are the gate: red means no release with that switch on | R, U |
| 8, 15 | The schema goes in whole; the attacks pass on it | one transaction, by hand, no workflow with a secret; CI runs the attacks on that file | A section 0; `build.yml` "The Community database under attack" |
| 9-14 | Closed doors, `search_path`, default rights, deletion under a flood, budgets, hidden characters | `schema.sql` | A sections 0-6 on a local PostgreSQL. **To do on the real project** |
| 16-20 | Old kit gone, sign-ups off, old keys off, logs, two-step sign-in | `remove_old_kit.sql`, by hand | **To do on the real project** |
| 21 | The address is a constant; no list, manifest or status file moves it | `CommunityServer`, `CommunityStatus` | C `whateverTheFilesSayTheReportGoesToTheFixedAddress`, `theListCanOnlySwitchItOff`, `noMainCodeMovesTheAddress` |
| 22 | A manifest from outside with this id or `report` is refused | `PluginManifest`, `PluginStore`, `PluginInstaller`; registry schema | C `noManifestFromOutsideMayReport`, `itIsAddedByItsIdOnlyFromTheApp`, `aBackupNeitherCarriesItNorBringsItIn`; registry fixtures `capability-report`, `id-built-in` |
| 23 | Own client: https, no redirects, no headers of personal servers | `CommunityNet` | C `aRedirectIsNotFollowedAndTheTextNeverArrives`, `plainHttpIsRefused`, `onlyTheExpectedHeaders` |
| 24 | No link and no other app opens it with words in it | no intent, link or parameter leads there | E; W `noLinkFillsInThePageOrChangesWhatItShows` |
| 25 | Delete keys in no log, export, backup or report | `CommunityHistory` (token vault) | C `theDeleteKeyIsInNoLogNoBackupAndNoReport` |
| 26 | Removing the plugin wipes history and keys and offers to delete the reports | `Community.deleteAll`, `PluginStore.remove`, both pages | C `removingThePluginLeavesNothingHere`; W `removingAsksWhatToDoWithTheReports`; U `removingItAsksAboutTheReports…` |
| Answer | Nothing to tap in it, never in the background, once in 6 hours | `Community.answer`, `CommunityAnswer` | C `anAnswerIsOnlyWordsOfOurs`, `aKnownAnswerAndOneRequestEverySixHours`; U |
| 27-29, 31 | Copies for reading; the contact | there are none | nothing to test |
| 30, 32-36 | Papers, privacy text; the Data safety form of Google Play before the first version that has it | `docs/privacy-policy.md`, `PluginsSwitch.STORES` | done |
| 37 | The real project from outside; a last proof from a phone | `community/live_test.py`; the phone by hand | outside done 30/12/2026, **phone to do** |

## After the second review (23/12/2026)

| Finding | Enforced in | Tested by |
|---|---|---|
| F-1 words from a link | `communityNotice` | W `noLinkPutsWordsOnThesePages` |
| F-2 several people on a server | `ServerCommunity.alone`, `Community(allowed)` | W `onAServerOfSeveralPeople…`, `aPersonOfASharedServerIsNeverAlone`; `MultiUserTest` `oneMorePersonIsNoticedAndRemembered` |
| F-3, F-12, F-13 old kit, doors | `remove_old_kit.sql`, `community._doors()` | A sections 0 and 8 |
| F-4, F-5 the owner's steps | `community/README.md` | **to do on the real project** |
| F-6, F-7 names | `HiddenNames` | `ReportHiddenNamesTest` |
| F-8 formulas, characters without a shape | `ReportText.noteSent`, `hidden`; `community._first`, `_clean` | R; D `aNoteWithDashesIsTaken`, `theTwoListsOfCharactersAreTheSame`; A section 3 |
| F-10 arrival times | `community._forget_hours`, `pulled_on` | A |
| F-11 an answer asked by a link | POST in `communityPages`, `Scopes` | W `thePathOfAReportOnThePage`, `theApiSendsOnlyTheTextThatWasRead` |
| F-15 plugins | `PluginRegistry.ADD_WITHIN_MS`, `PluginManifests.plainLetters`, `unsafe` | `PluginCatalogTest`, `PluginManifestTest` |

After the check of those fixes (23/12/2026):

| Finding | Enforced in | Tested by |
|---|---|---|
| N-1 the old `service_role` key as a pass | step 6 of `community/README.md`: the legacy secret is revoked | point 3 of the list below, **to do on the real project** |
| N-2 a name inside an address or an account's name | `HiddenNames.hide(first)`, `ReportText.clean` | `ReportHiddenNamesTest` `aNameDoesNotCutAnAddressOrAnAccountInTwo` |
| N-3 words from a link on the plugins' page | `ServerPlugins.say`, `said` | W `noLinkPutsWordsOnThesePages` |
| N-4 names of ordinary words, cut, in other letters | `HiddenNames` (`exact`, `cutShort`, `fold`) | `ReportHiddenNamesTest` |
| N-5 a function with a name of ours and other arguments | `community._doors()` | A section 0 |

After the tests on the real project (23/12/2026, with the publishable key only: point 2 of the list below held, but for two wrong expectations, both harmless):

| Finding | Enforced in | Tested by |
|---|---|---|
| The status answered by GET too: PostgREST calls a volatile function by GET, in a read-only transaction | `schema.sql`: the three functions that take a text, a code or a key refuse a read-only transaction | A section 5; by hand against a real PostgREST 12 |
| A list as the body: PostgREST takes its first element. One report, counted once | nothing to enforce | A section 6 |
| The packages the database takes: the iPhone, Flatpak and Snap too, before anybody needs them | `schema.sql` (`reports_build_check`, put on a table that was there too), `ReportText.BUILDS` | A sections 0 and 2; D `everyVersionAndChannelOfOursIsTaken` |
| F-16 a report whose answer was lost | `schema.sql`: with an empty code the key alone reads or deletes it. `Community.send`, `answer`, `delete`: `SentReport.pending` | A section 5; C from `theKeyIsOnDiskBeforeTheReportLeaves` on; D `aReportWhoseAnswerWasLostIsFoundOrWithdrawn`; `CommunityWebTest`, `CommunityFlowTest` (`oneWhoseAnswerWasLost…`) |

After the third review (23/12/2026):

| Finding | Enforced in | Tested by |
|---|---|---|
| A key that cannot be read said "deleted" | `Community.delete`, `CommunityHistory.replace` | C `withItsKeyUnreadableAReportIsNotSaidToBeGone`, `withTheKeyUnreadableWhatWaitsIsNotSaidToBeFound` |
| A web plugin's id and name in the lines | `HiddenNames` ("[a plugin]") | `ReportHiddenNamesTest` `thePluginsNamesAreHidden` |
| A damaged list of reports was written over | `CommunityHistory.write` | C `aDamagedListIsKeptAside` |
| Five a day from one installation | `CommunityDay` | C `fiveADayFromHere`, `theCountIsNotSent`, `aClockMovedOrADamagedCountBlocksNobody`; W `fiveADayWhicheverWayTheyAreSent`; U `afterFiveInADay…` |

After the fourth review (V2, 23/12/2026; S `ReportShapesTest`, a line each in `shapes.tsv`):

| Finding | Enforced in | Tested by |
|---|---|---|
| C-1 a page or a text after "body:" | `ReportText.texts`; the plugin app writes only its kind and length (`refusalBody`) | S `aPageOrATextIsItsLength`; `AmazonRefusalBodyTest` |
| C-2 the log of plugin apps nobody read | `PluginReports.FIRST_READ` (1.15.6) | `PluginReportsTest` `theLogOfAnOldPluginAppStaysOut` |
| C-3 ids of playlists that are in no sync | `ReportShapes.playlists`, `ReportText.build` (shared playlists, collections) | S `aPlaylistsIdIsThePersons` |
| C-4 to C-6 secrets in pieces, servers at home, people | `ReportShapes` | S `nothingOfTheReviewsLinesLeaves`, `aServerAtHomeWithoutAnAddress` |
| C-7 the plugin app's name | `ReportShapes.noBridge` | S `thePluginAppIsNotNamedInAnyForm` |
| A very long line ended the report with an error (found while closing these) | `ReportText.MAX_READ`; no group repeats without a bound | S `aVeryLongLineNeitherFailsNorHangs`, `aLongLineIsCutBetweenTwoWords` |

A phone's regular expressions are not the JVM's: `CommunityFlowTest` runs the same lines, and very long ones, on an emulator.

## To test on the real project, after the owner's steps

1. `select community._acl_ok();` gives true; the answer of step 16; `show log_statement; show log_min_duration_statement; show pgaudit.log;`:
   no statement may be logged.
2. With the publishable key only: the four functions answer when called; the maintainer's five answer 401, 403 or 404; `GET /rest/v1/` answers
   401 (Supabase gives that list to secret keys only); `Accept-Profile: community` is refused; a report, a status and a deletion asked by GET, with the right code and key, answer as they
   answer nonsense (`invalid`, `found: false`, `deleted: false`); a list as body is one report, its first, counted once in the budget; unknown or
   extra JSON keys, 1 MB and 10 MB bodies; `/graphql/v1`, `/auth/v1/signup`, `/storage/v1/bucket`, a Realtime channel: refused.
3. The old keys: `POST /rest/v1/rpc/community_ping` with the publishable key as `apikey` and the **old anon key** as
   `Authorization: Bearer` must answer **401**. 200 means that the legacy secret is still trusted: step 6 again. (The anon key says the same as
   the `service_role` one, which nobody needs to take out for this.) The old anon key as `apikey` is refused too.
4. A paste cut before `commit`, and a run of a selected part: nothing stays.
5. The dashboard's switches of steps 8 to 12, which `_doors()` cannot see: a sign-up, a Realtime channel and a direct connection are tried and refused.
6. The whole path from a phone: send, read, answer, delete; then the API and Postgres logs hold no body and no key of it.

A new `schema.sql` or `remove_old_kit.sql` needs a new permalink in the steps, in both languages: they link the files of the commit that was checked.

## Known limits

- Anybody can count the reports of an hour by using up its budget: the last ones are answered "busy" (F-9). It tells how many arrived,
  never what they say or who sent them, and it costs the one who counts the same budget.
- "Hide playlist names" leaves, unpointed: a name cut inside its first word, one with more than three characters put between two of its
  words, one with its words in another order, and a name Trackhop no longer has (a playlist of a collection renamed since, a followed artist, a folder).
  A name of ordinary words only is pointed at, unless the log writes it as a name or with its own capitals ("Summer Hits").
- A plugin's name like `Track hop` or `Tr4ckhop` passes the name rule.
- An account's name of one or two letters is pointed at, not hidden, in free text.
- Pointed at, not hidden: a person's name Trackhop does not know, a phone number without `+`, a known name in lookalike letters. Neither: a phone number
  or an e-mail in full-width characters, a short key after the word "Bearer" in lookalike letters. No code of ours writes them (the rows `seen` and `stays` of `shapes.tsv`).

- A send whose answer never arrived has a name of its device alone (it starts with U, which is in no code). Until it is found that
  name means nothing to the developer. If the same text is sent again meanwhile, two reports arrive.
- Removing the plugin keeps it while a report that should be deleted could not be: its key would be lost.
- On the store builds the installed plugin app's own log is in the report, at most 80 lines of the last 24 hours, cleaned as the others. One without the
  call, or that does not answer in 4 seconds, is said in its place.
