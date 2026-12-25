---
title: Chuyển danh sách phát Spotify sang Apple Music
description: Chuyển miễn phí danh sách phát và bài hát đã thích trên Spotify sang Apple Music, đồng thời giữ cho chúng luôn đồng bộ, bằng một ứng dụng Android mã nguồn mở. Không cần tài khoản, không giới hạn, không cần máy Mac.
lang: vi
i18n: spotify-apple
faq: transfer
---

# Chuyển danh sách phát Spotify sang Apple Music

Bạn đang chuyển sang Apple Music hay dùng cả hai? Trackhop sao chép các danh sách phát và bài hát
đã thích trên Spotify của bạn sang Apple Music, đồng thời **giữ cho chúng luôn đồng bộ** sau đó
nếu bạn muốn. Ứng dụng chạy trên điện thoại Android: miễn phí, mã nguồn mở, không cần tài khoản
Trackhop và không giới hạn số lượng bài hát.

## Bạn cần gì

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) trên Android 8.0 trở lên (cũng có trên
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Một gói đăng ký Apple Music và một tài khoản Spotify.
  Với ứng dụng Android, tài khoản Spotify miễn phí là đủ: bản từ GitHub hoặc F-Droid dùng được ngay, bản
  từ Google Play hoặc AppGallery cần thêm [Trackhop Bridge](google-play-version) miễn phí. Các trường hợp
  khác cần khóa Spotify của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium. Với khóa riêng, ứng dụng
  chỉ đọc được những danh sách phát do bạn tạo hoặc tham gia cộng tác.

## Các bước thực hiện

1. **Kết nối Spotify** (*Accounts → Add connector → Spotify*).
2. **Kết nối Apple Music**: đăng nhập bằng Apple ID trên trang của chính Apple, ngay trong ứng dụng.
3. **Một danh sách phát:** *Syncs → New sync*, chọn nguồn là *Spotify* và danh sách phát (hoặc
   *Liked songs*), đích là *Apple Music* và *create a new playlist*. **Nhiều danh sách cùng lúc:**
   *Tools → Transfer many playlists*.
4. **Kiểm tra bản xem trước**, chạy đồng bộ, rồi xem phần **review** để lựa chọn cho những bài hát
   còn cần bạn quyết định.

## Những điều cần biết

- Bài hát được ghép theo mã ISRC của bản thu nếu Apple Music có mã này, sau đó theo tên bài hát,
  nghệ sĩ và thời lượng. Kết quả chưa chắc chắn cũng có thể được thêm: sau đó nó nằm trong phần
  review, cùng với những bài không tìm thấy và các gợi ý.
- Với phương thức đăng nhập bằng Apple ID, quá trình đồng bộ sang Apple Music cũng xóa những bài
  hát đã bị xóa khỏi danh sách phát Spotify. Với token dành cho nhà phát triển, ứng dụng không thể
  làm vậy: API của Apple cho phép ứng dụng thêm bài hát vào danh sách phát nhưng không cho xóa,
  nên quá trình đồng bộ sẽ thêm bài hát mới và ghi rõ trong báo cáo khi có bài hát đã bị xóa khỏi
  danh sách.
- Trên máy tính, [Trackhop Desktop](desktop) và [Docker](docker) đăng nhập vào Apple Music [qua trình duyệt](desktop#sign-in-with-the-browser), ở bản xem trước.

[Bắt đầu sử dụng](getting-started) · [Apple Music sang Spotify](apple-music-to-spotify) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
