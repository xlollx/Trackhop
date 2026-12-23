# Trackhop 2.5.0: the texts, ready to paste

App 2.5.0 (versionCode 209), server 2.5.0, Bridge 1.15.7 (73). Written on 23 December out of the code of
`win/next-250` (checked again at a551923be, which has `queue-250` in) and of the branches still to be merged. Already files on this branch: `play/whatsnew/209/`
(Google Play and AppGallery) and `fastlane/metadata/android/*/changelogs/209.txt` (F-Droid, the site and the
automatic Telegram post for the app). The rest is here, because other branches edit those files.

Plugins and *Report a problem* are off in 2.5.0: no text here names them. Keep it so.

## 1. If a branch does not go in, take these lines out

| Branch | What to take out |
|---|---|
| `equal-sync-ui` | "Multi syncs in plain words" everywhere (the first sentence of the 24 note files too), the What's new item already on that branch, five bullets of the server's list, checks 3 and 4, line 2 of the approval text |
| `queue-250b` | Unplayable tracks (two bullets), A playlist made by a tool, Shared playlists sooner, the item `whats_new_25_shared` |
| `yandex-music` | the last sentences of the 12 fastlane files, the item `whats_new_25_yandex`, its bullet or paragraph in the server's list, the GitHub notes and the Telegram message, the thanks, line 6 of the approval text |
| `server-iphone` | "The page on an iPhone" |

`fdroid-repro` changes nothing people see: no text.

## 2. What's new in the app

The item about multi syncs is already on `equal-sync-ui`. These go after it, in `Release("2.5", …)` of
`WhatsNew.kt` (its icons and colours are all in use there already):

```kotlin
Item(Icons.Filled.Autorenew, JobColor.RED, R.string.whats_new_25_resume_title, R.string.whats_new_25_resume_body),
Item(Icons.Filled.Speed, JobColor.BLUE, R.string.whats_new_25_faster_title, R.string.whats_new_25_faster_body),
Item(Icons.Filled.Groups, JobColor.PURPLE, R.string.whats_new_25_shared_title, R.string.whats_new_25_shared_body),
```

Strings, at the end of each `android/app/src/main/res/<folder>/strings.xml`:

`values`

```xml
    <string name="whats_new_25_resume_title">Long copies to YouTube go on by themselves</string>
    <string name="whats_new_25_resume_body">When YouTube\'s daily limit stops a copy, Trackhop goes on after the limit renews, every day, until it is done. The sync\'s card says when, and has a button to turn that off.</string>
    <string name="whats_new_25_faster_title">Multi syncs take less time</string>
    <string name="whats_new_25_faster_body">Up to three services are updated at the same time, so a slow one no longer keeps the others waiting. Stop on the card now stops the whole multi sync.</string>
    <string name="whats_new_25_shared_title">New songs in shared playlists sooner</string>
    <string name="whats_new_25_shared_body">If your group uses a channel or a Trackhop server, songs the others send are looked for every hour, no longer every six.</string>
```

`values-it`

```xml
    <string name="whats_new_25_resume_title">Le copie lunghe su YouTube continuano da sole</string>
    <string name="whats_new_25_resume_body">Quando il limite giornaliero di YouTube ferma una copia, Trackhop continua dopo il rinnovo del limite, ogni giorno, finché non è finita. La scheda della sync dice quando, e ha un pulsante per non farlo.</string>
    <string name="whats_new_25_faster_title">Sync multiple in meno tempo</string>
    <string name="whats_new_25_faster_body">Fino a tre servizi si aggiornano insieme, così uno lento non fa più aspettare gli altri. Interrompi, sulla scheda, ora ferma tutta la sync multipla.</string>
    <string name="whats_new_25_shared_title">Brani nuovi prima nelle playlist condivise</string>
    <string name="whats_new_25_shared_body">Se il tuo gruppo usa un canale o un server Trackhop, i brani mandati dagli altri si cercano ogni ora, non più ogni sei.</string>
```

`values-de`

