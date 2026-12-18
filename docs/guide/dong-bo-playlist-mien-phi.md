---
title: Đồng bộ playlist miễn phí giữa Spotify, YouTube Music, Apple Music và nhiều dịch vụ khác
description: Đồng bộ playlist miễn phí giữa Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Navidrome, Jellyfin và Plex. Không cần gói thuê bao, không giới hạn bài hát, không cần tài khoản. Mã nguồn mở, chạy trên Android, Windows, macOS, Linux và Docker.
lang: vi
i18n: transfer
faq: transfer
---

# Đồng bộ playlist miễn phí, không kèm điều kiện

Hầu hết các dịch vụ đồng bộ playlist chỉ miễn phí đến một mức nào đó: mỗi lần chỉ một playlist, giới hạn số bài hát,
và tính năng đồng bộ tự động thì yêu cầu gói thuê bao. Trackhop **miễn phí với đầy đủ mọi tính năng**: mọi
lần đồng bộ, mọi playlist, mọi bài hát, theo lịch, trong suốt thời gian bạn sử dụng. Đây là phần mềm mã nguồn mở và
chạy ngay trên điện thoại hoặc máy tính của bạn, nên không có chi phí máy chủ phải trả và cũng không có gì để bán thêm cho bạn.

## "Miễn phí" nghĩa là gì ở đây

- **Không có gói trả phí.** Không có tính năng nào cần mở khóa: đồng bộ theo lịch, mirror removals, bài hát đã thích,
  các playlist lớn và mọi dịch vụ đều có trong cùng một ứng dụng miễn phí.
- **Không giới hạn số bài hát hoặc playlist.** Chuyển toàn bộ thư viện trong một lần, hoặc đồng bộ hàng chục playlist.
- **Không cần tài khoản.** Bạn không phải đăng ký Trackhop; bạn chỉ cần kết nối các dịch vụ nhạc mà mình sử dụng.
- **Thông tin đăng nhập của bạn luôn ở lại với bạn.** Thông tin này được mã hóa khi lưu trên thiết bị của bạn, không bao giờ
  nằm trên máy chủ của Trackhop (vì Trackhop không có máy chủ nào).
- **Không quảng cáo** trong mọi phiên bản: [GitHub](https://github.com/xlollx/Trackhop/releases/latest),
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), các cửa hàng ứng dụng, [Trackhop Desktop](desktop)
  và [máy chủ Docker](docker).
- **Mã nguồn mở** (AGPL-3.0): bất kỳ ai cũng có thể đọc mã, tự biên dịch và kiểm tra hoạt động của ứng dụng.

## Bạn có thể đồng bộ những gì

- **Dịch vụ**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer và máy chủ
  Navidrome/Subsonic, Jellyfin hoặc Plex của riêng bạn.
- **Nội dung**: playlist, bài hát đã thích và mục yêu thích, album đã lưu.
- **Tần suất**: thủ công, mỗi giờ, mỗi 6 giờ, hằng ngày hoặc hằng tuần. Các bài hát mới sẽ được thêm vào
  đích; với **mirror removals**, những bài hát đã bị xóa cũng sẽ được xóa khỏi đích. Bản xem trước sẽ hiển thị trước lần chạy đầu tiên, và
  việc xóa nhiều bài hát sẽ chờ bạn xác nhận.

Tìm hiểu thêm về cách đồng bộ hoạt động: [Giữ các playlist luôn đồng bộ](sync-playlists).

## Trackhop chạy được ở đâu

| | Phù hợp với |
|---|---|
| [Ứng dụng Android](getting-started) | Đồng bộ từ điện thoại, theo lịch |
| [Trackhop Desktop](desktop) (Windows, macOS, Linux) | Máy tính bạn sử dụng hằng ngày; đồng bộ khi máy đang bật |
| [Máy chủ Docker](docker) | NAS, máy chủ tại nhà hoặc Raspberry Pi: đồng bộ suốt ngày đêm |

## Bắt đầu trong ba bước

1. Cài đặt Trackhop ([Android](getting-started), [máy tính](desktop) hoặc [Docker](docker)).
2. Kết nối hai dịch vụ trong *Accounts → Add connector*.
3. Chọn playlist nguồn và đích, đặt lịch đồng bộ, rồi xem bản xem trước trước khi chạy lần đầu.

## Các cặp phổ biến

- [Spotify sang YouTube Music](spotify-to-youtube-music) · [YouTube Music sang Spotify](youtube-music-to-spotify)
- [Spotify sang Apple Music](spotify-to-apple-music) · [Apple Music sang Spotify](apple-music-to-spotify)
- [Spotify sang TIDAL](spotify-to-tidal) · [TIDAL sang Spotify](tidal-to-spotify)
- [Spotify sang Deezer](spotify-to-deezer) · [Deezer sang Spotify](deezer-to-spotify)
- [Spotify sang Amazon Music](spotify-to-amazon-music) · [Amazon Music sang Spotify](amazon-music-to-spotify)
- [Spotify sang Navidrome, Jellyfin hoặc Plex](spotify-to-navidrome-jellyfin)

Bạn đang chuyển từ một công cụ trả phí? Hãy xem Trackhop được so sánh như thế nào với [Soundiiz](soundiiz-alternative),
[TuneMyMusic](tunemymusic-alternative) và [FreeYourMusic](freeyourmusic-alternative).

[Bắt đầu sử dụng](getting-started) · [Tất cả trang hướng dẫn](./)
