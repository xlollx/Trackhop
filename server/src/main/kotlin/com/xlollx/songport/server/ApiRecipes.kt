package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * Tools › API › Recipes (and docs/guide/api-recipes.md, made from the same list): ready-to-copy scripts for common jobs, with
 * the API (bash and PowerShell) and the `trackhop` command. Every call, option and command in them is checked against
 * [ApiDocs.CALLS] and [Cli.COMMANDS] by ApiRecipesTest, so a script cannot name something that does not exist.
 *
 * In the scripts "§" stands for "$" (it keeps the Kotlin strings readable) and {{URL}} for the server's address.
 */
internal object ApiRecipes {
    class Recipe(val id: String, val title: String, val about: String, bash: String, powershell: String, cli: String, val warning: String? = null) {
        val bash = fix(bash)
        val powershell = fix(powershell)
        val cli = fix(cli)

        /** Its texts in the other languages. */
        val key get() = "web_recipe_" + id.replace('-', '_')
    }

    private fun fix(s: String) = s.trim().replace('§', '$')

    val BASH_SETUP = fix(
        """
export TRACKHOP_TOKEN="th_…"      # the token made in Tools › API
TH="{{URL}}/api/v1"
H="Authorization: Bearer §TRACKHOP_TOKEN"
""",
    )

    val POWERSHELL_SETUP = fix(
        """
§env:TRACKHOP_TOKEN = "th_…"      # the token made in Tools › API
§TH = "{{URL}}/api/v1"
§H = @{ Authorization = "Bearer §env:TRACKHOP_TOKEN" }
""",
    )

