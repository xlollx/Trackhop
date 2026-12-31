# Sources

Where the plugins hosted here take their data, and what allows it. Checked on 23 December 2026; checked again before
a generator uses anything new from a source.

## Used

**[Wikidata](https://www.wikidata.org/)**, by its [query service](https://query.wikidata.org/).

- License: the data is public domain, [CC0](https://www.wikidata.org/wiki/Wikidata:Licensing). No attribution is
  asked; the playlists name it all the same.
- Limits: requests one after the other, with a user agent that says who asks
  ([etiquette](https://www.mediawiki.org/wiki/API:Etiquette),
  [user agent](https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy)). The generator asks about
  200 questions, once a week, a second apart at least, and waits as long as an answer says.
- Used: songs with their names, performers, first dates, genres, languages, lengths, ISRC, and the number of Wikipedia
  pages. Titles of English Wikipedia pages, as names only; no text of Wikipedia (which has another license).

## Looked at and not used

| Source | Why not |
|---|---|
| [KEXP](https://www.kexp.org/terms-and-conditions/) | Its terms allow personal, noncommercial use and no copies |
| [Radio France Open API](https://developers.radiofrance.fr/) | A key on request, for trying it out; no license for the data |
| [Sveriges Radio](https://sverigesradio.se/artikel/api-villkor) | Material only by link or stream; the interface is not maintained any more |
| [SomaFM](https://somafm.com/linktous/api.html) | "SomaFM API is no longer available to third parties" |
| NTS | No documented public interface |
| [MusicBrainz](https://musicbrainz.org/doc/About/Data_License) genres and tags | Noncommercial license (CC BY-NC-SA); its core data is CC0 |
| [ListenBrainz](https://listenbrainz.org/) statistics of everybody | Allowed, but not a picture of what people hear: in November 2026 one group and its members had the first 32 places |
