---
title: "Chuyển danh sách phát Amazon Music sang Spotify miễn phí"
description: "Chuyển danh sách phát Amazon Music sang Spotify, hoặc ngược lại, miễn phí, không giới hạn, và giữ đồng bộ bằng ứng dụng Android mã nguồn mở."
lang: vi
i18n: amazon-music-to-spotify
faq: transfer
---

# Chuyển danh sách phát Amazon Music sang Spotify

Amazon Music không có cách công khai nào để ứng dụng khác đọc danh sách phát của bạn, nên phần lớn dịch vụ chuyển nhạc bỏ qua hoặc thu phí. Trackhop đăng nhập Amazon Music ngay trên trang của Amazon, sao chép danh sách phát sang Spotify hoặc ngược lại, và có thể **giữ chúng luôn đồng bộ**. Miễn phí, mã nguồn mở, chạy trên Android.

## Bạn cần gì

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) từ GitHub hoặc [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), trên Android 8.0 trở lên. Với bản Google Play hoặc AppGallery, bạn cần thêm ứng dụng miễn phí [Trackhop Bridge](phien-ban-google-play).
- Tài khoản Amazon Music (Prime hoặc Unlimited) và một tài khoản Spotify.

## Các bước thực hiện

1. **Kết nối Amazon Music** (*Accounts → Add connector → Amazon Music*) và đăng nhập trên trang của Amazon.
2. **Kết nối Spotify**.
3. *Syncs → New sync*: nguồn là *Amazon Music* và danh sách phát, đích là *Spotify* và *create a new playlist* (hoặc ngược lại). Nhiều danh sách cùng lúc: *Tools → Transfer many playlists*.
4. Xem **bản xem trước**, chạy đồng bộ, rồi mở **review** (chạm vào trạng thái trên thẻ đồng bộ, ví dụ *Not found: 3*) để xem những gì cần bạn chọn.

## Những điều cần biết

- Trackhop truy cập Amazon Music qua giao diện của trình phát web, không phải giao diện chính thức: hiện nay vẫn chạy tốt, và có thể cần cập nhật khi Amazon thay đổi trình phát.
- Chỉ dùng được trên điện thoại: [Trackhop Desktop](desktop) và [Docker](docker) không đăng nhập Amazon Music.
- Amazon Music không cung cấp ISRC (mã của bản thu), nên việc ghép bài chủ yếu dựa vào tên, nghệ sĩ và thời lượng. Kết quả chưa chắc chắn có thể được thêm, và sau đó nằm trong phần review.
- Sang Amazon Music, bạn cũng chuyển được bài hát đã thích, album đã lưu và nghệ sĩ theo dõi: xem [Từ Spotify sang Amazon Music](chuyen-spotify-sang-amazon-music).

[Bắt đầu](bat-dau) · [Khắc phục sự cố](khac-phuc-su-co) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
