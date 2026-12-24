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

## ขั้นตอนทีละขั้น

1. **เชื่อมต่อ TIDAL** (*Accounts → Add connector → TIDAL*): แอปจะแสดงทุกขั้นตอน
2. **Connect Spotify**
3. *Syncs → New sync*: เลือก *TIDAL* เป็นต้นทางและเลือกเพลย์ลิสต์ (หรือ *Liked songs* ซึ่งเป็นเพลงโปรดของคุณ) จากนั้นเลือก *Spotify* เป็นปลายทางและเลือก
   *create a new playlist* หากต้องการย้ายหลายเพลย์ลิสต์พร้อมกัน ให้ใช้ *Tools → Transfer many playlists*
   ตัวเลือกนี้อยู่ในแอป Android ส่วนใน Desktop และ Docker ให้เปิดบริการใน *Playlists* ทำเครื่องหมายเพลย์ลิสต์ที่ต้องการ เลือกปลายทาง แล้วกด *Copy*
4. กด **Preview** แล้วเริ่มซิงค์ จากนั้นตรวจสอบ **review** สำหรับเพลงที่ต้องเลือกด้วยตัวเอง

## ข้อควรรู้

- หากใช้คีย์ Spotify ของคุณเอง ระบบจะค้นหาเพลงด้วย ISRC ซึ่งเป็นรหัสของการบันทึกเสียงที่ TIDAL ให้มา หาก Spotify มีการบันทึกเสียงเดียวกัน ก็จะพบเพลงนั้นพอดี การลงชื่อเข้าใช้แบบไม่ใช้คีย์ค้นหาด้วยรหัสนี้ไม่ได้ จึงตัดสินจากชื่อเพลง ศิลปิน และความยาว
- ทิศทางกลับกัน: [จาก Spotify ไป TIDAL](spotify-to-tidal) (ภาษาอังกฤษ)

[เริ่มต้นใช้งาน](roem-ton) · [การแก้ไขปัญหา](kan-kaekhai-panha) · [หน้าคู่มือทั้งหมด](./)

{% include related-transfers.html %}
