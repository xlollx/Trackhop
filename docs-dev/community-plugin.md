# Trackhop Community: "Report a problem"

An optional plugin, built into Trackhop (id `org.trackhop.community`), with one function: a user reads a
technical report, approves it, and it goes to the developer's database (`community/`). Android, Desktop and
Docker, from the same code in `:core`. The user adds it on the plugins page; until then nothing names it.

**Off today, twice**: `PluginsSwitch.ON` is false, and `CommunityServer.BUILT` holds placeholders, with which nothing
can be sent (`Community.offered`). Both must change before anybody sees it.

The owner's steps on Supabase, in order, with what to press and what to see: [`community/README.md`](../community/README.md).
There is no other list.

## The rules

- The text on screen is the text sent: `ReportText.build` makes it once, the page keeps that object, `Community.send`
  takes it. Another choice is another text, read again from its top.
- The text is built from a list of what may be in it (fixed fields, connector ids, the log's known areas), then cleaned
  (`PrivateData`, `Redact`, `ReportNames`). It is never "the log minus what we recognize". A new log area does not enter
  until it is added to the list in `ReportText`.
- One tap sends one report. No retry, no queue, no background work, no notice.
- The answer is a state and a question number; the words are ours. Text or links from the database are never shown.
- Trackhop asks trackhop.org, not the database, whether reports are open: with the plugin list, when the plugin is added,
  and when the page is opened while they look closed.
- Paused, slow, full or closed: one line, and the two buttons there have always been (GitHub issue, export the log).
- No MCP tool and no unattended command: an assistant with Trackhop's tools cannot send. The API needs a full-access key, the
  draft's token and the `sha256` of its text: a script that holds such a key can do it, as it can do anything else.

## Where

| Part | Files |
|---|---|
| Text, network, status, answer, history | `android/core/src/main/kotlin/com/xlollx/songport/community/`, `data/ReportNames.kt` |
| Android | `android/app/src/main/java/com/xlollx/songport/ui/CommunityScreen.kt`, `plugins/AppPlugins.kt`; entries in `PluginsScreen.kt`, `LogScreen.kt`, `SyncsScreen.kt` |
| Desktop, Docker, API, command line | `server/src/main/kotlin/com/xlollx/songport/server/CommunityWeb.kt` (+ hooks in `PluginsWeb`, `ApiParity`, `ApiDocs`, `Cli`, `CliCommands`, `Runner`, `Web`) |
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
| 30, 32-37 | Papers, privacy text, Data safety, last proof from a phone | step 7 | **to do** |

## Known limits

- A send whose answer never arrived ("we cannot tell") has no code: that report, if it got there, cannot be deleted
  from the phone and goes after 30 days.
- Removing the plugin keeps it while a report that should be deleted could not be: its key would be lost.
- On the store builds the log of an installed plugin app is not in the report.
