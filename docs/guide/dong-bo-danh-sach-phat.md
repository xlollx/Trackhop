---
title: "Giữ danh sách phát luôn đồng bộ: cách hoạt động"
description: "Đồng bộ theo lịch trong Trackhop hoạt động thế nào: nguồn và đích, tần suất chạy, thêm gì, xóa gì, và những cặp dịch vụ được dùng nhiều nhất."
lang: vi
i18n: sync-playlists
---

# Tự động giữ các danh sách phát luôn đồng bộ

Sao chép một danh sách phát một lần thì dễ; giữ hai bản luôn giống nhau mới là phần mất công. Một **đồng bộ** trong Trackhop ghi nhớ danh sách nguồn và đích, rồi cập nhật đích khi bạn bấm chạy hoặc theo lịch: bài mới được thêm vào, và với **Mirror removals**, bài đã xóa cũng biến mất ở đó.

## Một đồng bộ làm những gì

- **Nguồn và đích**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; cả bài hát đã thích và album đã lưu.
- **Lịch chạy**: mỗi giờ, mỗi 6 giờ, hằng ngày, hằng tuần vào ngày bạn chọn, hoặc vào những ngày nhất định. Trên điện thoại, trên [Trackhop Desktop](desktop) (khi máy tính đang bật) hoặc trên [máy chủ Docker](docker) luôn hoạt động. Đồng bộ tạo trên điện thoại có thể [chuyển cho máy chủ của bạn](phone-and-server). (Ba trang này bằng tiếng Anh.)
- **Cẩn thận ngay từ đầu**: bản xem trước cho thấy những gì sẽ thay đổi trước khi ghi bất cứ thứ gì; việc xóa nhiều bài chờ bạn xác nhận, trừ khi bạn đã đánh dấu rằng nguồn tự thay đổi (*changes by itself*); nếu không đọc được đầy đủ, sẽ không xóa gì.
- **Khi nguồn thay đổi**: chỉ thêm bài mới (mặc định), **sao chép phiên bản mới nhất** (kèm việc xóa) hoặc **giữ mọi bài hát** (lưu trữ: không bao giờ xóa, bài mới thêm vào cuối). Lưu trữ dành cho những danh sách tự thay đổi như Discover Weekly, Release Radar, daylist hoặc bảng xếp hạng: với những nguồn đó, hai lựa chọn hiện ngay bên dưới, và trang Desktop cùng Docker cũng có đúng ba lựa chọn này.
- **Một dịch vụ là đủ**: nguồn và đích có thể là hai danh sách của cùng một tài khoản (Discover Weekly vào danh sách của bạn, trên cùng Spotify), và nếu bạn chỉ có một dịch vụ, ứng dụng sẽ gợi ý sẵn vài ý tưởng. Xem [Với một dịch vụ duy nhất](bat-dau#với-một-dịch-vụ-duy-nhất).
- **Thứ tự**: nếu muốn, đích giữ đúng thứ tự của nguồn, trên Spotify, TIDAL, YouTube Music, Deezer, Jellyfin và Navidrome (trừ lưu trữ).
- **Hai chiều**: một công tắc thêm đồng bộ theo chiều ngược lại, nên bài bạn thêm ở bên này sẽ sang bên kia; với **Removals too**, bài bạn xóa ở một bên cũng biến mất ở bên kia. Chi tiết: [two-way playlist sync](two-way-sync) (bằng tiếng Anh).
- **Gọn gàng**: gắn sao cho đồng bộ hay dùng, đặt tên cho màu sắc, thêm thẻ, rồi tìm và lọc theo chúng ([cách làm](organise-syncs), bằng tiếng Anh). [Thông báo](notification-channels) (bằng tiếng Anh) qua Telegram, ntfy, Discord và các kênh khác cho bạn biết điều gì đã thay đổi.

## Những cặp được dùng nhiều nhất

- [Từ Spotify sang YouTube Music](chuyen-spotify-sang-youtube-music) · [Từ YouTube Music sang Spotify](chuyen-youtube-music-sang-spotify)
- [Từ Spotify sang Apple Music](chuyen-spotify-sang-apple-music) · [Từ Apple Music sang Spotify](chuyen-apple-music-sang-spotify)
- [Từ Deezer sang Spotify](chuyen-deezer-sang-spotify) · [Từ TIDAL sang Spotify](chuyen-tidal-sang-spotify) · [Từ Amazon Music sang Spotify](chuyen-amazon-music-sang-spotify)
- [Chuyển những bài hát bạn đã thích](chuyen-bai-hat-da-thich)
- Bằng tiếng Anh: [Spotify và TIDAL](spotify-to-tidal) · [Spotify và Amazon Music](spotify-to-amazon-music) · [Spotify và Qobuz](spotify-qobuz) · [Apple Music và YouTube Music](apple-music-to-youtube-music) · [Spotify và Navidrome, Jellyfin hoặc Plex của bạn](spotify-to-navidrome-jellyfin)

Chi phí (miễn phí) và những gì cần có: [đồng bộ playlist miễn phí](dong-bo-playlist-mien-phi). Có gì không ổn? [Khắc phục sự cố](khac-phuc-su-co).

[Bắt đầu](bat-dau) · [Tất cả trang hướng dẫn](./)