    val RECIPES: List<Recipe> = listOf(
        Recipe(
            "run-all", "Run every sync",
            "Starts every sync that is turned on, as the Sync all button does.",
            bash = """curl -s -X POST -H "§H" "§TH/syncs/run-all"""",
            powershell = """Invoke-RestMethod -Method Post -Headers §H "§TH/syncs/run-all"""",
            cli = "trackhop run --all --wait",
        ),
        Recipe(
            "run-group", "Run a group of syncs",
            "The syncs wearing a label, with a tag or starred (only those turned on). The lines after \"or:\" are the other ways to choose the group.",
            bash = """
curl -s -X POST -H "§H" "§TH/syncs/run?label=Gym"
# or: curl -s -X POST -H "§H" "§TH/syncs/run?tag=genre:metal"
# or: curl -s -X POST -H "§H" "§TH/syncs/run?favorite=true"
""",
            powershell = """
Invoke-RestMethod -Method Post -Headers §H "§TH/syncs/run?label=Gym"
# or: Invoke-RestMethod -Method Post -Headers §H "§TH/syncs/run?tag=genre:metal"
# or: Invoke-RestMethod -Method Post -Headers §H "§TH/syncs/run?favorite=true"
""",
            cli = """
trackhop run --label Gym --wait
# or: trackhop run --tag genre=metal --wait
# or: trackhop run --favorite --wait
""",
        ),
        Recipe(
            "ratings", "Copy the star ratings on many syncs",
            "Turns \"Copy star ratings\" on for every sync that goes to one service (here Navidrome and the other Subsonic servers: the ids are in GET /services). ratings is off, own " +
                "(the ratings set by hand) or all (those and the ones iTunes derived from the album). The command takes the syncs by name.",
            bash = """
ids=§(curl -s -H "§H" "§TH/syncs" | jq -c '[.[] | select(.target.service | startswith("subsonic")) | .id]')
curl -s -X POST -H "§H" -H "Content-Type: application/json" -d '{"syncs": '"§ids"', "ratings": "own"}' "§TH/syncs/bulk"
""",
            powershell = """
§ids = (Invoke-RestMethod -Headers §H "§TH/syncs" | Where-Object { §_.target.service -like "subsonic*" }).id
§body = @{ syncs = @(§ids); ratings = "own" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Headers §H -ContentType "application/json" -Body §body "§TH/syncs/bulk"
""",
            cli = """trackhop edit-many "Road trip" "Gym" --ratings own""",
        ),
        Recipe(
            "pause-service", "Turn off the syncs of a service",
            "Turns the schedule off for every sync that goes to one service (a holiday, a service that is down); \"enabled\": true turns them on again.",
            bash = """
ids=§(curl -s -H "§H" "§TH/syncs" | jq -c '[.[] | select(.target.service == "tidal") | .id]')
curl -s -X POST -H "§H" -H "Content-Type: application/json" -d '{"syncs": '"§ids"', "enabled": false}' "§TH/syncs/bulk"
""",
            powershell = """
§ids = (Invoke-RestMethod -Headers §H "§TH/syncs" | Where-Object { §_.target.service -eq "tidal" }).id
§body = @{ syncs = @(§ids); enabled = §false } | ConvertTo-Json
Invoke-RestMethod -Method Post -Headers §H -ContentType "application/json" -Body §body "§TH/syncs/bulk"
""",
            cli = """
trackhop edit-many "Road trip" "Gym" --off
# or: trackhop edit-many "Road trip" "Gym" --on
""",
        ),
        Recipe(
            "search-again", "Search again the songs not found",
            "A song not found is not searched again for a month. After your server rescanned its library, this forgets them for every sync that goes to it, " +
                "so the next run searches them again.",
            bash = """
for id in §(curl -s -H "§H" "§TH/syncs" | jq -r '.[] | select(.target.service == "navidrome") | .id'); do
  curl -s -X POST -H "§H" "§TH/syncs/§id/run?retryNotFound=true"
done
""",
            powershell = """
§syncs = Invoke-RestMethod -Headers §H "§TH/syncs" | Where-Object { §_.target.service -eq "navidrome" }
foreach (§s in §syncs) { Invoke-RestMethod -Method Post -Headers §H "§TH/syncs/§(§s.id)/run?retryNotFound=true" }
""",
            cli = """trackhop run "Road trip" "Gym" --retry-not-found --wait""",
        ),
        Recipe(
            "export-matches", "Export the saved matches",
            "The saved matches (or only the songs not found) as a CSV file, one row per song and target service. kind is all, chosen, automatic, not_found or ignored; " +
                "to narrows it to one target service.",
            bash = """curl -s -H "§H" -o not-found.csv "§TH/matches/export?kind=not_found&to=tidal"""",
            powershell = """Invoke-RestMethod -Headers §H -OutFile not-found.csv "§TH/matches/export?kind=not_found&to=tidal"""",
            cli = "trackhop export-matches not-found.csv --kind not_found --to tidal",
        ),
        Recipe(
            "wanted-lidarr", "The Wanted list for Lidarr (and others)",
            "What your syncs could not find on your own server (Missing on my server). format=lidarr is Lidarr's Custom List: the artists with a MusicBrainz id. " +
                "Lidarr itself fetches it with the key shown on Tools › Missing on my server, with no token. The same list as CSV, only the last week's.",
            bash = """
curl -s -H "§H" -o lidarr-list.json "§TH/wanted?format=lidarr"
curl -s -H "§H" -o wanted-week.csv "§TH/wanted?format=csv&since=7d"
""",
            powershell = """
Invoke-RestMethod -Headers §H -OutFile lidarr-list.json "§TH/wanted?format=lidarr"
Invoke-RestMethod -Headers §H -OutFile wanted-week.csv "§TH/wanted?format=csv&since=7d"
""",
            cli = """
trackhop wanted --format lidarr > lidarr-list.json
trackhop wanted --format csv --since 7d > wanted-week.csv
""",
        ),
        Recipe(
            "wanted-playlist", "Songs found nowhere, as a playlist",
            "The songs not found by any of your syncs, those missing on one service, saved as a File playlist to sync on to any service.",
            bash = """curl -s -X POST -H "§H" -H "Content-Type: application/json" -d '{"name": "Not found anywhere", "scope": "all", "on": "spotify"}' "§TH/wanted/file-playlist"""",
            powershell = """
§body = @{ name = "Not found anywhere"; scope = "all"; on = "spotify" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Headers §H -ContentType "application/json" -Body §body "§TH/wanted/file-playlist"
""",
            cli = """trackhop wanted --everywhere --missing-on spotify --save-as "Not found anywhere"""",
        ),
        Recipe(
            "backup", "A nightly backup",
            "Backs up every playlist as dated files (a background task) and saves the set-up (syncs, settings, chosen matches) as one .trackhop file. " +
                "Put it in cron or Task Scheduler; with Docker the command runs as shown in the comment.",
            bash = """
curl -s -X POST -H "§H" "§TH/backup"
curl -s -H "§H" -o "trackhop-§(date +%F).trackhop" "§TH/config"
""",
            powershell = """
Invoke-RestMethod -Method Post -Headers §H "§TH/backup"
Invoke-RestMethod -Headers §H -OutFile "trackhop-§(Get-Date -Format yyyy-MM-dd).trackhop" "§TH/config"
""",
            cli = """
# cron, every night at 03:00, with Docker: 0 3 * * * docker exec trackhop trackhop backup --wait
trackhop backup --wait
trackhop config set-up.trackhop
""",
        ),
        Recipe(
            "copies", "Copies before big syncs",
            "Before a sync that adds or removes many songs, Trackhop saves the destination's playlists. This lists the copies, shows what restoring the newest would do " +
                "(nothing changes), and, after \"or:\", restores it (only additions) or keeps 5 copies of each service.",
            bash = """
curl -s -H "§H" "§TH/copies" | jq '.copies[] | {id, serviceName, takenAt, reason}'
id=§(curl -s -H "§H" "§TH/copies" | jq -r '.copies[0].id')
curl -s -H "§H" "§TH/copies/§id"
# or: curl -s -X POST -H "§H" "§TH/copies/§id/restore"
# or: curl -s -X PATCH -H "§H" -H "Content-Type: application/json" -d '{"keep": 5}' "§TH/copies"
""",
            powershell = """
(Invoke-RestMethod -Headers §H "§TH/copies").copies | Select-Object id, serviceName, takenAt, reason
§id = (Invoke-RestMethod -Headers §H "§TH/copies").copies[0].id
Invoke-RestMethod -Headers §H "§TH/copies/§id"
# or: Invoke-RestMethod -Method Post -Headers §H "§TH/copies/§id/restore"
# or: Invoke-RestMethod -Method Patch -Headers §H -ContentType "application/json" -Body '{"keep": 5}' "§TH/copies"
""",
            cli = """
trackhop copies
trackhop copies show <copy>
# or: trackhop copies restore <copy> --wait
# or: trackhop copies keep 5
""",
        ),
        Recipe(
            "reset", "Start from scratch",
            "Saves the set-up, then deletes everything in Trackhop's data folder (syncs, settings, sign-ins, files, log) and stops Trackhop. " +
                "The call is accepted only from the same computer (127.0.0.1, not through a proxy), on a Trackhop for one person.",
            warning = "This cannot be undone. Keep the saved file: it brings your syncs back (Tools › Backup & restore), but not your sign-ins.",
            bash = """
curl -s -H "§H" -o before-reset.trackhop "§TH/config"
curl -s -X POST -H "§H" -H "Content-Type: application/json" -d '{"confirm": "RESET"}' "§TH/reset"
""",
            powershell = """
Invoke-RestMethod -Headers §H -OutFile before-reset.trackhop "§TH/config"
Invoke-RestMethod -Method Post -Headers §H -ContentType "application/json" -Body '{"confirm": "RESET"}' "§TH/reset"
""",
            cli = "trackhop reset --backup before-reset.trackhop --yes",
        ),
    )

