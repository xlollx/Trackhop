---
title: "Chuyển danh sách phát TIDAL sang Spotify miễn phí"
description: "Chuyển danh sách phát, bài hát yêu thích, album đã lưu và nghệ sĩ theo dõi từ TIDAL sang Spotify, miễn phí, không giới hạn số bài, và giữ chúng luôn đồng bộ."
lang: vi
i18n: tidal-to-spotify
faq: transfer
---

# Chuyển danh sách phát TIDAL sang Spotify

Trackhop đưa danh sách phát TIDAL, bài hát yêu thích, album đã lưu và nghệ sĩ bạn theo dõi sang Spotify, sau đó có thể **giữ chúng luôn đồng bộ**. Miễn phí và mã nguồn mở, không cần tài khoản Trackhop, không giới hạn số bài hát.

## Bạn cần gì

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) trên Android 8.0 trở lên (cũng có trên
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), hoặc [Trackhop Desktop](desktop) /
  [máy chủ Docker](docker).
- Tài khoản TIDAL và tài khoản Spotify của bạn.
  Với ứng dụng Android, tài khoản Spotify miễn phí là đủ: bản từ GitHub hoặc F-Droid dùng được ngay, bản
  từ Google Play hoặc AppGallery cần thêm [Trackhop Bridge](phien-ban-google-play) miễn phí. Các trường hợp
  khác cần khóa Spotify của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium.
- Một khóa nhà phát triển TIDAL miễn phí: ứng dụng mở đúng trang và chỉ từng bước.

## Các bước thực hiện

1. **Kết nối TIDAL** (*Accounts → Add connector → TIDAL*): ứng dụng hướng dẫn từng bước.
2. **Kết nối Spotify**.
3. *Syncs → New sync*: nguồn là *TIDAL* và một danh sách phát, đích là *Spotify* và *Create a new playlist*. Với bài hát yêu thích, hãy chọn *Liked songs* ở cả hai bên; album đã lưu và nghệ sĩ theo dõi mỗi loại có đồng bộ riêng.
4. Mở **Preview** rồi chạy đồng bộ. Để xem những gì Spotify không có, chạm vào trạng thái trên thẻ đồng bộ, ví dụ *Not found: 3*; trên Desktop và Docker, thẻ có liên kết *Review*.

**Nhiều danh sách phát cùng lúc**: trong ứng dụng Android, *Tools → Transfer many playlists*. Trên Desktop và Docker, mở TIDAL trong *Playlists*, đánh dấu các danh sách phát, chọn Spotify ở *Copy the ticked playlists to*, đánh dấu *Keep them in sync (daily)* nếu bạn muốn tiếp tục đồng bộ, rồi nhấn *Copy*: việc sao chép bắt đầu ngay, không có bản xem trước.

## Những điều cần biết

- Với khóa Spotify của riêng bạn, bài hát được tìm theo ISRC, mã của bản thu mà TIDAL cung cấp: nếu Spotify có đúng bản thu đó, nó sẽ được tìm thấy. Cách đăng nhập không cần khóa không tìm được theo mã này, nên tên bài, nghệ sĩ và thời lượng sẽ quyết định.
- Chiều ngược lại: [Từ Spotify sang TIDAL](chuyen-spotify-sang-tidal).

[Bắt đầu](bat-dau) · [Khắc phục sự cố](khac-phuc-su-co) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
