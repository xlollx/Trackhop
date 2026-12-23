# Trackhop with an updater

Trackhop in Docker, and, only when you ask for it, a second container beside it: the **updater**. It installs a new version of Trackhop at night, or when you press **Update now** in *Settings › Updates*, and it touches nothing else on your machine.

Trackhop never updates itself, and it never gets the Docker socket (that would be root on your machine): the updater has it, and Trackhop only asks the updater, with a token.

Guide: <https://trackhop.org/guide/docker#update>.

This Compose file starts its own Trackhop. If you already run one, read *With the Trackhop you already run* below first.

## Start it with Docker Compose

You need Docker with Compose.

1. Get this folder and go into it:

   ```sh
   git clone --depth 1 https://github.com/xlollx/Trackhop
   cd Trackhop/packaging/autoupdate
   ```

2. Copy `.env.example` to `.env` and write a password in it (Trackhop's page: any user name, this password). Remove the `#` of `TZ` and set your time zone: the updater's schedule is in it (the default is UTC).

   ```sh
   cp .env.example .env
   nano .env
   ```

3. Make the updater's token, a long random text that only Trackhop and the updater know:

   ```sh
   openssl rand -hex 32 > secrets/updater-token
   ```

4. Start both:

   ```sh
   docker compose --profile autoupdate up -d
   ```

   Without `--profile autoupdate` only Trackhop starts, and the token is not needed.

5. Look at the updater's log:

   ```sh
   docker logs trackhop-updater
   ```

   It says which containers it looks at (`scope=trackhop`), when it runs next, and that its HTTP API is enabled.

6. For the button, open Trackhop (`http://127.0.0.1:8080`), go to **Settings › Updates › Set up one-click update**, write the address `http://trackhop-updater:8080` and the token (`cat secrets/updater-token`), and save. From then on, when a new version is out, the card has **Update now**.

## What it does

- **At night**: every day at 04:30 (your time zone) the updater looks at the registry. If `ghcr.io/xlollx/trackhop:latest` is a new image, it pulls it, stops Trackhop (it has 30 seconds to finish), starts it again with the same settings and the same data volume, and deletes the old image. A sync that is running at that moment stops with it: one you started by hand is said to be interrupted when Trackhop is back, a scheduled one runs again at its next time. Change the time with `TRACKHOP_UPDATE_SCHEDULE` in `.env`: six fields, second first (`0 30 4 * * *`), in your time zone; a minute other than 0 is kinder to the registry.
- **Only on a click**: `TRACKHOP_UPDATE_AUTOMATIC=false` in `.env` turns the night schedule off. The updater then installs a new version only when asked: the button, `trackhop update --now`, or `POST /api/v1/updates/now`.
- **Only Trackhop**: the updater looks at the containers that have the label `com.centurylinklabs.watchtower.enable=true` and the scope `trackhop`, and nothing else. Other containers on the machine are never stopped, pulled or removed. It does not update itself.

What it does not do: it does not read your music, your syncs or Trackhop's data, and it listens on no port of your machine: Trackhop reaches it by its name, `trackhop-updater`, inside this project's network, and every call needs the token.

## The Docker socket

To replace a container, the updater needs the Docker socket, `/var/run/docker.sock`, and that is root on your machine, in effect: whatever runs there can start any container with access to everything. The socket is given to this one container, which runs a pinned, public program and publishes no port. If that is not a risk you want, do not use the profile: update by hand (`docker compose pull && docker compose up -d`), or pin a version tag and update when you choose.

Docker with its socket somewhere else (rootless Docker, Podman): change `source:` of the socket in `docker-compose.yml`. Without a socket there, `docker compose` stops with *bind source path does not exist* and makes no folder in its place.

## Which updater

[Watchtower](https://github.com/containrrr/watchtower), the best known one, was archived by its owner on 17 December 2025 and its last release (1.7.1, 2023) fails with Docker Engine 29 (*client version 1.25 is too old*). This kit uses the fork that carries it on, [nicholas-fedor/watchtower](https://watchtower.nickfedor.com/) (not endorsed by the original authors), at version 1.25.0 pinned by its digest, so it only changes when you change it.

### Updating the updater

Take a newer version from the fork's [releases](https://github.com/nicholas-fedor/watchtower/releases), read its notes, and get its digest:

```sh
docker buildx imagetools inspect ghcr.io/nicholas-fedor/watchtower:<version>   # the Digest: line
```

Put `image: ghcr.io/nicholas-fedor/watchtower:<version>@sha256:<digest>` in `docker-compose.yml` and run `docker compose --profile autoupdate up -d`.

## With the Trackhop you already run

Do not start this file's own Trackhop beside yours (both would be called `trackhop`). Add the two things to your own compose file instead, as the guide shows: [Update automatically](https://trackhop.org/guide/docker#update-automatically). In short: the two labels on your Trackhop service, the `trackhop-updater` service and the `secrets:` block of this file's `docker-compose.yml`, and the token file.

## What is in this folder

| File | What it is |
|---|---|
| `docker-compose.yml` | Trackhop, and (profile `autoupdate`) its updater. The updater's image is pinned by version and digest. |
| `.env.example` | The names of the settings; copy to `.env`. Neither `.env` nor `secrets/` is ever committed. |
| `secrets/updater-token` | The updater's token (you make this file, step 3). |

## If something is wrong

| You see | It means |
|---|---|
| `secret file ... does not exist`, `bind source path does not exist: .../updater-token` | Step 3 was not done: make `secrets/updater-token`. |
| `bind source path does not exist: /var/run/docker.sock` | Docker's socket is elsewhere: see *The Docker socket*. |
| In Trackhop: *cannot reach the updater* | The updater is not running (`docker ps`), or it is not in the same Docker network as Trackhop (the same compose project), or the address is not `http://trackhop-updater:8080`. |
| In Trackhop: *refused the token* | The token in Settings is not the one in `secrets/updater-token` (it is read when the updater starts: after changing the file, `docker compose --profile autoupdate up -d --force-recreate trackhop-updater`). |
| In Trackhop: *has no update call* | The updater runs without `WATCHTOWER_HTTP_API_ENDPOINTS: update`, or the address is another program's. |
| *Update asked*, and Trackhop does not restart | Look at `docker logs trackhop-updater`: it says if it found no new image, or why it could not pull it. |