    fun withUrl(script: String, url: String) = script.replace("{{URL}}", url)

    /** docs/guide/api-recipes.md, made from the list (ApiRecipesTest keeps the file as this). */
    fun markdown(url: String): String = buildString {
        append(
            """
            ---
            title: Scripts for the Trackhop API and command (recipes)
            description: Ready-to-copy bash and PowerShell scripts for common Trackhop jobs, with the API or the trackhop command - run every sync, copy star ratings on many syncs, export the saved matches, the Wanted list for Lidarr, a nightly backup. Free and open source.
            ---

            # Recipes: scripts for common jobs

            Ready-to-copy scripts for the jobs people ask for most, with the [API](docker#api) (bash with `curl` and `jq`,
            or PowerShell) and with the [`trackhop` command](cli). On your own server, **Tools › API › Recipes** shows
            the same scripts with your server's address already in them.

            Every call and command here is checked against the real API and command by Trackhop's tests, so a recipe
            cannot name something that does not exist.

            ## Before you start

            Make a token in **Tools › API** (it is shown once). Paste it, and your server's address, at the top of the script:

            **Bash**

            """.trimIndent(),
        )
        append("\n```bash\n${withUrl(BASH_SETUP, url)}\n```\n\n**PowerShell**\n\n```powershell\n${withUrl(POWERSHELL_SETUP, url)}\n```\n\n")
        append(
            "The token is as good as your password for Trackhop: keep it out of files you share. The `trackhop` command needs\n" +
                "no token on the same computer or inside the container (`docker exec trackhop trackhop …`).\n",
        )
        for (r in RECIPES) {
            append("\n## ${r.title}\n\n${r.about}\n\n")
            r.warning?.let { append("> **Careful.** $it\n\n") }
            append("**Bash**\n\n```bash\n${withUrl(r.bash, url)}\n```\n\n")
            append("**PowerShell**\n\n```powershell\n${withUrl(r.powershell, url)}\n```\n\n")
            append("**The `trackhop` command**\n\n```bash\n${r.cli}\n```\n")
        }
    }
}

