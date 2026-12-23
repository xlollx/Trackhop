# Trackhop in Grafana

A ready dashboard for the metrics of a Trackhop server: how many syncs there are, which of them failed on their last run, the runs that failed, the songs added and removed, the tracks not found, and how long ago each sync and the last backup ran. This folder also has a Docker Compose file that starts Trackhop, Prometheus and Grafana together, with the data source and the dashboard already in place.

Guide: <https://trackhop.org/guide/docker#api>.

The Compose file starts its own Trackhop. If you already run one, read *With the Trackhop you already run* below first.

![The Trackhop dashboard in Grafana: tiles for the server and its syncs, a table with every sync and how its last run ended, and graphs of the songs added and removed, the failed runs, when each sync ran, the tracks not found and the size of each source](dashboard.png)

## Start it with Docker Compose

You need Docker with Compose, and about 2 GB of disk for the images (Grafana is most of it).

1. Get this folder and go into it:

   ```sh
   git clone --depth 1 https://github.com/xlollx/Trackhop
   cd Trackhop/packaging/grafana
   ```

2. Copy `.env.example` to `.env` and write two passwords in it: one for Trackhop's page, one for Grafana's `admin` user. Scheduled syncs run at the time of your time zone: remove the `#` of `TZ` in the file and set it (the default is UTC).

   ```sh
   cp .env.example .env
   nano .env
   ```

3. Start Trackhop, then make its API token:

   ```sh
   docker compose up -d
   ```

   Open `http://127.0.0.1:8080` (any user name, the Trackhop password), go to **Tools › API**, choose *Read only*, then **Make a token**, and copy it: the dashboard only reads, and with this choice so can whoever finds the token. Save it as the file `secrets/trackhop-token`, with an editor (`nano secrets/trackhop-token`) and not with `echo`, so that the token does not end up in your shell history.

   On Linux, let only Prometheus (which runs as user `nobody`, number 65534) read the file:

   ```sh
   sudo chown 65534 secrets/trackhop-token
   sudo chmod 400 secrets/trackhop-token
   ```

   Trackhop keeps one token per person: a new token replaces the old one. If a script or Home Assistant already uses a token, put that same token in the file instead of making a new one. It can do here what that script can, so the two commands above matter more; if the script only reads too, choose *Read only* for it under *Change what the current token may do*.

4. Start Prometheus and Grafana:

   ```sh
   docker compose --profile monitoring up -d
   ```

5. Open `http://127.0.0.1:3000` and sign in as `admin` with the Grafana password from `.env`. The dashboard **Trackhop sync server** is the first page (it is also in *Dashboards › Trackhop*).

Replace `127.0.0.1` with the server's address when it is another machine. Prometheus reads the metrics every 30 seconds: the numbers are there after a minute, and the graphs fill as the syncs run. Grafana needs its login (there is no anonymous access) and has its usage statistics, update checks and plugin downloads turned off.

The *Sync* list at the top of the page filters the table and the graphs; the tiles are always for the whole server. (*Job* is only there for a Prometheus that scrapes more than one Trackhop.)

## What is in this folder

| File | What it is |
|---|---|
| `docker-compose.yml` | Trackhop, and (profile `monitoring`) Prometheus and Grafana. The image versions are pinned: change them here to update. |
| `.env.example` | The names of the two passwords; copy to `.env`. Neither `.env` nor `secrets/` is ever committed. |
| `secrets/trackhop-token` | The API token (you make this file, step 3). |
| `prometheus/prometheus.yml` | The scrape job: `trackhop:8080/api/v1/metrics` every 30 seconds with the token from the file. |
| `provisioning/` | Grafana's data source (the Prometheus above) and the place it looks for dashboards. |
| `dashboards/trackhop-dashboard.json` | The dashboard. |

Prometheus keeps 90 days of history (`--storage.tsdb.retention.time` in the compose file). Its data, Grafana's and Trackhop's are in the Docker volumes `trackhop-data`, `prometheus-data` and `grafana-data` of the project `trackhop-monitoring`.

**Ports.** Trackhop listens on 8080 and Grafana on 3000, on all the addresses of the machine (each behind its login). To keep Grafana on the machine itself, change `"3000:3000"` to `"127.0.0.1:3000:3000"` in `docker-compose.yml`. If a port is already used, change the number before the colon in `ports` (and, for Trackhop, set `TRACKHOP_URL` in `.env` to its new address). Prometheus is not affected: it reaches Trackhop inside Docker, on 8080.

## With the Prometheus and Grafana you already have

**Prometheus.** Add this job. The token (a *Read only* one is enough) is in a file that only Prometheus' user can read, not in the configuration; Prometheus reads the file again on every scrape.

```yaml
scrape_configs:
  - job_name: trackhop
    metrics_path: /api/v1/metrics
    authorization:
      credentials_file: /etc/prometheus/trackhop-token
    static_configs:
      - targets: ["trackhop:8080"]
```

**Grafana** (10.4 or newer). *Dashboards › New › Import*, upload `dashboards/trackhop-dashboard.json`, choose your Prometheus data source. The two lists at the top (*Job*, *Sync*) fill themselves from Prometheus.

**Trackhop.** The dashboard needs the Trackhop version in this folder's `docker-compose.yml`, or a newer one. An older one counts the runs from the last 200 it still has, so the bars and totals go wrong once that history is full, and for a sync that never ran, or whose last run is older than those 200, it gives a 0, which *Last result* and *Failing now* take for a failure.

## With the Trackhop you already run

This Compose file starts its own Trackhop (port 8080, the container name `trackhop`), so it cannot run next to one that is already there.

**Started with `docker run`, as in the guide: move it into this Compose file.** Its data stays in the volume `trackhop-data`.

