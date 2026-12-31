# Music in the user's Telegram chat — design

Dev note. A chat as the source of syncs, and a "song diary" written in a chat. Core in
`android/core/.../chat`, a provider (`providers/ChatProvider`, service `chat`), the app's page and
worker, the server's reader (`ChatListener`), page, API, CLI and MCP.

## Decisions

1. **The user's own bot, made with @BotFather.** There is no bot of ours: it would read other people's
   chats and need a server. Only calls out (`getUpdates`), never a webhook, no open port.
2. **The chat is a notification channel** (`Notify`, kind Telegram): bot token, chat and topic stay
   there, encrypted as the others. `MusicChat` in the settings holds only the channel's id and the
   choices. A channel made for this alone has no event and goes away with the chat.
3. **A chat is a source like any other.** The songs taken are the playlist `<channel id>` of the
   service `chat`; an ordinary add-only sync carries them. So: matching, review, history, every
   service, for free. The sync needs no schedule: new songs start it (`MusicChats.takeRuns`).
4. **Songs are read as in an exported chat** (`sync/ChatSongs`): the same chat gives the same playlist
   either way. A link's own id is kept in the track's id (`spotify|…`), and a sync into that service
   adds that very song.
5. **Silence is the good answer.** A 👍 when every song of the message is there for every sync of the
   chat. One line when a song is not found, not sure or cannot be read; over three such messages in a
   run, one line for all.
6. **The diary is told once.** What a playlist holds at the first look is known. A song is news by its
   id and by its name, so one that goes and comes back is not. A song that came from that very chat is
   not said back. It counts as written only when Telegram took the message.
7. **A chat can feed a shared playlist** (`chat/ChatToGroup`): the same add-only sync, from the chat into
   the curator's own playlist of the group; the group's sync then signs and sends the songs. The group
   knows nothing of the chat, and an older Trackhop sees songs added by a curator.

## Telegram's rules that shape it

| Rule | What follows |
|---|---|
| Updates are kept 24 hours | the phone reads hourly, at every sync and when opened; the guide prefers Desktop/Docker |
| One `getUpdates` reader per token | one coroutine a bot; HTTP 409 is said (`Problem.OTHER_READER`) and left alone for 5 minutes |
| Confirming = asking for the next offset | messages are written to disk before the next question: a run cut short reads them again |
| Privacy mode in groups | `can_read_all_group_messages` or administrator, checked by `MusicChats.look`; said with what to do |
| A bot never sees older messages | the exported chat (`sync/ChatExport`) |
| 4096 characters, 100 links a message, about a message a second | `ChatDiary.messages`, four messages a look, the rest next time |
| 429 with `retry_after` | up to 5 s waited, else the answers stay in the book |

## Safety

- Only the chats chosen; any other gets no answer, and only its name is kept for two days, for "Find my chat".
- Text from the chat is data. Commands are a closed list (`/start /help /sync /last`), none deletes,
  and `/sync` and `/last` are off where others are in the chat unless turned on.
- Kept of a message: title, artist, link, time. Never who wrote, nor the other words. A line in small
  letters with a dash is looked up only where the user is alone with the bot (`chat_alone`).
- The token is part of Telegram's address: errors are scrubbed (`TelegramBot.clean`), no redirect is
  followed. Token, chat ids, chat and bot names are secrets for reports (`PrivateData`).
- No WhatsApp bot: there is no official way for a personal chat, and unofficial libraries get numbers banned.

## Files on disk

`chats/<channel>.json`: the songs, what waits to be said, the last messages the bot wrote.
`chats/diary-<channel>-<hash>.json`: what the diary knows of a playlist, as hashes.
Both stay out of the backup (`KeptDataTest`): the playlists have the songs.

Tests: `MusicChatsTest`, `ChatDiaryTest`, `MusicChatWebTest`, `MusicChatFlowTest`, all with a stand-in Bot API.