/** Tools › API › Recipes. The scripts are the same for everyone; what is said around them is in the page's language (web_recipe_…). */
internal fun Web.apiRecipesPage(r: Web.Req) {
    val title = tx("web_recipes_title")
    if (!env.may(Permissions.API)) return send(r.ex, 403, page(title, NOT_ALLOWED))
    val url = env.baseUrl.trimEnd('/')
    fun block(label: String, text: String) =
        """<div class="wt-copy"><b>$label</b> <button type="button" class="secondary" onclick="var t=this.parentNode.nextElementSibling.textContent;(navigator.clipboard?navigator.clipboard.writeText(t):Promise.reject()).catch(function(){});this.textContent=this.dataset.done" data-done="${th("setup_copied")}">${th("setup_copy")}</button></div><pre>${h(ApiRecipes.withUrl(text, url))}</pre>"""
    val body = StringBuilder()
    body.append(
        """<div class="card wt-t1"><p>${th("web_recipes_intro", h(url))} <a href="https://trackhop.org/guide/api-recipes">${th("web_recipes_guide")}</a></p>""" +
            block(th("web_recipes_start", "Bash"), ApiRecipes.BASH_SETUP) + block(th("web_recipes_start", "PowerShell"), ApiRecipes.POWERSHELL_SETUP) + """</div><div class="card wt-l">""",
    )
    for (rec in ApiRecipes.RECIPES) {
        body.append("""<details id="${h(rec.id)}"><summary class="wt-s wt-e"><span><b>${h(said(rec.title, rec.key))}</b><small>${h(said(rec.about, rec.key + "_about"))}</small></span></summary><div class="wt-in">""")
        rec.warning?.let { body.append("""<p class="warn">${th("web_recipes_careful")} ${h(said(it, rec.key + "_warning"))}</p>""") }
        body.append(block("Bash", rec.bash) + block("PowerShell", rec.powershell) + block(th("web_recipes_command"), rec.cli) + "</div></details>")
    }
    // The recipe an address names ("#id") is open.
    body.append("""</div><script>(function(){function o(){var d=document.getElementById(location.hash.slice(1));if(d&&d.tagName==='DETAILS'){d.open=true;d.scrollIntoView()}}o();addEventListener('hashchange',o)})()</script>""")
    send(r.ex, 200, page(title, ToolLook.look(body.toString()), back = "/tools/api"))
}
