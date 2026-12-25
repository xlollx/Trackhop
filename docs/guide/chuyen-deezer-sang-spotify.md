---
title: Chuyển danh sách phát Deezer sang Spotify
description: Chuyển miễn phí danh sách phát và bài hát yêu thích trên Deezer sang Spotify, đồng thời giữ chúng luôn đồng bộ. Mã nguồn mở, hỗ trợ Android, Windows, macOS, Linux và Docker.
lang: vi
i18n: deezer-spotify
faq: transfer
---

# Chuyển danh sách phát Deezer sang Spotify

Trackhop sao chép các danh sách phát và bài hát yêu thích trên Deezer của bạn sang Spotify và có thể **giữ chúng luôn đồng bộ**.
Miễn phí, mã nguồn mở, không cần tài khoản Trackhop và không giới hạn số lượng bài hát.

## Bạn cần gì

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) trên Android 8.0 trở lên (cũng có trên
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), hoặc [Trackhop Desktop](desktop) /
  [máy chủ Docker](docker).
- Tài khoản Deezer và tài khoản Spotify của bạn.
  Với ứng dụng Android, tài khoản Spotify miễn phí là đủ: bản từ GitHub hoặc F-Droid dùng được ngay, bản
  từ Google Play hoặc AppGallery cần thêm [Trackhop Bridge](google-play-version) miễn phí. Các trường hợp
  khác cần khóa Spotify của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium.

## Các bước thực hiện

1. **Connect Deezer** (*Accounts → Add connector → Deezer*) và đăng nhập trên trang của Deezer. Trackhop không có ứng dụng Deezer riêng, nên không thể cung cấp chức năng đăng nhập Deezer chính thức cho người dùng mới (phần *Why is there no Deezer?* trong ứng dụng có giải thích); tính năng này có trong các phiên bản GitHub, F-Droid, Desktop và Docker.
2. **Connect Spotify**.
3. *Syncs → New sync*: nguồn là *Deezer* và một danh sách phát, đích là *Spotify* và *Create a new playlist*. Với bài hát yêu thích, hãy chọn *Liked songs* ở cả hai bên. Album đã lưu và nghệ sĩ theo dõi chỉ chuyển được qua API chính thức của Deezer (xem bên dưới), không phải với cách đăng nhập này.
4. Mở **Preview** rồi chạy đồng bộ. Để xem những gì Spotify không có, chạm vào trạng thái trên thẻ đồng bộ, ví dụ *Not found: 3*; trên Desktop và Docker, thẻ có liên kết *Review*.

**Nhiều danh sách phát cùng lúc**: trong ứng dụng Android, *Tools → Transfer many playlists*. Trên Desktop và Docker, mở Deezer trong *Playlists*, đánh dấu các danh sách phát, chọn Spotify ở *Copy the ticked playlists to*, đánh dấu *Keep them in sync (daily)* nếu bạn muốn tiếp tục đồng bộ, rồi nhấn *Copy*: việc sao chép bắt đầu ngay, không có bản xem trước.

## Những điều cần biết

- Với gói Deezer Family, hãy chọn hồ sơ có danh sách phát bạn muốn (ứng dụng sẽ hỏi sau khi
  đăng nhập; về sau, chọn *Accounts → ⋮ → Deezer profile*).
- Qua API chính thức của Deezer (chỉ dành cho những người đã có ID ứng dụng: Trackhop không có ID riêng và Deezer không còn
  cấp ID mới), danh sách phát không kèm mã ISRC, nên các bài hát được ghép theo tiêu đề,
  nghệ sĩ, album và thời lượng; tính năng đăng nhập nhanh cũng đọc được cả ISRC. Kết quả chưa chắc chắn cũng có thể được
  thêm: sau đó nó nằm trong phần **review** để bạn kiểm tra.
- Có thể đồng bộ danh sách phát Deezer công khai chỉ bằng liên kết, không cần đăng nhập vào Deezer.
- Bạn cũng có thể dùng cách này để chuyển sang YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin và
  Plex.

[Bắt đầu](getting-started) · [Khắc phục sự cố](troubleshooting) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