```xml
    <string name="whats_new_25_resume_title">Lange Kopien zu YouTube gehen von selbst weiter</string>
    <string name="whats_new_25_resume_body">Wenn das Tageslimit von YouTube eine Kopie stoppt, macht Trackhop nach der Erneuerung weiter, jeden Tag, bis sie fertig ist. Die Karte des Syncs sagt, wann, und hat eine Taste, um das auszuschalten.</string>
    <string name="whats_new_25_faster_title">Multi-Syncs brauchen weniger Zeit</string>
    <string name="whats_new_25_faster_body">Bis zu drei Dienste werden gleichzeitig aktualisiert, so hält ein langsamer die anderen nicht mehr auf. Abbrechen auf der Karte stoppt jetzt den ganzen Multi-Sync.</string>
    <string name="whats_new_25_shared_title">Neue Titel in geteilten Playlists früher</string>
    <string name="whats_new_25_shared_body">Nutzt deine Gruppe einen Kanal oder einen Trackhop-Server, wird jede Stunde nach Titeln der anderen gesucht, nicht mehr alle sechs.</string>
```

`values-es`

```xml
    <string name="whats_new_25_resume_title">Las copias largas a YouTube continúan solas</string>
    <string name="whats_new_25_resume_body">Cuando el límite diario de YouTube detiene una copia, Trackhop continúa cuando el límite se renueva, cada día, hasta terminarla. La tarjeta dice cuándo y tiene un botón para desactivarlo.</string>
    <string name="whats_new_25_faster_title">Sincronizaciones múltiples en menos tiempo</string>
    <string name="whats_new_25_faster_body">Hasta tres servicios se actualizan a la vez, así que uno lento ya no hace esperar a los demás. Detener en la tarjeta detiene ahora toda la sincronización múltiple.</string>
    <string name="whats_new_25_shared_title">Canciones nuevas antes en las playlists compartidas</string>
    <string name="whats_new_25_shared_body">Si tu grupo usa un canal o un servidor Trackhop, las canciones que envían los demás se buscan cada hora, ya no cada seis.</string>
```

`values-fr`

```xml
    <string name="whats_new_25_resume_title">Les longues copies vers YouTube continuent toutes seules</string>
    <string name="whats_new_25_resume_body">Quand la limite du jour de YouTube arrête une copie, Trackhop continue une fois la limite renouvelée, chaque jour, jusqu\'au bout. La carte de la sync dit quand, avec un bouton pour ne pas le faire.</string>
    <string name="whats_new_25_faster_title">Syncs multiples plus rapides</string>
    <string name="whats_new_25_faster_body">Jusqu\'à trois services sont mis à jour en même temps : un service lent ne fait plus attendre les autres. Arrêter, sur la carte, vaut maintenant pour toute la sync multiple.</string>
    <string name="whats_new_25_shared_title">Nouveaux titres plus tôt dans les playlists partagées</string>
    <string name="whats_new_25_shared_body">Si ton groupe passe par un canal ou un serveur Trackhop, les titres envoyés par les autres sont cherchés toutes les heures, et non plus toutes les six heures.</string>
```

`values-pt-rBR`

```xml
    <string name="whats_new_25_resume_title">Cópias longas para o YouTube continuam sozinhas</string>
    <string name="whats_new_25_resume_body">Quando o limite diário do YouTube para uma cópia, o Trackhop continua depois que o limite se renova, todos os dias, até terminar. O cartão da sincronização diz quando e tem um botão para desativar.</string>
    <string name="whats_new_25_faster_title">Sincronizações múltiplas em menos tempo</string>
    <string name="whats_new_25_faster_body">Até três serviços são atualizados ao mesmo tempo, então um lento não faz mais os outros esperarem. Parar no cartão agora para toda a sincronização múltipla.</string>
    <string name="whats_new_25_shared_title">Músicas novas mais cedo nas playlists compartilhadas</string>
    <string name="whats_new_25_shared_body">Se o seu grupo usa um canal ou um servidor Trackhop, as músicas enviadas pelos outros são procuradas a cada hora, não mais a cada seis.</string>
```

`values-pl`

