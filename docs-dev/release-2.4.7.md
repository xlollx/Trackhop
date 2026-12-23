# Trackhop 2.4.7: a small correction release, if it is wanted

Nothing here is in place: no version number is changed and no note is in the folders the stores read. The
branch is `hotfix-247`, on `main` (2.4.6 as released, and changes to the site since).

## What it holds

| | What was wrong in 2.4.6 | Now |
|---|---|---|
| A sync at a time of day (since 1.7.3; phone, Desktop and Docker) | A new one never started by itself: it waited for a first run by hand. One handed over from the phone to a server ran nowhere | It starts at its first time after it is made, turned on or given another time. One saved by 2.4.6 that never ran starts at its next time after the update, not at once |
| Two playlists kept equal (two-way with removals, multi sync) | A song Trackhop had just added, which the service lists only later, was taken as removed there, and left every playlist | After adding, the playlist is read back once; a song not shown yet counts as removed only after it has been shown |
| A playlist made by a tool (new, merged, copied, *Continue*) | When the service refused some songs of a block, the others went in twice; at a limit it went on asking | Each song goes in once and is counted once; a limit stops, and the songs left are listed |
| Desktop and Docker, *Unplayable tracks* | A song with no sure replacement had *Remove it* chosen beforehand | *Leave it* is chosen; nothing is removed unless you choose it |
| Release builds | R8 made two different files from the same code, at random: F-Droid could refuse the release | The same bytes every time, and the release stops when a second build differs |

A song Trackhop added that the service has not shown yet, and that the user removes before a later run has
seen it, stays on the other playlists: Trackhop cannot tell the two apart, and keeps the song.

After the update, syncs that the user set to a time and never saw run will run. It is what they asked for, but
some may have forgotten them, so every text says it.

## What's new and Google Play

The same text for both: `fastlane/metadata/android/<language>/changelogs/209.txt` and
`play/whatsnew/209/whatsnew-<language>`. *Unplayable tracks* is of Desktop and Docker only, so it is not named.

**en-US**

> Trackhop 2.4.7. A new sync set for a time of day now starts by itself: before, it waited until you ran it once by hand. Syncs that never ran start at their next set time after the update. Also fixed: in a two-way sync, a song Trackhop has just added is no longer removed from your other playlists when the service takes a while to show it; a playlist made with a tool no longer gets songs twice when the service refuses some.

**it-IT**

> Trackhop 2.4.7. Una nuova sync impostata a un orario ora parte da sola: prima aspettava che la avviassi una volta a mano. Le sync mai partite iniziano al loro prossimo orario dopo l'aggiornamento. Corretto anche: in una sync bidirezionale, un brano appena aggiunto da Trackhop non viene più tolto dalle altre playlist se il servizio tarda a mostrarlo; una playlist creata con uno strumento non riceve più brani doppi se il servizio ne rifiuta alcuni.

**de-DE**

> Trackhop 2.4.7. Ein neuer Sync mit fester Uhrzeit startet jetzt von selbst; bisher wartete er, bis du ihn einmal von Hand gestartet hast. Syncs, die noch nie liefen, starten nach dem Update zu ihrer nächsten Uhrzeit. Auch behoben: Beim beidseitigen Sync wird ein gerade hinzugefügter Titel nicht mehr aus den anderen Playlists entfernt, wenn der Dienst ihn später anzeigt; mit einem Werkzeug erstellte Playlists erhalten Titel nicht mehr doppelt.

**es-ES**

> Trackhop 2.4.7. Una sincronización nueva con hora fija ya empieza sola: antes esperaba a que la ejecutaras una vez a mano. Las que nunca se ejecutaron empiezan a su próxima hora tras la actualización. También: en una sincronización bidireccional, una canción que Trackhop acaba de añadir ya no se quita de tus otras playlists si el servicio tarda en mostrarla; una playlist creada con una herramienta ya no recibe canciones repetidas.

**fr-FR**

> Trackhop 2.4.7. Une nouvelle sync réglée à une heure précise démarre maintenant toute seule : avant, elle attendait que tu la lances une fois à la main. Celles qui n'ont jamais tourné démarrent à leur prochaine heure après la mise à jour. Aussi : dans une sync bidirectionnelle, un titre tout juste ajouté n'est plus retiré de tes autres playlists si le service tarde à l'afficher ; une playlist créée avec un outil n'a plus de titres en double.

**pt-BR**

> Trackhop 2.4.7. Uma nova sincronização com horário marcado agora começa sozinha: antes, esperava você executá-la uma vez à mão. As que nunca rodaram começam no próximo horário delas após a atualização. Também: em uma sincronização bidirecional, uma música que o Trackhop acabou de adicionar não é mais removida das suas outras playlists se o serviço demora a mostrá-la; uma playlist criada com uma ferramenta não recebe mais músicas repetidas.

**pl-PL**

