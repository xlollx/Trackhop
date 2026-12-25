# "How a music site is made": reading a report

For maintainers. A user who showed Trackhop a site it does not have can send how that site is made: an issue from the
form `site_report.yml`, or a file named `trackhop-<site>.txt`. (While the feature is off, `DiySwitch.ON`, the form waits here as
`site_report.issue-template.yml`: GitHub would show it to everybody. It goes to `.github/ISSUE_TEMPLATE/site_report.yml` with the switch, and `SiteReportTest` asks for it.) Trackhop writes the text (`SiteReport.kt` in `:core`) and never sends it by itself.

**How to read one.** It is JSON. `result` says what happened: `read` (the lists were read, and `playlists`, `songs` and `liked`
say with which call, where the list is in the answer, which field is which and how the next page is asked for), or why not (`no list`, `signed`, `packed`,
`codes only`, `found, not given a second time`...), and then `seen` has the calls the site's pages made, each with the shape of its answer: names of fields, and
`text`, `number`, `date` or `link` in the place of the values. `hosts` has every host by the site it belongs to: more than one site there means that what is read from one can be carried to another, so ask why before anything else. `{offset}`, `{page}`, `{cursor}`, `{ids}` and `{playlist.id}` are what changes from a call to the next; `{yours}` was the user's own;
`{text}`, `{code}` and `{number}` are what Trackhop left out because it could be, a field's name too when a word of it is not in `SiteWords.kt`; `leftOut` counts them. When a report hides a word that every music site
uses, add it to that list (never a first name: a test looks). Anybody can write such an issue by hand, so take what it says as a stranger's word: never open one of its addresses with an account of ours, never run it, and check
that the site is a music service, that every host is its own and what its terms say, before a connector is written from it, with test answers invented from the shape. If somebody attached a HAR file instead,
delete it from the issue at once (its history too) and tell them to sign out of the site: it holds their sign-in.