```xml
    <string name="whats_new_25_resume_title">Długie kopie do YouTube same ruszają dalej</string>
    <string name="whats_new_25_resume_body">Gdy dzienny limit YouTube zatrzyma kopię, Trackhop kontynuuje po odnowieniu limitu, codziennie, aż będzie gotowa. Karta synchronizacji mówi, kiedy, i ma przycisk, by to wyłączyć.</string>
    <string name="whats_new_25_faster_title">Synchronizacje wielokrotne trwają krócej</string>
    <string name="whats_new_25_faster_body">Do trzech serwisów aktualizuje się jednocześnie, więc wolny nie każe już czekać pozostałym. Zatrzymaj na karcie zatrzymuje teraz całą synchronizację wielokrotną.</string>
    <string name="whats_new_25_shared_title">Nowe utwory szybciej we wspólnych playlistach</string>
    <string name="whats_new_25_shared_body">Jeśli twoja grupa korzysta z kanału lub serwera Trackhop, utwory od innych są sprawdzane co godzinę, a nie co sześć.</string>
```

`values-ru`

```xml
    <string name="whats_new_25_resume_title">Долгие копии в YouTube продолжаются сами</string>
    <string name="whats_new_25_resume_body">Если дневной лимит YouTube остановил копирование, Trackhop продолжит после обновления лимита, каждый день, пока не закончит. На карточке синхронизации видно когда, и там есть кнопка, чтобы это отключить.</string>
    <string name="whats_new_25_faster_title">Мультисинхронизации идут быстрее</string>
    <string name="whats_new_25_faster_body">До трёх сервисов обновляются одновременно, и медленный больше не задерживает остальные. «Остановить» на карточке теперь останавливает всю мультисинхронизацию.</string>
    <string name="whats_new_25_shared_title">Новые треки в общих плейлистах раньше</string>
    <string name="whats_new_25_shared_body">Если ваша группа использует канал или сервер Trackhop, треки от других участников проверяются каждый час, а не каждые шесть.</string>
```

`values-tr`

```xml
    <string name="whats_new_25_resume_title">YouTube\'a uzun kopyalar kendiliğinden devam ediyor</string>
    <string name="whats_new_25_resume_body">YouTube\'un günlük sınırı bir kopyayı durdurursa Trackhop, sınır yenilenince her gün, bitene kadar devam eder. Senkronizasyonun kartı ne zaman olduğunu söyler ve bunu kapatan bir düğmesi vardır.</string>
    <string name="whats_new_25_faster_title">Çoklu senkronizasyonlar daha kısa sürüyor</string>
    <string name="whats_new_25_faster_body">Aynı anda en fazla üç servis güncellenir, yavaş olan artık diğerlerini bekletmez. Karttaki Durdur artık çoklu senkronizasyonun tamamını durdurur.</string>
    <string name="whats_new_25_shared_title">Ortak çalma listelerinde yeni şarkılar daha erken</string>
    <string name="whats_new_25_shared_body">Grubun bir kanal ya da Trackhop sunucusu kullanıyorsa diğerlerinin gönderdiği şarkılara artık altı saatte bir değil, her saat bakılır.</string>
```

`values-ja`

```xml
    <string name="whats_new_25_resume_title">YouTube への長いコピーが自動で続きます</string>
    <string name="whats_new_25_resume_body">YouTube の 1 日の上限でコピーが止まると、Trackhop は上限が更新されたあと、終わるまで毎日続きを行います。いつ再開するかは同期のカードに表示され、オフにするボタンもあります。</string>
    <string name="whats_new_25_faster_title">マルチ同期の時間を短縮</string>
    <string name="whats_new_25_faster_body">最大 3 つのサービスを同時に更新するので、遅いサービスがほかを待たせません。カードの停止は、マルチ同期全体を止めるようになりました。</string>
    <string name="whats_new_25_shared_title">共有プレイリストの新しい曲がより早く</string>
    <string name="whats_new_25_shared_body">グループがチャンネルか Trackhop サーバーを使っている場合、ほかの人が送った曲を 6 時間ごとではなく 1 時間ごとに確認します。</string>
```

`values-ko`

