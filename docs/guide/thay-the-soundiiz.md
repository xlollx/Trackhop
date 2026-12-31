---
title: Giải pháp thay thế Soundiiz miễn phí, mã nguồn mở
description: "Giải pháp thay thế Soundiiz miễn phí, mã nguồn mở, không giới hạn số bài hát. Trackhop chuyển danh sách phát giữa Spotify, Apple Music và YouTube Music, đồng thời giữ các danh sách phát luôn đồng bộ."
lang: vi
i18n: soundiiz
---

# Giải pháp thay thế Soundiiz miễn phí, mã nguồn mở

[Soundiiz](https://soundiiz.com) là một dịch vụ web giúp chuyển danh sách phát giữa các
dịch vụ nhạc. Trackhop cũng chuyển danh sách phát tương tự, nhưng
được xây dựng cho những gì diễn ra sau đó: **giữ các danh sách phát luôn giống nhau theo thời
gian**, theo lịch, không cần tài khoản, không cần thuê bao và không giới hạn số bài hát hay danh
sách phát. Trackhop chạy trên chính điện thoại hoặc máy tính của bạn, nên bạn không bao giờ phải
giao tài khoản nhạc của mình cho bên thứ ba.

## So sánh

| | Trackhop | Soundiiz |
|---|---|---|
| Chi phí | Miễn phí, đầy đủ mọi tính năng | Gói miễn phí có giới hạn; các gói trả phí có nhiều tính năng hơn |
| Chuyển danh sách phát | Toàn bộ cùng lúc hoặc từng danh sách, không giới hạn số bài hát | Gói miễn phí: mỗi lần một danh sách phát, có giới hạn số bài hát bạn có thể chọn; chuyển hàng loạt phải trả phí |
| Giữ danh sách phát đồng bộ | Tự động đồng bộ theo lịch (từ hàng giờ đến hàng tuần), gồm cả bài được thêm và, nếu bạn muốn, bài đã xóa | Gói miễn phí: một lần đồng bộ; các gói trả phí: nhiều hơn |
| Tài khoản | Không cần | Tài khoản Soundiiz |
| Nơi chạy | Trên điện thoại Android, máy tính ([Windows, macOS, Linux](desktop)) hoặc máy chủ của riêng bạn ([Docker](docker)) | Trong trình duyệt, hoặc ứng dụng cho iPhone và Android |
| Ai giữ thông tin đăng nhập dịch vụ nhạc của bạn | Chỉ trên thiết bị của bạn, được mã hóa | Bạn cấp cho dịch vụ quyền truy cập từng tài khoản nhạc |
| Máy chủ nhạc cá nhân | Navidrome và các máy chủ Subsonic khác, Jellyfin, Plex | Cũng có trong danh sách: Navidrome và các máy chủ Subsonic khác, Jellyfin, Emby, Plex |
| Mã nguồn | Mở (AGPL-3.0) | Không được nhắc đến trên các trang của dịch vụ |

{% include rival-facts.html of="soundiiz" %}

## Khi nào Soundiiz là lựa chọn tốt hơn

- Khi bạn cần **chuyển một lần ngay trên trình duyệt**, không phải cài đặt gì.
- Khi bạn dùng một dịch vụ mà Trackhop chưa hỗ trợ, chẳng hạn Beatport hoặc Pandora.

## Khi nào Trackhop phù hợp hơn

- Bạn dùng **hai dịch vụ lâu dài** (Spotify ở nhà, YouTube Music trên ô tô, một máy chủ Navidrome
  cho các tệp của riêng bạn) và muốn mọi nơi đều có cùng danh sách phát, tự động được cập nhật.
- Bạn có **những danh sách phát lớn** hoặc rất nhiều danh sách phát, và không muốn phải chia nhỏ
  để chuyển.
- Bạn không muốn **giao tài khoản nhạc của mình cho một dịch vụ trực tuyến**.
- Bạn muốn **sao lưu** danh sách phát thành tệp theo lịch.

## Chuyển sang Trackhop

1. Cài đặt [Trackhop](getting-started) trên Android hoặc [Trackhop Desktop](desktop) trên máy tính.
2. Kết nối hai dịch vụ trong **Accounts**.
3. **Syncs → New sync**: chọn danh sách phát nguồn và đích, rồi chọn tần suất chạy. Để chuyển toàn
   bộ thư viện cùng lúc: **Tools → Transfer many playlists**.
   Mục này có trong ứng dụng Android; trên Desktop và Docker, hãy mở dịch vụ trong **Playlists**, đánh dấu
   các danh sách phát, chọn dịch vụ đích rồi nhấn **Copy**.
   Bài hát đã thích, album và nghệ sĩ: tạo một *New sync* riêng cho từng loại, nếu cả hai dịch vụ đều hỗ trợ (Apple Music không nhận nghệ sĩ).
4. Kiểm tra **review** để xem một số ít bài hát mà dịch vụ đích không có: Trackhop sẽ đề xuất bài
   thay thế. Những kết quả chưa chắc chắn đã được thêm cũng nằm ở đó để bạn kiểm tra.

Hướng dẫn từng bước: [Chuyển Spotify sang YouTube Music](spotify-to-youtube-music) ·
[Chuyển Apple Music sang Spotify](apple-music-to-spotify) · [Chuyển Spotify sang TIDAL](spotify-to-tidal) ·
[Chuyển Spotify sang Navidrome, Jellyfin hoặc Plex](spotify-to-navidrome-jellyfin).

## Câu hỏi thường gặp

**Trackhop có thực sự miễn phí không?** Có: đây là phần mềm tự do theo giấy phép AGPL-3.0, không có
gói trả phí và không có tính năng nào bị khóa sau tường phí. Không phiên bản nào có quảng cáo.

**Trackhop có hoạt động trên iPhone không?** {% include iphone-app.html no="Không có ứng dụng dành cho iPhone." %} Trên máy tính,
[Trackhop Desktop](desktop) có các chức năng của ứng dụng điện thoại;
trên máy chủ tại nhà, [Docker](docker) giúp các lượt đồng bộ của bạn chạy suốt ngày đêm và trang của
ứng dụng có thể được thêm vào màn hình chính của iPhone.
Trên Desktop và Docker, Spotify cần khóa của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium.
Ở đó, Apple Music và Amazon Music đang ở bản xem trước, [qua trình duyệt](desktop#sign-in-with-the-browser); trên Linux và Docker, Amazon Music chỉ hoạt động sau khi bạn chấp nhận một thông báo.

{% include iphone-alpha.html %}

**Tôi có thể tiếp tục dùng Soundiiz không?** Tất nhiên: Trackhop làm việc trực tiếp với chính các danh
sách phát, bất kể chúng được chuyển đến đó bằng cách nào.

[Tất cả trang hướng dẫn](./) · [Giải pháp thay thế TuneMyMusic](tunemymusic-alternative)