> Trackhop 2.4.7. Nowa synchronizacja o ustalonej godzinie rusza teraz sama: wcześniej czekała, aż uruchomisz ją raz ręcznie. Te, które jeszcze nigdy nie ruszyły, zaczną o swojej najbliższej godzinie po aktualizacji. Poprawiono też: w synchronizacji dwukierunkowej utwór właśnie dodany przez Trackhop nie znika z pozostałych playlist, gdy serwis pokazuje go z opóźnieniem; playlista utworzona narzędziem nie dostaje utworów dwa razy.

**ru-RU**

> Trackhop 2.4.7. Новая синхронизация, назначенная на определённое время, теперь запускается сама: раньше её нужно было один раз запустить вручную. Те, что ещё ни разу не запускались, начнут в своё ближайшее время после обновления. Также исправлено: при двусторонней синхронизации только что добавленный трек не удаляется из других плейлистов, если сервис показывает его с задержкой; в плейлист, созданный инструментом, треки не попадают дважды.

**tr-TR**

> Trackhop 2.4.7. Belirli bir saate ayarlanan yeni senkronizasyon artık kendiliğinden başlıyor; önceden bir kez elle çalıştırılmayı bekliyordu. Hiç çalışmamış olanlar, güncellemeden sonraki ilk saatlerinde başlar. Ayrıca: çift yönlü senkronizasyonda yeni eklenen bir şarkı, servis onu geç gösterdiğinde artık diğer çalma listelerinden kaldırılmıyor; bir araçla oluşturulan çalma listesine şarkılar iki kez eklenmiyor.

**ja-JP**

> Trackhop 2.4.7。時刻を指定した新しい同期が、自動で始まるようになりました。これまでは、一度手動で実行するまで始まりませんでした。まだ一度も実行されていない同期は、アップデート後の次の指定時刻に始まります。ほかの修正：双方向の同期で、追加したばかりの曲がサービスにすぐ表示されなくても、ほかのプレイリストから削除されなくなりました。ツールで作ったプレイリストに曲が二重に追加されることもなくなりました。

**ko-KR**

> Trackhop 2.4.7. 시간을 정해 둔 새 동기화가 이제 저절로 시작돼요. 전에는 직접 한 번 실행하기 전까지 시작되지 않았어요. 아직 한 번도 실행되지 않은 동기화는 업데이트 후 다음 예정 시간에 시작돼요. 그 밖의 수정: 양방향 동기화에서 방금 추가한 곡이 서비스에 늦게 표시되어도 다른 플레이리스트에서 삭제되지 않아요. 도구로 만든 플레이리스트에 곡이 두 번 추가되지 않아요.

**zh-CN**

> Trackhop 2.4.7。设定了时间的新同步现在会自动开始；以前需要先手动运行一次才会开始。从未运行过的同步会在更新后的下一个设定时间开始。其他修复：在双向同步中，刚添加的歌曲如果较晚才在服务上显示，不会再从你的其他歌单中移除；用工具创建的歌单不会再重复添加歌曲。

## `server/CHANGELOG.md` (English, Desktop and Docker)

> ## 2.4.7
>
> Released with the app's 2.4.7. Fixes only: scripts, API calls and files of earlier versions go on working.
>
> - **A new sync at a time of day starts by itself.** One set for "daily at 07:30" or for chosen days waited for a first run by hand and never started without it, on the phone, on Desktop and in Docker. So did one handed over from the phone, which then ran nowhere. Syncs that are still waiting begin at their next chosen time after the update, not all at once.
> - **Playlists kept equal** (two-way with removals, multi syncs): a song Trackhop has just added, and the service shows only later, is no longer taken as removed there, which took it off every playlist. After adding, the playlist is read back once.
> - **Playlists made by a tool**: when a service refuses some songs of a block, the others no longer go in twice; when it asks for a pause, adding stops and the songs left are listed.
> - **Unplayable tracks**: a song without a sure replacement is left as it is unless you choose *Remove it*.

## What the change of numbers touches

By hand, in the release's pull request:

- `android/app/build.gradle`: `versionCode 208` to `209`, `versionName "2.4.6"` to `"2.4.7"`.
- `server/VERSION`: `2.4.6` to `2.4.7`; `server/CHANGELOG.md`: the section above.
- `fastlane/metadata/android/*/changelogs/209.txt` and `play/whatsnew/209/whatsnew-*`: the twelve texts above
  (`scripts/check_play_notes.py` checks the second on the pull request).
- `docs/guide/versions.md`: the latest version, by name.

By the workflows, after the release: the download links and version in `README.md`, `docs/_includes/home.html`
and `docs/guide/desktop.md`, `docs/_data/releases.json`, and the self-hosted packages under `packaging/`.

Then `main` goes into `win/next-250`: 2.5.0 must take a `versionCode` above 209.

**Trackhop Bridge: no release needed.** It has neither the sync engine nor the tools: it only carries out
single requests, and already answers which songs of a block were refused. 2.4.7 works with Bridge 1.15.6.