```xml
    <string name="whats_new_25_resume_title">YouTube로의 긴 복사가 자동으로 이어져요</string>
    <string name="whats_new_25_resume_body">YouTube 일일 한도로 복사가 멈추면, 한도가 갱신된 뒤 Trackhop이 끝날 때까지 매일 이어서 진행해요. 언제 이어지는지는 동기화 카드에 나오고, 끄는 버튼도 있어요.</string>
    <string name="whats_new_25_faster_title">더 짧아진 멀티 동기화</string>
    <string name="whats_new_25_faster_body">최대 세 서비스를 동시에 업데이트해서 느린 서비스가 나머지를 기다리게 하지 않아요. 카드의 중지는 이제 멀티 동기화 전체를 멈춰요.</string>
    <string name="whats_new_25_shared_title">공유 플레이리스트의 새 곡을 더 빨리</string>
    <string name="whats_new_25_shared_body">그룹이 채널이나 Trackhop 서버를 쓰면, 다른 사람이 보낸 곡을 여섯 시간마다가 아니라 한 시간마다 확인해요.</string>
```

`values-zh`

```xml
    <string name="whats_new_25_resume_title">复制到 YouTube 的长歌单会自动继续</string>
    <string name="whats_new_25_resume_body">YouTube 每日限额让复制停下时，Trackhop 会在限额刷新后继续，每天如此，直到完成。同步卡片会显示何时继续，也有按钮可以关闭。</string>
    <string name="whats_new_25_faster_title">多目标同步用时更短</string>
    <string name="whats_new_25_faster_body">最多同时更新三个服务，慢的服务不再让其他服务等待。卡片上的停止现在会停止整个多目标同步。</string>
    <string name="whats_new_25_shared_title">共享歌单的新歌来得更早</string>
    <string name="whats_new_25_shared_body">如果你的群组使用频道或 Trackhop 服务器，其他人发来的歌曲现在每小时检查一次，不再是每六小时。</string>
```

### Yandex Music: only in the GitHub and F-Droid builds

These strings must not be in `main`: the Play APK carries every string of `main`. They go in
`android/yandex/src/texts/<folder>/strings.xml`, which only the `full` and `fdroid` builds use. `main` cannot name
them either, so the item comes from a twin: a list `ownWhatsNew25` in `android/app/src/full/java` (which `fdroid`
shares) with the item, and an empty one in `android/app/src/storeCommon/java`; `Release("2.5", …)` adds it at the end.

`values`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (experimental)</string>
    <string name="whats_new_25_yandex_body">As a source only: your playlists and liked songs, read and never changed. Unofficial, with a token of your own. We have not been able to try it on a real account: please tell us how it goes.</string>
```

`values-it`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (sperimentale)</string>
    <string name="whats_new_25_yandex_body">Solo come sorgente: le tue playlist e i brani che ti piacciono, letti e mai cambiati. Non ufficiale, con un tuo token. Non abbiamo potuto provarlo con un account vero: facci sapere come va.</string>
```

`values-de`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (experimentell)</string>
    <string name="whats_new_25_yandex_body">Nur als Quelle: deine Playlists und Lieblingstitel, gelesen und nie geändert. Inoffiziell, mit einem eigenen Token. Mit einem echten Konto konnten wir es nicht testen: Sag uns bitte, wie es läuft.</string>
```

`values-es`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (experimental)</string>
    <string name="whats_new_25_yandex_body">Solo como origen: tus playlists y las canciones que te gustan, leídas y nunca cambiadas. No oficial, con un token tuyo. No hemos podido probarlo con una cuenta real: cuéntanos qué tal va.</string>
```

`values-fr`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (expérimental)</string>
    <string name="whats_new_25_yandex_body">Comme source seulement : tes playlists et tes titres aimés, lus et jamais modifiés. Non officiel, avec ton propre jeton. Nous n\'avons pas pu l\'essayer avec un vrai compte : dis-nous ce que ça donne.</string>
```

`values-pt-rBR`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (experimental)</string>
    <string name="whats_new_25_yandex_body">Só como origem: suas playlists e músicas curtidas, lidas e nunca alteradas. Não oficial, com um token seu. Não conseguimos testar com uma conta real: conte para nós como foi.</string>
```

`values-pl`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (eksperymentalnie)</string>
    <string name="whats_new_25_yandex_body">Tylko jako źródło: twoje playlisty i polubione utwory, odczytywane i nigdy niezmieniane. Nieoficjalnie, z własnym tokenem. Nie mogliśmy tego sprawdzić na prawdziwym koncie: daj nam znać, jak działa.</string>
