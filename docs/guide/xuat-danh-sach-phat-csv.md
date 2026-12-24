---
title: "Xuất danh sách phát Spotify hoặc YouTube Music ra CSV hay M3U"
description: "Lưu danh sách phát Spotify, YouTube Music, Apple Music, TIDAL hoặc Deezer thành CSV, M3U, XSPF hoặc JSON, và sao lưu tất cả theo lịch. Miễn phí, mã nguồn mở."
lang: vi
i18n: export-playlist-csv
---

# Xuất danh sách phát ra CSV hoặc M3U

Trackhop lưu danh sách phát của bất kỳ dịch vụ nào đã kết nối thành một tệp thuộc về bạn: **CSV** cho bảng tính, **M3U** hoặc **XSPF** cho trình phát nhạc, **JSON** cho tập lệnh. Trackhop cũng sao lưu **tất cả** danh sách phát cùng lúc, bằng tay hoặc theo lịch, nên một tài khoản bị xóa sẽ không cuốn chúng đi.

## Xuất một danh sách phát

1. Kết nối dịch vụ (*Accounts → Add connector*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Tools → Export a playlist*: chọn danh sách và định dạng, rồi lưu tệp ở nơi bạn muốn (bộ nhớ điện thoại, Drive, Nextcloud…).

Podcast bạn theo dõi cũng xuất được, ở dạng **OPML**, định dạng của AntennaPod, Pocket Casts và Podcast Addict. Tệp OPML được nhập như một tệp danh sách phát, và đồng bộ sang podcast theo dõi trên Spotify hoặc Deezer sẽ thêm chúng ở đó.

## Sao lưu tất cả

*Tools → Backup & restore → Back up all playlists now* lưu mọi danh sách phát và bài hát đã thích của từng dịch vụ đã kết nối thành các tệp có ghi ngày, và giữ những phiên bản gần nhất của mỗi danh sách. Chọn thư mục và lịch, việc sao lưu sẽ tự diễn ra, với các tệp được sao chép vào một thư mục bên ngoài ứng dụng.

Cùng trang đó lưu toàn bộ thiết lập Trackhop (các đồng bộ, cài đặt, những kết quả ghép bạn đã chọn) vào một tệp `.trackhop`, để khôi phục trên điện thoại mới hoặc trong [Trackhop Desktop](desktop).

## Và đưa trở lại {#and-back-in}

Tệp CSV, M3U, XSPF, JSPF, WPL/ZPL, XML của iTunes, XML của rekordbox, JSON hoặc danh sách văn bản thường cũng có thể là **nguồn** của một đồng bộ: *Tools → File playlists → Import file*, rồi đồng bộ với bất kỳ dịch vụ nào. Đó là cách chuyển danh sách phát từ một dịch vụ mà Trackhop không kết nối được, hoặc khôi phục từ bản sao lưu.

- Các tệp xuất cá nhân được nhận ra qua nội dung, dù tên tệp là gì: CSV của **Shazam**, CSV của **Exportify** (giữ tên bài, nghệ sĩ, album, thời lượng và ISRC) và **JSPF**, định dạng của ListenBrainz.
- Tệp lớn bao nhiêu cũng được: thư viện lớn được đọc từng phần, rồi hiện các danh sách phát bên trong để bạn đánh dấu. Tệp bị cắt dở sẽ bị từ chối, không bao giờ chỉ đọc một nửa.
- Sau khi nhập, *Send to a service* biến danh sách đó thành nguồn của một đồng bộ mới.
- Tệp M3U, PLS và văn bản thường chỉ có một tên cho mỗi bài. "Nghệ sĩ - Tên bài" được đọc đúng như đã viết; nếu tệp của bạn viết khác, hãy chọn trong *Track names in files* (menu ⋮) hoặc tự viết mẫu: cú pháp kèm ví dụ có trong [hướng dẫn tiếng Anh](export-playlist-csv#and-back-in).

[Bắt đầu](bat-dau) · [Khắc phục sự cố](khac-phuc-su-co) · [Tất cả trang hướng dẫn](./)
