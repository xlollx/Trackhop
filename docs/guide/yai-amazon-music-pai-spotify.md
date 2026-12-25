---
title: "ย้ายเพลย์ลิสต์ Amazon Music ไป Spotify ฟรี"
description: "ย้ายเพลย์ลิสต์ Amazon Music ไป Spotify หรือกลับกัน ฟรี ไม่จำกัด และซิงก์ให้ตรงกันด้วยแอป Android แบบโอเพนซอร์ส ไม่ต้องมีบัญชี Trackhop"
lang: th
i18n: amazon-music-to-spotify
faq: transfer
---

# ย้ายเพลย์ลิสต์ Amazon Music ไป Spotify

Amazon Music ไม่มีช่องทางสาธารณะให้แอปอื่นอ่านเพลย์ลิสต์ของคุณ บริการย้ายเพลงส่วนใหญ่จึงไม่รองรับหรือคิดเงิน Trackhop ลงชื่อเข้าใช้ Amazon Music บนหน้าเว็บของ Amazon เอง คัดลอกเพลย์ลิสต์ไป Spotify หรือกลับกัน และ**ซิงก์ให้ตรงกันต่อไป**ได้ ฟรีและเป็นโอเพนซอร์ส ใช้บน Android

## สิ่งที่ต้องมี

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) จาก GitHub หรือ [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) บน Android 8.0 หรือใหม่กว่า หากใช้เวอร์ชัน Google Play หรือ AppGallery ต้องมีแอปฟรี [Trackhop Bridge](google-play-version-th) ด้วย
- บัญชี Amazon Music (Prime หรือ Unlimited) และบัญชี Spotify

## ขั้นตอนทีละขั้น

1. **เชื่อมต่อ Amazon Music** (*Accounts → Add connector → Amazon Music*) แล้วลงชื่อเข้าใช้บนหน้าเว็บของ Amazon
2. **เชื่อมต่อ Spotify**
3. *Syncs → New sync*: เลือกต้นทางเป็น *Amazon Music* และเพลย์ลิสต์ เลือกปลายทางเป็น *Spotify* และ *create a new playlist* (หรือกลับกัน) หากต้องการย้ายหลายเพลย์ลิสต์พร้อมกัน ใช้ *Tools → Transfer many playlists*
4. ดู**ตัวอย่าง** เริ่มซิงก์ แล้วเปิด **review** (แตะสถานะบนการ์ดของการซิงก์ เช่น *Not found: 3*) เพื่อดูเพลงที่ต้องเลือก

## ข้อควรรู้

- Trackhop เข้าถึง Amazon Music ผ่านช่องทางของเครื่องเล่นบนเว็บ ซึ่งไม่ใช่ช่องทางอย่างเป็นทางการ ตอนนี้ใช้งานได้ และอาจต้องอัปเดตเมื่อ Amazon เปลี่ยนเครื่องเล่น
- ใช้ได้บนโทรศัพท์เท่านั้น: [Trackhop Desktop](desktop) และ [Docker](docker) ไม่ลงชื่อเข้าใช้ Amazon Music
- Amazon Music ไม่ให้ ISRC (รหัสของการบันทึกเสียง) การจับคู่จึงอาศัยชื่อเพลง ศิลปิน และความยาวเป็นหลัก รายการที่ไม่แน่ใจอาจถูกเพิ่มเข้าไป และจะแสดงใน review ภายหลัง
- เมื่อย้ายไป Amazon Music คุณนำเพลงที่ถูกใจ อัลบั้มที่บันทึกไว้ และศิลปินที่ติดตามไปได้ด้วย: ดู[จาก Spotify ไป Amazon Music](yai-spotify-pai-amazon-music)

[เริ่มต้นใช้งาน](roem-ton) · [การแก้ไขปัญหา](kan-kaekhai-panha) · [หน้าคู่มือทั้งหมด](./)

{% include related-transfers.html %}