```

`values-ru`

```xml
    <string name="whats_new_25_yandex_title">Яндекс Музыка (эксперимент)</string>
    <string name="whats_new_25_yandex_body">Только как источник: ваши плейлисты и любимые треки читаются и никогда не меняются. Неофициально, с вашим собственным токеном. На настоящем аккаунте мы её проверить не смогли: напишите нам, как она работает.</string>
```

`values-tr`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music (deneysel)</string>
    <string name="whats_new_25_yandex_body">Yalnızca kaynak olarak: çalma listelerin ve beğendiğin şarkılar okunur, asla değiştirilmez. Resmî değil, kendi jetonunla. Gerçek bir hesapla deneyemedik: nasıl gittiğini bize yaz.</string>
```

`values-ja`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music（試験的）</string>
    <string name="whats_new_25_yandex_body">ソース専用です。自分のプレイリストとお気に入りの曲を読み取るだけで、変更はしません。非公式で、自分のトークンが必要です。実際のアカウントでは試せていません。結果をぜひ知らせてください。</string>
```

`values-ko`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music(실험적)</string>
    <string name="whats_new_25_yandex_body">소스로만 쓸 수 있어요. 내 플레이리스트와 좋아하는 곡을 읽기만 하고 바꾸지 않아요. 비공식이며 본인의 토큰이 필요해요. 실제 계정으로는 시험해 보지 못했으니 어떻게 되는지 알려 주세요.</string>
```

`values-zh`

```xml
    <string name="whats_new_25_yandex_title">Yandex Music（实验性）</string>
    <string name="whats_new_25_yandex_body">仅作为来源：只读取你的歌单和喜欢的歌曲，绝不更改。非官方，需要你自己的令牌。我们没能用真实账号测试，请告诉我们结果。</string>
```

## 3. Changelog of Desktop and Docker

It replaces the whole `## 2.5.0` section of `server/CHANGELOG.md` once the branches are merged: the same facts,
what people notice first at the top, scripts at the bottom. It is also the text of the GitHub release
`server-v2.5.0` and of the automatic Telegram post, where each bullet stops at its first "; ". The post takes
4,096 characters, and a longer one is cut in the middle of a tag and refused: this section makes about 3,400. Check again
if you add bullets.

````markdown
## 2.5.0

Released with the app's 2.5.0. The multi syncs you have stay as they are.

