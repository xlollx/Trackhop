package org.jaudiotagger.audio

class AudioHeader { val trackLength: Int get() = 0 }
class AudioFile { val tag: org.jaudiotagger.tag.Tag? get() = null; val audioHeader: AudioHeader? get() = null }
object AudioFileIO { fun read(f: java.io.File): AudioFile = AudioFile() }
