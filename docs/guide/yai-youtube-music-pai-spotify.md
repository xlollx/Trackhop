---
title: ย้ายเพลย์ลิสต์ YouTube Music ไปยัง Spotify
description: คัดลอกเพลย์ลิสต์และเพลงที่ถูกใจจาก YouTube Music ไปยัง Spotify ฟรี พร้อมซิงก์ให้ตรงกันอยู่เสมอ โอเพนซอร์ส ใช้งานได้บน Android, Windows, macOS, Linux และ Docker โดยไม่ต้องมีบัญชี
lang: th
i18n: ytm-spotify
faq: transfer
---

# ย้ายเพลย์ลิสต์ YouTube Music ไปยัง Spotify

Trackhop ย้ายเพลย์ลิสต์และเพลงที่ถูกใจของคุณจาก YouTube Music ไปยัง Spotify และสามารถ **ซิงก์ให้ตรงกันอยู่เสมอ**
ได้ในภายหลัง ทั้งแบบด้วยตนเองหรือตามกำหนดเวลา ฟรีและโอเพนซอร์ส โดยไม่ต้องมีบัญชี Trackhop:
ทุกอย่างทำงานบนโทรศัพท์หรือคอมพิวเตอร์ของคุณ

## สิ่งที่คุณต้องมี

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) สำหรับ Android 8.0 หรือใหม่กว่า (มีให้ดาวน์โหลดทาง
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) ด้วย) หรือ [Trackhop Desktop](desktop) สำหรับ
  Windows, macOS และ Linux หรือ [เซิร์ฟเวอร์ Docker](docker)
- บัญชี Google ของคุณสำหรับ YouTube Music และบัญชี Spotify
  ในแอป Android ใช้บัญชี Spotify แบบฟรีได้: เวอร์ชันจาก GitHub หรือ F-Droid ใช้ได้ทันที ส่วนเวอร์ชันจาก Google Play หรือ AppGallery ต้องเพิ่ม [Trackhop Bridge](google-play-version) ซึ่งฟรี กรณีอื่นต้องใช้คีย์ Spotify ของคุณเอง ซึ่ง Spotify ให้เฉพาะบัญชี Premium

## ขั้นตอนทีละขั้น

1. **เชื่อมต่อ YouTube Music** (*Accounts → Add connector → YouTube Music*): ลงชื่อเข้าใช้ในหน้าของ Google
2. **เชื่อมต่อ Spotify**
3. **หนึ่งเพลย์ลิสต์:** *Syncs → New sync* เลือกต้นทางเป็น *YouTube Music* และเพลย์ลิสต์ (หรือ *Liked songs*)
   เลือกปลายทางเป็น *Spotify* และ *create a new playlist* **หลายเพลย์ลิสต์พร้อมกัน:** *Tools → Transfer many
   playlists*
   ตัวเลือกนี้อยู่ในแอป Android ส่วนใน Desktop และ Docker ให้เปิดบริการใน *Playlists* ทำเครื่องหมายเพลย์ลิสต์ที่ต้องการ เลือก Spotify ใน *Copy the ticked playlists to* หากต้องการให้ซิงก์ต่อไป ให้เลือก *Keep them in sync (daily)* ด้วย แล้วกด *Copy* การคัดลอกจะเริ่มทันทีโดยไม่มีตัวอย่าง
   เพลงที่ถูกใจ อัลบั้ม และศิลปิน: สร้าง *New sync* แยกกันทีละอย่าง เมื่อใช้คีย์ Google ของคุณเอง Trackhop จะอ่านได้เฉพาะเพลย์ลิสต์และเพลงที่ถูกใจ
   *Transfer many playlists* จะใช้ซิงก์ที่เพลย์ลิสต์มีอยู่แล้วระหว่างสองบริการนี้ ส่วน *New sync* จะสร้างซิงก์ใหม่อีกอัน
4. ดู **Preview** แล้วเริ่มซิงก์ จากนั้นตรวจสอบ **review** เพื่อหารายการที่ Spotify ไม่มี

## ข้อควรรู้

- YouTube Music มีทั้งเพลงและวิดีโอปนกัน: ชื่อวิดีโอจะถูกอ่านเป็น "ศิลปิน - ชื่อเพลง" เพื่อค้นหา
  เพลงดังกล่าวใน Spotify หาก Spotify มีเพียงเวอร์ชันอื่นของเพลงนั้น Trackhop อาจเพิ่มเวอร์ชันนั้นให้
  รายการที่จับคู่ได้ไม่แน่ชัดจะแสดงใน **review** หลังซิงก์ แต่บางเวอร์ชัน เช่น รีมาสเตอร์ อาจไม่แสดงที่นั่น
  หากเวอร์ชันสำคัญสำหรับคุณ ให้ดูเพลย์ลิสต์ด้วย
- การซิงก์ตามกำหนดเวลาช่วยให้ Spotify ทันสมัยอยู่เสมอเมื่อเพลย์ลิสต์ YouTube Music มีเพลงเพิ่มขึ้น ส่วน **mirror removals**
  จะซิงก์การลบเพลงด้วยเช่นกัน
- ย้ายกลับทาง: [Spotify ไปยัง YouTube Music](spotify-to-youtube-music)

[เริ่มต้นใช้งาน](getting-started) · [การแก้ไขปัญหา](troubleshooting) · [หน้าคู่มือทั้งหมด](./)

{% include related-transfers.html %}
