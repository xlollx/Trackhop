---
title: ย้ายเพลย์ลิสต์ Deezer ไป Spotify
description: ย้ายเพลย์ลิสต์และเพลงโปรดจาก Deezer ไป Spotify ฟรี พร้อมซิงค์ให้ตรงกันอยู่เสมอ โอเพนซอร์ส ใช้ได้บน Android, Windows, macOS, Linux และ Docker
lang: th
i18n: deezer-spotify
faq: transfer
---

# ย้ายเพลย์ลิสต์ Deezer ไป Spotify

Trackhop คัดลอกเพลย์ลิสต์และเพลงโปรดของคุณจาก Deezer ไปยัง Spotify และยัง **ซิงค์ให้ตรงกันอยู่เสมอ** ได้
ใช้ฟรีและเป็นโอเพนซอร์ส ไม่ต้องมีบัญชี Trackhop และไม่จำกัดจำนวนเพลง

## สิ่งที่ต้องเตรียม

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) บน Android 8.0 หรือใหม่กว่า (มีให้ดาวน์โหลดทาง
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) ด้วย) หรือ [Trackhop Desktop](desktop) /
  [เซิร์ฟเวอร์ Docker](docker)
- บัญชี Deezer และบัญชี Spotify ของคุณ
  ในแอป Android ใช้บัญชี Spotify แบบฟรีได้: เวอร์ชันจาก GitHub หรือ F-Droid ใช้ได้ทันที ส่วนเวอร์ชันจาก Google Play หรือ AppGallery ต้องเพิ่ม [Trackhop Bridge](google-play-version) ซึ่งฟรี กรณีอื่นต้องใช้คีย์ Spotify ของคุณเอง ซึ่ง Spotify ให้เฉพาะบัญชี Premium

## ขั้นตอนทีละขั้น

1. **Connect Deezer** (*Accounts → Add connector → Deezer*) แล้วลงชื่อเข้าใช้ในหน้าของ Deezer เนื่องจาก Trackhop ไม่มีแอป Deezer ของตัวเอง จึงไม่มีตัวเลือกลงชื่อเข้าใช้ Deezer แบบทางการสำหรับผู้ใช้ใหม่ (ดูคำอธิบายได้ที่ *Why is there no Deezer?* ในแอป) ส่วนวิธีลงชื่อเข้าใช้นี้มีในเวอร์ชัน GitHub, F-Droid, Desktop และ Docker
2. **Connect Spotify**
3. *Syncs → New sync*: ต้นทางเป็น *Deezer* และเพลย์ลิสต์ ปลายทางเป็น *Spotify* และ *Create a new playlist* สำหรับเพลงโปรด ให้เลือก *Liked songs* ทั้งสองฝั่ง ส่วนอัลบั้มที่บันทึกไว้และศิลปินที่ติดตามย้ายได้ผ่าน API ทางการของ Deezer เท่านั้น (ดูด้านล่าง) ไม่ใช่ด้วยการลงชื่อเข้าใช้แบบนี้
4. เปิด **Preview** แล้วเริ่มซิงก์ หากต้องการดูสิ่งที่ Spotify ไม่มี ให้แตะสถานะบนการ์ดของการซิงก์ เช่น *Not found: 3* ส่วนบน Desktop และ Docker การ์ดมีลิงก์ *Review*

**หลายเพลย์ลิสต์พร้อมกัน**: ในแอป Android ใช้ *Tools → Transfer many playlists* ส่วนบน Desktop และ Docker ให้เปิด Deezer ใน *Playlists* เลือกเพลย์ลิสต์ เลือก Spotify ใน *Copy the ticked playlists to* หากต้องการให้ซิงก์ต่อไป ให้เลือก *Keep them in sync (daily)* ด้วย แล้วกด *Copy* การคัดลอกจะเริ่มทันทีโดยไม่มีตัวอย่าง

## ข้อควรรู้

- หากใช้ Deezer Family ให้เลือกโปรไฟล์ที่มีเพลย์ลิสต์ที่คุณต้องการ (แอปจะถามหลังจากลงชื่อเข้าใช้ และภายหลังเปลี่ยนได้ที่
  *Accounts → ⋮ → Deezer profile*)
- เมื่อใช้ API อย่างเป็นทางการของ Deezer (เฉพาะผู้ที่มี app id อยู่แล้วเท่านั้น เนื่องจาก Trackhop ไม่มี app id ของตัวเอง และ Deezer ไม่สร้าง app id ใหม่อีกแล้ว) เพลย์ลิสต์จะไม่มีรหัส ISRC แนบมาด้วย ระบบจึงจับคู่เพลงจากชื่อเพลง ศิลปิน อัลบั้ม และความยาว ส่วนการลงชื่อเข้าใช้แบบรวดเร็วจะอ่าน ISRC ได้ด้วย รายการที่จับคู่ได้ไม่แน่ชัดก็อาจถูกเพิ่มด้วย แล้วจะแสดงใน review ให้ตรวจดู
- ซิงค์เพลย์ลิสต์ Deezer แบบสาธารณะได้ด้วยลิงก์เพียงอย่างเดียว โดยไม่ต้องลงชื่อเข้าใช้ Deezer
- วิธีเดียวกันนี้ใช้ย้ายไปยัง YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin และ
  Plex ได้เช่นกัน

[เริ่มต้นใช้งาน](getting-started) · [การแก้ไขปัญหา](troubleshooting) · [หน้าคู่มือทั้งหมด](./)

{% include related-transfers.html %}
