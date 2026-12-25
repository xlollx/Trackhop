---
title: "ย้ายเพลย์ลิสต์ TIDAL ไป Spotify ฟรี"
description: "ย้ายเพลย์ลิสต์ เพลงโปรด อัลบั้มที่บันทึกไว้ และศิลปินที่ติดตามจาก TIDAL ไป Spotify ฟรี ไม่จำกัดจำนวนเพลง และซิงก์ให้ตรงกันต่อไปได้ โอเพนซอร์ส"
lang: th
i18n: tidal-to-spotify
faq: transfer
---

# ย้ายเพลย์ลิสต์ TIDAL ไป Spotify

Trackhop ย้ายเพลย์ลิสต์ TIDAL เพลงโปรด อัลบั้มที่บันทึกไว้ และศิลปินที่คุณติดตามไปยัง Spotify จากนั้นยัง**ซิงก์ให้ตรงกันต่อไป**ได้ ใช้ฟรี เป็นโอเพนซอร์ส ไม่ต้องมีบัญชี Trackhop และไม่จำกัดจำนวนเพลง

## สิ่งที่ต้องเตรียม

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) บน Android 8.0 หรือใหม่กว่า (มีให้ดาวน์โหลดทาง
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) ด้วย) หรือ [Trackhop Desktop](desktop) /
  [เซิร์ฟเวอร์ Docker](docker)
- บัญชี TIDAL และบัญชี Spotify ของคุณ
  ในแอป Android ใช้บัญชี Spotify แบบฟรีได้: เวอร์ชันจาก GitHub หรือ F-Droid ใช้ได้ทันที ส่วนเวอร์ชันจาก Google Play หรือ AppGallery ต้องเพิ่ม [Trackhop Bridge](google-play-version-th) ซึ่งฟรี กรณีอื่นต้องใช้คีย์ Spotify ของคุณเอง ซึ่ง Spotify ให้เฉพาะบัญชี Premium
- คีย์นักพัฒนา TIDAL ฟรี: แอปจะเปิดหน้าที่ถูกต้องและแสดงทุกขั้นตอน

## ขั้นตอนทีละขั้น

1. **เชื่อมต่อ TIDAL** (*Accounts → Add connector → TIDAL*): แอปจะแสดงทุกขั้นตอน
2. **เชื่อมต่อ Spotify**
3. *Syncs → New sync*: ต้นทางเป็น *TIDAL* และเพลย์ลิสต์ ปลายทางเป็น *Spotify* และ *Create a new playlist* สำหรับเพลงโปรด ให้เลือก *Liked songs* ทั้งสองฝั่ง ส่วนอัลบั้มที่บันทึกไว้และศิลปินที่ติดตามมีการซิงก์แยกของแต่ละอย่าง
4. เปิด **Preview** แล้วเริ่มซิงก์ หากต้องการดูสิ่งที่ Spotify ไม่มี ให้แตะสถานะบนการ์ดของการซิงก์ เช่น *Not found: 3* ส่วนบน Desktop และ Docker การ์ดมีลิงก์ *Review*

**หลายเพลย์ลิสต์พร้อมกัน**: ในแอป Android ใช้ *Tools → Transfer many playlists* ส่วนบน Desktop และ Docker ให้เปิด TIDAL ใน *Playlists* เลือกเพลย์ลิสต์ เลือก Spotify ใน *Copy the ticked playlists to* หากต้องการให้ซิงก์ต่อไป ให้เลือก *Keep them in sync (daily)* ด้วย แล้วกด *Copy* การคัดลอกจะเริ่มทันทีโดยไม่มีตัวอย่าง

## ข้อควรรู้

- หากใช้คีย์ Spotify ของคุณเอง ระบบจะค้นหาเพลงด้วย ISRC ซึ่งเป็นรหัสของการบันทึกเสียงที่ TIDAL ให้มา หาก Spotify มีการบันทึกเสียงเดียวกัน ก็จะพบเพลงนั้นพอดี การลงชื่อเข้าใช้แบบไม่ใช้คีย์ค้นหาด้วยรหัสนี้ไม่ได้ จึงตัดสินจากชื่อเพลง ศิลปิน และความยาว
- ทิศทางกลับกัน: [จาก Spotify ไป TIDAL](yai-spotify-pai-tidal)

[เริ่มต้นใช้งาน](roem-ton) · [การแก้ไขปัญหา](kan-kaekhai-panha) · [หน้าคู่มือทั้งหมด](./)

{% include related-transfers.html %}
