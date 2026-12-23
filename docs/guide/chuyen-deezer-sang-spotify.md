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
3. *Syncs → New sync*: chọn nguồn là *Deezer* cùng một danh sách phát (hoặc *Liked songs*, tức các bài hát yêu thích của bạn), chọn đích là *Spotify*, rồi chọn
   *create a new playlist*. Để chuyển nhiều danh sách phát cùng lúc: *Tools → Transfer many playlists*.
   Mục này có trong ứng dụng Android; trên Desktop và Docker, hãy mở dịch vụ trong *Playlists*, đánh dấu
   các danh sách phát, chọn dịch vụ đích rồi nhấn *Copy*.
4. Chọn **Preview**, chạy đồng bộ, rồi kiểm tra phần **review** để đưa ra lựa chọn cho những bài hát cần thiết.

## Những điều cần biết

- Với gói Deezer Family, hãy chọn hồ sơ có danh sách phát bạn muốn (ứng dụng sẽ hỏi sau khi
  đăng nhập; về sau, chọn *Accounts → ⋮ → Deezer profile*).
- Qua API chính thức của Deezer (chỉ dành cho những người đã có ID ứng dụng: Trackhop không có ID riêng và Deezer không còn
  cấp ID mới), danh sách phát không kèm mã ISRC, nên các bài hát được ghép theo tiêu đề,
  nghệ sĩ, album và thời lượng; tính năng đăng nhập nhanh cũng đọc được cả ISRC. Những kết quả ghép chưa chắc chắn sẽ được
  liệt kê trong phần xem xét: hãy kiểm tra sau khi đồng bộ.
- Có thể đồng bộ danh sách phát Deezer công khai chỉ bằng liên kết, không cần đăng nhập vào Deezer.
- Bạn cũng có thể dùng cách này để chuyển sang YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin và
  Plex.

[Bắt đầu](getting-started) · [Khắc phục sự cố](troubleshooting) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
