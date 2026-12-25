---
title: Chuyển danh sách phát trên YouTube Music sang Spotify
description: Sao chép miễn phí danh sách phát và bài hát đã thích từ YouTube Music sang Spotify, đồng thời giữ chúng luôn đồng bộ. Mã nguồn mở, dùng trên Android, Windows, macOS, Linux và Docker, không cần tài khoản.
lang: vi
i18n: ytm-spotify
faq: transfer
---

# Chuyển danh sách phát trên YouTube Music sang Spotify

Trackhop chuyển danh sách phát và các bài hát đã thích trên YouTube Music sang Spotify, đồng thời có thể
**giữ chúng luôn đồng bộ** sau đó, theo cách thủ công hoặc theo lịch. Miễn phí và mã nguồn mở, không cần
tài khoản Trackhop: mọi thứ đều chạy trên điện thoại hoặc máy tính của bạn.

## Bạn cần gì

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) trên Android 8.0 trở lên (cũng có trên
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), hoặc [Trackhop Desktop](desktop) cho
  Windows, macOS và Linux, hoặc [máy chủ Docker](docker).
- Tài khoản Google của bạn để dùng YouTube Music và một tài khoản Spotify.
  Với ứng dụng Android, tài khoản Spotify miễn phí là đủ: bản từ GitHub hoặc F-Droid dùng được ngay, bản
  từ Google Play hoặc AppGallery cần thêm [Trackhop Bridge](google-play-version) miễn phí. Các trường hợp
  khác cần khóa Spotify của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium.

## Các bước thực hiện

1. **Kết nối YouTube Music** (*Accounts → Add connector → YouTube Music*): đăng nhập trên trang của Google.
2. **Kết nối Spotify**.
3. **Một danh sách phát:** *Syncs → New sync*, chọn nguồn là *YouTube Music* và danh sách phát (hoặc *Liked songs*),
   đích là *Spotify* và *create a new playlist*. **Nhiều danh sách cùng lúc:** *Tools → Transfer many
   playlists*.
   Mục này có trong ứng dụng Android; trên Desktop và Docker, hãy mở dịch vụ trong *Playlists*, đánh dấu
   các danh sách phát, chọn Spotify ở *Copy the ticked playlists to*, đánh dấu *Keep them in sync (daily)* nếu bạn muốn tiếp tục đồng bộ, rồi nhấn *Copy*: việc sao chép bắt đầu ngay, không có bản xem trước.
   Bài hát đã thích, album và nghệ sĩ: tạo một *New sync* riêng cho từng loại. Với khóa Google của riêng bạn, Trackhop chỉ đọc được danh sách phát và bài hát đã thích.
   *Transfer many playlists* dùng lại mục đã có trong *Syncs* của danh sách phát giữa hai dịch vụ này; *New sync* tạo thêm một mục mới.
4. Chọn **Preview**, chạy đồng bộ, rồi kiểm tra phần **review** để xem có nội dung nào không có trên Spotify.

## Điều cần biết

- YouTube Music có cả bài hát và video: tiêu đề của video được đọc dưới dạng "nghệ sĩ - tiêu đề" để tìm
  bài hát trên Spotify. Nếu Spotify chỉ có phiên bản khác của một bài hát, Trackhop có thể thêm phiên bản đó.
  Kết quả chưa chắc chắn nằm trong phần **review** sau khi đồng bộ. Không phải phiên bản khác nào cũng có ở đó, ví dụ bản remaster:
  nếu phiên bản quan trọng với bạn, hãy xem cả danh sách phát.
- Đồng bộ theo lịch giúp Spotify luôn được cập nhật khi danh sách phát trên YouTube Music có thêm bài hát;
  **mirror removals** cũng đồng bộ cả việc xóa bài hát.
- Chiều ngược lại: [Chuyển Spotify sang YouTube Music](spotify-to-youtube-music).

[Bắt đầu](getting-started) · [Khắc phục sự cố](troubleshooting) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