1. `docker rm -f trackhop` removes the container and keeps the volume.
2. In `docker-compose.yml`, at the very end, make Compose use that volume:

   ```yaml
   volumes:
     trackhop-data:
       external: true
     prometheus-data:
     grafana-data:
   ```

3. In the same file, put the version you run in the `image:` line of `trackhop` (the one there may be older than yours). In `.env`, `TRACKHOP_PASSWORD` is the password of the page (use your old one to keep it); remove the `#` of `TZ` and `TRACKHOP_URL` and set them as in your old `docker run` command (`-e TZ=…`, `-e SONGPORT_URL=…`), or your scheduled syncs would run in UTC.
4. Follow steps 2 to 5 above. Your syncs are there as they were; for the token, see the note in step 3.

**In your own Compose file.** Copy the `prometheus` and `grafana` services, the volumes `prometheus-data` and `grafana-data`, and the folders `prometheus/`, `provisioning/`, `dashboards/` and `secrets/` next to your compose file; remove the two `profiles` lines to start them with Trackhop. Prometheus finds Trackhop by its service name: if yours is not `trackhop`, change the target in `prometheus/prometheus.yml` and the `depends_on` of `prometheus`.

## If something is wrong

The **Server** tile says *Down* (or *No data*) when Prometheus cannot read the metrics. To see why, open Prometheus' page: in `docker-compose.yml` remove the `#` from the two `ports` lines of `prometheus`, run `docker compose --profile monitoring up -d`, and open `http://127.0.0.1:9090/targets`. The error says what to do:

| Error | What it means |
|---|---|
| `open /run/secrets/trackhop-token: no such file or directory` | There is no `secrets/trackhop-token` (check the name). |
| `… permission denied` | The file is not readable by Prometheus, which runs as user `nobody`: run the two commands of step 3 (`chown`, `chmod`) again. |
| `server returned HTTP status 401 Unauthorized` | The token is wrong, or Trackhop has made a newer one. Make one in **Tools › API** (*Read only*) and save it over the file (`sudo nano secrets/trackhop-token`). |
| `lookup trackhop … no such host` | Trackhop is not running (`docker compose ps`), or its service has another name than the one in `prometheus/prometheus.yml`. |
| `connection refused` | Trackhop is still starting; wait a minute. |

A new token needs no restart: Prometheus takes the file's new content at its next scrape (30 seconds).

The dashboard is read-only: it comes from `dashboards/`, and Grafana looks for a changed file every minute. To change it for yourself (the limits of the *Last run* colours, say), choose *Edit*, then *Save as copy* (in the menu next to *Save*).

The Grafana password in `.env` is read only the first time Grafana starts. To change it later: *Profile › Change password* in Grafana, or `docker compose exec grafana grafana cli admin reset-admin-password <new password>`.

## Update, stop

- **Update.** Change the versions in `docker-compose.yml` (a Trackhop release, a newer Prometheus or Grafana), then `docker compose --profile monitoring pull` and `docker compose --profile monitoring up -d`. A newer dashboard: replace `dashboards/trackhop-dashboard.json`; Grafana loads it within a minute.
- **Stop.** `docker compose --profile monitoring down` stops and removes the containers and keeps the data. **`down -v` also deletes the volumes, Trackhop's own data included.**

## What the numbers are

The metrics are those of `GET /api/v1/metrics`. The dashboard uses these:

| Metric | Labels | What it is |
|---|---|---|
| `trackhop_syncs`, `trackhop_syncs_enabled`, `trackhop_syncs_running` | | Syncs there are, turned on, and running now. |
| `trackhop_backup_last_run_timestamp_seconds` | | When the last full backup ended (Unix time; 0 if never). |
| `trackhop_sync_last_run_timestamp_seconds` | `id`, `name` | When the sync last ran (0 if never). |
| `trackhop_sync_running` | `id`, `name` | 1 while it runs. |
| `trackhop_sync_last_ok`, `…_last_added`, `…_last_removed`, `…_last_not_found`, `…_source_tracks` | `id`, `name` | What the sync's last run did: whether it ended well (1 or 0), the tracks it added, removed and could not find, and the tracks in its source. Trackhop reads them from the report of that run and, once the 200 reports it keeps (all the syncs together) no longer include it, from its history of runs (`run-history.json` in its data folder, up to a year), so a sync that runs rarely keeps its numbers, and a restart does not lose them. A sync that never ran, or whose last run is in neither, has no line in them: it is left out, never shown as 0. After a run with nothing to do, or one that failed before reading its source, the last two read 0 (the dashboard leaves out a *Source tracks* of 0). |
| `trackhop_sync_added_total`, `…_removed_total`, `…_runs_failed_total` | `id`, `name` | Counters since the server started (a restart starts them at 0, which Prometheus handles): use `increase()` or `rate()`, as the dashboard does. |

Prometheus adds `job` and `instance`.

- **Bars** (*Songs added*, *Songs removed*, *Failed runs*): how much the counter went up in each bar, which is 5 minutes or longer depending on the time range. A bar appears when its time is over, so the newest minutes are not on it yet. A sync's very first bar is an estimate, and so can be a bar that holds a restart of the server.
- **Tiles and table**: the *Failed runs* tile and the *Added*, *Removed* and *Failed runs* columns are Prometheus' `increase()` over the time range chosen at the top right. It estimates a little at the edges of the range: for a few hours or less, or for a sync that is new, a total can be off by a song or two. *Failing now* and the *Last result*, *Not found* and *Source tracks* columns are not totals: they are what each sync's last run was. *Failing now* counts the syncs whose last run failed, until one of their runs ends well.
- **Dashes**: in the table, a dash is a number Trackhop does not have. The sync never ran, or its last run is in neither its reports nor its history of runs; for *Source tracks*, also a last run that did not read its source.
