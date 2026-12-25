---
title: ย้ายเพลย์ลิสต์ Spotify ไปยัง Apple Music
description: ย้ายเพลย์ลิสต์และเพลงที่กดถูกใจจาก Spotify ไปยัง Apple Music ฟรี พร้อมซิงก์ให้ตรงกันอยู่เสมอ ด้วยแอป Android โอเพนซอร์ส ไม่ต้องสมัครบัญชี ไม่จำกัดจำนวน และไม่ต้องใช้ Mac
lang: th
i18n: spotify-apple
faq: transfer
---

# ย้ายเพลย์ลิสต์ Spotify ไปยัง Apple Music

กำลังจะย้ายไปใช้ Apple Music หรืออยากใช้ทั้งสองบริการพร้อมกันอยู่ใช่ไหม Trackhop คัดลอกเพลย์ลิสต์และเพลงที่คุณกดถูกใจใน Spotify ไปยัง Apple Music และหากต้องการก็ **ซิงก์ให้ตรงกันอยู่เสมอ** ต่อจากนั้น แอปทำงานบนโทรศัพท์ Android ใช้งานฟรี เป็นโอเพนซอร์ส ไม่ต้องมีบัญชี Trackhop และไม่จำกัดจำนวนเพลง

## สิ่งที่ต้องเตรียม

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) บน Android 8.0 หรือใหม่กว่า (ดาวน์โหลดได้จาก [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) ด้วย)
- การสมัครสมาชิก Apple Music และบัญชี Spotify
  ในแอป Android ใช้บัญชี Spotify แบบฟรีได้: เวอร์ชันจาก GitHub หรือ F-Droid ใช้ได้ทันที ส่วนเวอร์ชันจาก Google Play หรือ AppGallery ต้องเพิ่ม [Trackhop Bridge](google-play-version) ซึ่งฟรี กรณีอื่นต้องใช้คีย์ Spotify ของคุณเอง ซึ่ง Spotify ให้เฉพาะบัญชี Premium เมื่อใช้คีย์ของคุณเอง แอปจะอ่านได้เฉพาะเพลย์ลิสต์ที่คุณสร้างหรือร่วมแก้ไขเท่านั้น

## ทีละขั้นตอน

1. **เชื่อมต่อ Spotify** (*Accounts → Add connector → Spotify*)
2. **เชื่อมต่อ Apple Music**: ลงชื่อเข้าใช้ด้วย Apple ID บนหน้าเว็บของ Apple เองภายในแอป
3. **หนึ่งเพลย์ลิสต์:** *Syncs → New sync* เลือกต้นทางเป็น *Spotify* พร้อมเพลย์ลิสต์ที่ต้องการ (หรือ *Liked songs*) และปลายทางเป็น *Apple Music* พร้อมเลือก *create a new playlist* **หลายเพลย์ลิสต์พร้อมกัน:** *Tools → Transfer many playlists*
4. **ตรวจสอบตัวอย่าง** แล้วกดรัน จากนั้นดูที่ **review** สำหรับเพลงไม่กี่เพลงที่คุณต้องเลือกรายการที่ตรงกัน

## ข้อควรรู้

- ระบบจะจับคู่เพลงจากรหัส ISRC ของการบันทึกเสียงก่อนในกรณีที่ Apple Music มีรหัสนี้ จากนั้นจึงจับคู่ด้วยชื่อเพลง ศิลปิน และระยะเวลา รายการที่จับคู่ได้ไม่แน่ชัดก็อาจถูกเพิ่มด้วย แล้วจะแสดงใน review เช่นเดียวกับเพลงที่หาไม่พบ พร้อมตัวเลือกที่แนะนำ
- เมื่อลงชื่อเข้าใช้ด้วย Apple ID การซิงก์ไปยัง Apple Music จะลบเพลงที่ถูกลบออกจากเพลย์ลิสต์ Spotify ด้วย แต่หากใช้โทเคนสำหรับนักพัฒนาจะทำไม่ได้ เนื่องจาก API ของ Apple อนุญาตให้แอปเพิ่มเพลงในเพลย์ลิสต์ได้ แต่ไม่อนุญาตให้ลบเพลงออก ดังนั้นการซิงก์จะเพิ่มเฉพาะเพลงใหม่ และจะระบุในรายงานเมื่อมีเพลงถูกลบออก
- บนคอมพิวเตอร์ [Trackhop Desktop](desktop) และ [Docker](docker) ลงชื่อเข้าใช้ Apple Music [ผ่านเบราว์เซอร์](desktop#sign-in-with-the-browser) ในรุ่นทดลอง

[เริ่มต้นใช้งาน](getting-started) · [Apple Music ไปยัง Spotify](apple-music-to-spotify) · [หน้าคู่มือทั้งหมด](./)

{% include related-transfers.html %}