- **Multi syncs in plain words**: you choose at the top, *Copy from one* or *Keep them equal*, where what you add or remove in any playlist reaches all the others; each playlist has one question, *If you change something in this playlist?*, and can be changed for another on the page. Adding one shows which services can be equal, which only receive and which can't be used, and why. Changing the choice says what the next sync does before you save, and the page asks before it makes an exact copy of a playlist that already has songs. The API's calls, fields and values and what the commands print stay as they were.
- **Multi syncs are quicker**: once the list is ready, up to three playlists are updated at the same time; never two on one service. The same in the app.
- **A copy stopped by YouTube's daily limit goes on by itself**, every day after the limit renews, until it is done; it is on from the start, and the sync's page says when it goes on, with a button to turn that off. Several that wait go on one after the other. New: `trackhop continue <sync> on|off`, `continues` in the API and the MCP tool `set_sync_continues`.
- **Stop on a multi sync stops the whole of it**; what is written stays, nothing is switched off, and the history says "stopped", not failed. The next run, by hand or by its schedule, goes on as usual, but a playlist stopped does not come back by itself after the day's limit. New: `trackhop multi stop <multi>`, `POST /api/v1/multi/{multi}/stop` and, for assistants, `stop_multi_sync`. `POST /api/v1/syncs/{sync}/stop` still stops that one sync only.
- **A song removed from a multi sync stays removed**, also when the multi sync starts anew; before, a service that never removes songs brought it back everywhere. A multi sync whose list was lost or damaged removes nothing.
- **Copy from one only reads the playlist it starts from**, so it can be someone else's; in multi syncs made before, this starts when you change which playlist it starts from. `copyOnly` in the API.
- **Only playlists that can really be kept equal are**; for any other the page and the API (400) say why. A script that asks for `two_way` on such a playlist (Apple Music where it refuses removals, a playlist you follow, Kodi, Gaana's favourites) now gets that answer. `exact` and `keep` work as before. Your multi syncs are not changed by the update: the page of one that has such a playlist says so.
- **Last.fm and Libre.fm loved tracks** can be kept equal in a multi sync, once signed in with the password; a list that arrives short of the service's own count removes nothing.
- **The page on an iPhone**, iOS 15 included: buttons easier to tap, no zoom when you tap a field, tables that stay in the screen; when the sign-in has ended there is a way on, no longer a dead page.
- **Playlists, copied to another service**: Liked songs, saved albums and followed artists go to the same list there, as in the app; before, the liked songs became an ordinary playlist, and albums and artists an empty one. Where the other service has no such list, the page says so before anything is copied.
- **Long playlists on Navidrome, Gonic and other Subsonic servers** are no longer left at their first 100 songs when the connection drops; the next run finishes them, and the songs that were missing are not taken for removed.
- **A lost answer no longer sends a song twice**; a call that never ends is closed after ten minutes, so a sync no longer hangs on it.
- **Unplayable tracks**: on TIDAL the version that plays takes the place of the greyed-out song, and Undo puts the old one back; where the order cannot be kept (YouTube with your own key: every move uses the daily quota), the result says so. Undo on TIDAL and YouTube now takes the replacement out too.
- **Unplayable tracks never go by themselves**: on this page a song without a sure replacement is left as it is, unless you choose *Remove it*; before, that was chosen beforehand. Before anything changes, the page says how many songs are replaced and how many removed, and which.
- **A playlist made by a tool no longer holds a song twice** when a service took only part of a block of songs; when a service asks for a pause, the copy stops there and names what is left.
- **Shared playlists arrive sooner**: on an ntfy channel or a Trackhop server, songs the others added are looked for once an hour; songs taken out wait for the usual run, and a sync set to run less often or at a time of day is left as it is.
- **Another version is asked about**: when the target has only another version of a song it held before (the original for a remix), the song stays and the review asks about it.
- **New sync with playlists from a file** works before any service is connected; the page says when one is needed to receive it.
- **Your own key for a service**: a secret or a web address pasted in the Client ID's place is said on the page and not saved; an address with the ID in it still works.
- **Saved secrets are no longer removed in silence**: on a service's own key, an empty Client secret now keeps the one saved, and a box removes it; a script that posted an empty `clientSecret` to remove it must also send `clearsecret=on`. The webhook's secret has the same box. When you choose another AI service, or move a notification channel to another address, the page says that the saved key was not kept.
- **Yandex Music, experimental**: read only, as a source, unofficial, with a token of your own. We have not been able to try it on a real account: [tell us how it goes](https://github.com/xlollx/Trackhop/issues). Not in the Microsoft Store's version. Thanks to [ivan-s-2001](https://github.com/ivan-s-2001), whose fork gave the idea.
- **Command line: `trackhop delete` wants the sync's whole name or its id**; a script that gives a piece of a name now needs `--yes`, or nothing is deleted. `--no-follows`, `--blocklist` and `--ai-filter` work on a sync, and an option a command does not use is said on stderr.
- **AI assistants** can set a sync's matching rules, order, cover, ratings, blocklist and AI filter; on Desktop you allow one by typing the code its page shows, under Tools › API, and requests are no longer listed there. Under a sub-path some assistants look for the sign-in at the root of the address: the page and the [Docker guide](https://trackhop.org/guide/docker#under-a-sub-path) name the two addresses your reverse proxy must pass.
- **Smaller fixes**: a radio sync turned off while it listens no longer runs once more; Lidarr: what MusicBrainz answered is saved in groups, and when that memory is full the newest answers stay. The Grafana kit's guide uses a token that can only read, in a file that only Prometheus can open. A page that fails because the memory is finished says so. The Docker image's labels no longer say beta. The Flatpak shows the version installed.
````

## 4. Microsoft Store: what's new

Without Yandex Music, which that package does not have. 893 characters (the limit is 1,500).

```text
• Multi syncs in plain words: copy from one playlist, or keep them all equal. You choose at the top, and each playlist says what happens when you change it. The multi syncs you have stay as they are.
• Multi syncs are quicker: up to three services are updated at the same time.
• A copy stopped by YouTube's daily limit goes on by itself, every day, until it is done.
• Stop on a multi sync stops the whole of it.
• Playlists: liked songs, saved albums and followed artists are copied to the same list of the other service.
• Long playlists on Navidrome and other Subsonic servers are no longer left half written when the connection drops.
• Unplayable tracks: on TIDAL the version that plays takes the old song's place.
• New songs in shared playlists arrive within about an hour.
• Command line: "trackhop delete" wants the sync's whole name or its id. With a piece of a name it needs --yes.
```

## 5. GitHub release of the app (v2.5.0)

To put above the automatic "What's Changed". This is the app's changelog too: the repository has no other file for it.

````markdown
**What you notice first**

- **Multi syncs in plain words.** Copy from one playlist to the others, or keep them all equal: you choose at the top, and tap a playlist to say what happens when you change it. The multi syncs you have stay as they are.
- **A copy stopped by YouTube's daily limit goes on by itself**, every day after the limit renews, until it is done. The sync's card says when, and can turn it off. A copy that was already stopped before the update starts again only if you tap *Continue by itself*.
- **Multi syncs take less time**: up to three services at once, never two on one service. On phones with little memory they still go one at a time.
- **Stop on a multi sync stops the whole of it.**
- **The app opens without a blank screen** when there are many syncs.
- **New sync**: choosing a service that is not connected goes straight to its sign-in or key, then back to the sync. The question about notifications comes after the first sync that went well.

**Also new**

- New songs in shared playlists arrive within about an hour, for groups on a channel or a Trackhop server.
- Unplayable tracks: on TIDAL the version that plays takes the old song's place, and Undo puts it back.
- Accounts: when the phone's secure storage does not open and a sign-in is kept unencrypted, its card says so.

**Fixed**

- Long playlists on Navidrome, Gonic and other Subsonic servers no longer stay at their first 100 songs when the connection drops, and the missing ones are not taken for removed.
- A lost answer no longer sends a song twice, and a call that never ends no longer holds a sync.
- Amazon Music: an answer without the list is an error, no longer an empty playlist.
- Tab names and choices are readable on narrow screens and with large text.

**Experimental: Yandex Music**, in this APK and on F-Droid. Read only, as a source, unofficial, with a token of your own. We have not been able to try it on a real account: if you do, please [tell us how it goes](https://github.com/xlollx/Trackhop/issues).

Thanks to [ivan-s-2001](https://github.com/ivan-s-2001), whose fork gave the idea of reading Yandex Music playlists and likes.
````

## 6. Bridge 1.15.7 (73)

For the release in the Bridge's repository, under the `bridge.json` line, which must stay first. Never in a
Google Play or AppGallery text.

````markdown
Sync from Trackhop 2.5.0. It works with Trackhop 1.3.0 and later, as before.

- **Amazon Music**: an answer that comes without the list is an error, no longer an empty playlist.
- **Signing out** while a request is on its way no longer brings the session back.
- **A session the phone could not encrypt** is now said to Trackhop, which shows it on the account's card (Trackhop 2.5.0).
- **Less memory**: hidden pages are closed when they are not used, YouTube Music's after three minutes.
````

## 7. Telegram

By hand, one message for all, in place of the two automatic ones or as the caption of a picture
(866 characters; a caption takes 1,024).

```text
🎉 Trackhop 2.5.0 is out, for Android, Desktop and Docker.

• Multi syncs in plain words: copy from one playlist, or keep them all equal. The ones you have stay as they are.
• They take less time: up to three services at once.
• A copy stopped by YouTube's daily limit goes on by itself, every day, until it is done.
• Stop on a multi sync stops the whole of it.
• Fixes: no blank screen at the start with many syncs, long playlists on Navidrome and other Subsonic servers, liked songs copied right on Desktop and Docker.

🧪 Experimental: Yandex Music, read only and unofficial, with a token of your own. Not in the Google Play, AppGallery and Microsoft Store versions. We have not been able to try it on a real account: if you do, please tell us how it goes.

⌨️ On the command line, "trackhop delete" with a piece of a name now needs --yes.

⬇️ https://trackhop.org
```

## 8. For people who use the command line or scripts

> `trackhop delete` with a piece of a sync's name now needs `--yes`. Without it nothing is deleted, the command says
> what to type and ends with exit code 2. A sync's whole name or its id works as before.

> On the server's key pages an empty Client secret now keeps the saved one. A script that posted an empty
> `clientSecret` to remove it must also send `clearsecret=on`.

## 9. README, contributors

Already on `yandex-music`, in the list "Code": "[ivan-s-2001](https://github.com/ivan-s-2001) (from their fork: the
idea of reading Yandex Music playlists and likes, and the order of the likes)". No code was copied: the texts say
"idea" on purpose.

## 10. Le 8 prove sul telefono (per il proprietario)

The APK must be the signed one, with the same key and the same name as 2.4.6 from GitHub. The *Preview* build
installs next to Trackhop, with its own data, and cannot show check 1.

Prima di iniziare: nella 2.4.6 salva un backup completo e fai una foto alle pagine Sync e Account. Se Android dice "App non installata", non disinstallare niente: fermati e scrivimelo.

1. **Aggiornamento.** Installa l'APK sopra la 2.4.6 e apri. Deve esserci tutto come nelle foto: stesse sync, stessi account collegati, stessi orari.
2. **Sync che hai già.** Avvia a mano una sync normale e una multipla. Devono finire senza errori, e nelle playlist non deve sparire o raddoppiare niente.
3. **Tieni uguali.** Crea una sync multipla con due playlist di prova e sincronizza. Poi aggiungi un brano in una, togline un altro nell'altra e sincronizza di nuovo. Alla fine le due playlist devono essere uguali, con entrambe le modifiche.
4. **Copia da una.** Crea una sync multipla da una playlist di prova verso altre due e sincronizza. Le due la ricevono, e quella di partenza non cambia.
5. **Interrompi.** Avvia una sync multipla e tocca Interrompi. Si ferma tutta, senza avviso di errore, e il suo orario resta acceso.
6. **Orari.** Chiudi l'app e lasciala chiusa una notte. Al mattino il Log deve mostrare le sync programmate, partite da sole.
7. **YouTube.** Con la tua chiave, copia su YouTube una playlist di prova di oltre 100 brani. Quando si ferma, la scheda deve dire quando continua, e il giorno dopo deve aver continuato da sola.
8. **Apertura e nuova sync.** Chiudi l'app dalle app recenti e riaprila: niente schermata vuota. Poi, in una nuova sync, scegli un servizio non collegato: deve portarti all'accesso e riportarti alla sync.

## 11. Testo per l'approvazione (per il proprietario)

1. Trackhop 2.5.0 è pronta: app 2.5.0 (209), Desktop e Docker 2.5.0, Bridge 1.15.7.
2. La novità: la sync multipla in parole semplici. Scegli "Copia da una" o "Tieni uguali". Quelle che hai già restano come sono.
3. Le sync multiple aggiornano fino a tre servizi insieme, e Interrompi le ferma tutte intere.
4. Una copia fermata dal limite giornaliero di YouTube continua da sola, ogni giorno, finché è finita. Si può spegnere.
5. Correzioni: niente schermata vuota all'avvio, playlist lunghe su Navidrome, preferiti copiati bene su Desktop e Docker.
6. Yandex Music entra come sperimentale, solo lettura, mai provata con un account vero. Non è su Play, AppGallery e Microsoft Store.
7. Cambia per chi usa la riga di comando: "trackhop delete" con un pezzo di nome ora chiede --yes. È scritto nelle note.
8. Plugin e "Segnala un problema" restano spenti, e le note non ne parlano.
9. Se dici sì escono: GitHub, Play, F-Droid, AppGallery, Docker, Desktop, Microsoft Store, il Bridge e il messaggio su Telegram.
10. Hai fatto le 8 prove sul telefono? Rispondi "OK 2.5.0", oppure scrivi che cosa non va.
