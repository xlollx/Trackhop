---
title: ซิงก์เพลย์ลิสต์ฟรีระหว่าง Spotify, YouTube Music, Apple Music และบริการอื่น ๆ
description: ซิงก์เพลย์ลิสต์ได้ฟรีระหว่าง Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Navidrome, Jellyfin และ Plex ไม่ต้องสมัครแพ็กเกจ ไม่จำกัดจำนวนเพลง และไม่ต้องมีบัญชี เป็นโอเพนซอร์สและใช้งานได้บน Android, Windows, macOS, Linux และ Docker
lang: th
i18n: transfer
faq: transfer
---

# ซิงก์เพลย์ลิสต์ฟรี โดยไม่มีเงื่อนไขแอบแฝง

บริการซิงก์เพลย์ลิสต์ส่วนใหญ่ให้ใช้ฟรีเพียงบางส่วน เช่น ซิงก์ได้ทีละเพลย์ลิสต์ จำกัดจำนวนเพลง
และต้องสมัครแพ็กเกจถึงจะซิงก์อัตโนมัติได้ แต่ Trackhop **ให้ใช้ฟรีพร้อมทุกฟีเจอร์** ทุกการซิงก์
ทุกเพลย์ลิสต์ และทุกเพลง ตั้งเวลาได้ ใช้ได้นานเท่าที่คุณต้องการ อีกทั้งเป็นโอเพนซอร์สและ
ทำงานบนโทรศัพท์หรือคอมพิวเตอร์ของคุณเอง จึงไม่มีค่าเซิร์ฟเวอร์ให้ต้องจ่าย และไม่มีอะไรมาขายเพิ่ม

## “ฟรี” ในที่นี้หมายถึงอะไร

- **ไม่มีแพ็กเกจแบบเสียเงิน** ไม่มีฟีเจอร์ใดต้องปลดล็อก การซิงก์ตามกำหนดเวลา mirror removals เพลงที่ถูกใจ
  เพลย์ลิสต์ขนาดใหญ่ และทุกบริการ ล้วนอยู่ในแอปฟรีตัวเดียวกัน
- **ไม่จำกัดจำนวนเพลงหรือเพลย์ลิสต์** ย้ายคลังเพลงทั้งหมดในครั้งเดียว หรือซิงก์เพลย์ลิสต์หลายสิบรายการก็ได้
- **ไม่ต้องมีบัญชี** คุณไม่ต้องสมัครใช้งาน Trackhop เพียงเชื่อมต่อบริการดนตรีที่คุณใช้อยู่
- **ข้อมูลเข้าสู่ระบบของคุณอยู่กับคุณ** ข้อมูลจะถูกจัดเก็บแบบเข้ารหัสบนอุปกรณ์ของคุณ ไม่ได้เก็บไว้บนเซิร์ฟเวอร์ของ Trackhop
  (เพราะ Trackhop ไม่มีเซิร์ฟเวอร์ดังกล่าว)
- **ไม่มีโฆษณา** ในทุกเวอร์ชัน: [GitHub](https://github.com/xlollx/Trackhop/releases/latest),
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), ร้านแอป [Trackhop Desktop](desktop)
  และ[เซิร์ฟเวอร์ Docker](docker)
- **โอเพนซอร์ส** (AGPL-3.0): ใครก็สามารถอ่านโค้ด สร้างโปรแกรมจากโค้ดด้วยตนเอง และตรวจสอบการทำงานได้

## ซิงก์อะไรได้บ้าง

- **บริการ**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer และเซิร์ฟเวอร์
  Navidrome/Subsonic, Jellyfin หรือ Plex ของคุณเอง
- **สิ่งที่ซิงก์ได้**: เพลย์ลิสต์ เพลงที่ถูกใจและรายการโปรด อัลบั้มที่บันทึกไว้
- **ความถี่**: ด้วยตนเอง ทุกชั่วโมง ทุก 6 ชั่วโมง รายวัน หรือรายสัปดาห์ เพลงใหม่จะถูกเพิ่มไปยัง
  ปลายทาง และเมื่อใช้ **mirror removals** เพลงที่ถูกลบออกก็จะถูกลบจากปลายทางด้วย จะมีตัวอย่างให้ดูก่อนการซิงก์ครั้งแรก และ
  การลบจำนวนมากจะรอให้คุณยืนยันก่อน

อ่านเพิ่มเติมเกี่ยวกับการทำงานของการซิงก์: [ซิงก์เพลย์ลิสต์ให้ตรงกันอยู่เสมอ](sync-playlists)

## ใช้งานได้ที่ไหนบ้าง

| | เหมาะสำหรับ |
|---|---|
| [แอป Android](getting-started) | การซิงก์จากโทรศัพท์ตามกำหนดเวลา |
| [Trackhop Desktop](desktop) (Windows, macOS, Linux) | คอมพิวเตอร์ที่คุณใช้ทุกวัน ซิงก์ได้ขณะเครื่องเปิดอยู่ |
| [เซิร์ฟเวอร์ Docker](docker) | NAS, เซิร์ฟเวอร์ที่บ้าน หรือ Raspberry Pi: ซิงก์ได้ตลอด 24 ชั่วโมง |

## เริ่มต้นใน 3 ขั้นตอน

1. ติดตั้ง Trackhop ([Android](getting-started), [เดสก์ท็อป](desktop) หรือ [Docker](docker))
2. เชื่อมต่อบริการสองรายการใน *Accounts → Add connector*
3. เลือกเพลย์ลิสต์ต้นทางและปลายทาง เลือกกำหนดเวลา แล้วดูตัวอย่างก่อนการซิงก์ครั้งแรก

## คู่บริการยอดนิยม

- [Spotify ไปยัง YouTube Music](spotify-to-youtube-music) · [YouTube Music ไปยัง Spotify](youtube-music-to-spotify)
- [Spotify ไปยัง Apple Music](spotify-to-apple-music) · [Apple Music ไปยัง Spotify](apple-music-to-spotify)
- [Spotify ไปยัง TIDAL](spotify-to-tidal) · [TIDAL ไปยัง Spotify](tidal-to-spotify)
- [Spotify ไปยัง Deezer](spotify-to-deezer) · [Deezer ไปยัง Spotify](deezer-to-spotify)
- [Spotify ไปยัง Amazon Music](spotify-to-amazon-music) · [Amazon Music ไปยัง Spotify](amazon-music-to-spotify)
- [Spotify ไปยัง Navidrome, Jellyfin หรือ Plex](spotify-to-navidrome-jellyfin)

กำลังจะย้ายจากเครื่องมือแบบเสียเงินใช่ไหม ดูว่า Trackhop แตกต่างจาก [Soundiiz](soundiiz-alternative),
[TuneMyMusic](tunemymusic-alternative) และ [FreeYourMusic](freeyourmusic-alternative) อย่างไร

[เริ่มต้นใช้งาน](getting-started) · [หน้าคู่มือทั้งหมด](./)
