package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset
import java.util.Locale

/** Playlist files that old players wrote in the encoding of their computer's country: read with the right letters. */
class OldEncodingsTest {
    private val russian = """
        Кино - Группа крови
        Земфира - Искала
        Сплин - Выхода нет
        ДДТ - Что такое осень
        Наутилус Помпилиус - Крылья
        Мумий Тролль - Владивосток 2000
        Король и Шут - Лесник
        Океан Ельзи - Обійми
        Скрябін - Люди, як кораблі"""
    private val greek = """
        Χάρις Αλεξίου - Οι φίλοι μου χαράματα
        Νότης Σφακιανάκης - Ο αετός
        Γιώργος Νταλάρας - Μη μου θυμώνεις μάτια μου
        Δήμητρα Γαλάνη - Χαράματα"""
    private val hebrew = """
        עידן רייכל - בואי
        שלמה ארצי - ירח
        אריק איינשטיין - עוף גוזל
        עברי לידר - זכיתי לאהוב"""
    private val arabic = """
        فيروز - نسم علينا الهوى
        أم كلثوم - أنت عمري
        عمرو دياب - نور العين
        كاظم الساهر - زيديني عشقا"""
    private val thai = """
        บอดี้สแลม - แสงสุดท้าย
        โลโซ - ซมซาน
        คาราบาว - บัวลอย
        ไมโคร - รักปอนปอน"""
    private val japanese = """
        宇多田ヒカル - 桜流し
        スピッツ - ロビンソン
        椎名林檎 - 丸の内サディスティック
        サザンオールスターズ - いとしのエリー
        東京事変 - 群青日和
        中島みゆき - 糸
        坂本九 - 上を向いて歩こう"""
    private val korean = """
        아이유 - 좋은 날
        방탄소년단 - 봄날
        이문세 - 광화문 연가 ㅋㅋㅋ
        소녀시대 - 다시 만난 세계 ♥
        김광석 - 서른 즈음에
        버스커 버스커 - 벚꽃 엔딩"""
    private val simplified = """
        周杰伦 - 青花瓷
        邓丽君 - 月亮代表我的心
        王菲 - 红豆
        陈奕迅 - 十年
        朴树 - 平凡之路
        许巍 - 蓝莲花
        李健 - 贝加尔湖畔"""
    private val traditional = """
        周杰倫 - 青花瓷
        鄧麗君 - 月亮代表我的心
        五月天 - 倔強
        張惠妹 - 聽海
        陳奕迅 - 富士山下
        孫燕姿 - 遇見
        伍佰 - 挪威的森林"""
    private val polish = """
        Dawid Podsiadło - Małomiasteczkowy
        Czesław Niemen - Dziwny jest ten świat
        Myslovitz - Długość dźwięku samotności"""
    private val western = """
        Beyoncé - Déjà Vu
        Caetano Veloso - Coração Vagabundo
        João Gilberto - Canção do Amor Demais
        Die Ärzte - Schrei nach Liebe
        Motörhead - Ace of Spades
        Sigur Rós - Ágætis byrjun
        Mylène Farmer - Désenchantée
        Maná - ¿Dónde Jugarán Los Niños?
        Los Ángeles Azules - Cómo Te Voy a Olvidar
        Ska-P - ¡Ánimo!
        Zaz - “Été”
        Nena - 99 Luftballons – Créée à l’été
        ÀÉ"""

    private val written = listOf(
        russian to "windows-1251", russian.lines().dropLast(2).joinToString("\n") to "KOI8-R", greek to "windows-1253", hebrew to "windows-1255", arabic to "windows-1256",
        thai to "TIS-620", japanese to "windows-31j", japanese to "EUC-JP", korean to "windows-949", simplified to "GBK", traditional to "Big5", polish to "windows-1250", western to "windows-1252",
    ).map { (text, charset) -> text.trimIndent().trim() to charset }

    private fun read(text: String, charset: String, language: String = "en"): String {
        val bytes = text.toByteArray(Charset.forName(charset))
        return String(bytes, OldEncodings.guess(java.nio.ByteBuffer.wrap(bytes), Locale.forLanguageTag(language)))
    }

    @Test fun tellsTheEncodingFromTheText() {
        for ((text, charset) in written) for (language in listOf("en", "it", "de")) {
            assertEquals("$charset, $language", text, read(text, charset, language))
            // Among songs with plain names, as most playlists are.
            val among = "#EXTM3U\n" + (1..200).joinToString("\n") { "#EXTINF:200,Metallica - Battery\nD:\\Music\\Metallica\\Battery $it.mp3" }
            assertEquals("$charset, $language", "$among\n$text\n$among", read("$among\n$text\n$among", charset, language))
        }
    }

    /** The device's language only speaks where the text leaves a doubt: a file from elsewhere is still read as it was written. */
    @Test fun onADeviceInAnyLanguage() {
        for (language in listOf("ru", "el", "he", "ar", "th", "ja", "ko", "zh-CN", "zh-TW", "fr", "es", "pt")) for ((text, charset) in written)
            assertEquals("$charset, $language", text, read(text, charset, language))
        // One song is little to go by: here the language settles it.
        assertEquals("東京事変 - 群青日和", read("東京事変 - 群青日和", "windows-31j", "ja"))
        assertEquals("李健 - 贝加尔湖畔", read("李健 - 贝加尔湖畔", "GBK", "zh-CN"))
        assertEquals("Czesław Niemen - Dziwny jest ten świat", read("Czesław Niemen - Dziwny jest ten świat", "windows-1250", "pl"))
        assertEquals("Barış Manço - Dağlar Dağlar", read("Barış Manço - Dağlar Dağlar", "windows-1254", "tr"))
    }

    @Test fun aFileReadAsItComes() {
        fun read(bytes: ByteArray) = PlaylistFiles.reader(bytes.inputStream()).use { it.readText() }
        // The first letters far from the start, and characters of two bytes across the pieces it is read in.
        for ((text, charset) in written) {
            val long = "Metallica - Battery\n".repeat(5_000) + "$text\n".repeat(2_000)
            assertEquals(charset, long, read(long.toByteArray(Charset.forName(charset))))
        }
        // A character cut at the very end of a file is no sign of another encoding.
        val cut = "Земфира - Искала\nКино - Кукушка".toByteArray()
        assertEquals("Земфира - Искала\nКино - Кукушк", read(cut.copyOf(cut.size - 1)).dropLast(1))
        // A name cut in the middle of a character, as some tools write them: the rest of a UTF-8 file is still read as UTF-8.
        val whole = "Земфира - Искала\n".toByteArray()
        val damaged = whole + whole.copyOf(whole.size - 2) + "\n".toByteArray() + whole + "Beyoncé - Déjà Vu\n".toByteArray()
        assertEquals("Земфира - Искала\nЗемфира - Искал\uFFFD\nЗемфира - Искала\nBeyoncé - Déjà Vu\n", read(damaged))
        assertEquals("Metallica\n".repeat(20_000) + "Земфира - Искала\nЗемфира - Искал\uFFFD\nЗемфира - Искала\nBeyoncé - Déjà Vu\n", read("Metallica\n".repeat(20_000).toByteArray() + damaged))
        // What an XML file says of itself is believed.
        val xml = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><smil><head><title>ЙЪ</title></head></smil>"
        assertEquals(xml, read(xml.toByteArray(charset("windows-1251"))))
    }
}
