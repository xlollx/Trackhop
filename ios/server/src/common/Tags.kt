// Lyrics.kt reads the tags of the music files of whoever runs the Docker server: a phone has no such folder (SONGPORT_MUSIC).
package org.jaudiotagger.tag

enum class FieldKey { ARTIST, ALBUM_ARTIST, TITLE, ALBUM, LYRICS }
class Tag { fun getFirst(k: FieldKey): String? = null }
