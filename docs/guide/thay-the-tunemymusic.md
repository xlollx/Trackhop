---
title: Giải pháp thay thế TuneMyMusic miễn phí, mã nguồn mở
description: "Miễn phí, mã nguồn mở và không giới hạn số bài hát: Trackhop chuyển danh sách phát giữa Spotify, Apple Music và YouTube Music, đồng thời tự động đồng bộ chúng."
lang: vi
i18n: tunemymusic
---

# Giải pháp thay thế TuneMyMusic miễn phí, mã nguồn mở

[TuneMyMusic](https://www.tunemymusic.com) là một dịch vụ web để chuyển danh sách phát từ
dịch vụ nhạc này sang dịch vụ khác. Trackhop cũng thực hiện việc chuyển như vậy, rồi còn làm thêm: **duy trì
đồng bộ các danh sách phát** theo lịch, miễn phí, không cần tài khoản và không giới hạn số bài hát. Ứng dụng chạy trên
chính điện thoại hoặc máy tính của bạn, nên tài khoản nhạc của bạn vẫn luôn thuộc về bạn.

## So sánh song song

| | Trackhop | TuneMyMusic |
|---|---|---|
| Giá | Miễn phí, đầy đủ mọi tính năng | Dùng thử miễn phí, có giới hạn số bài hát miễn phí; chuyển không giới hạn ở Premium |
| Duy trì đồng bộ danh sách phát | Mỗi lần đồng bộ, theo lịch (hằng giờ đến hằng tuần), thêm bài hát và, nếu muốn, xóa bài hát | Tự động đồng bộ ở Premium |
| Tài khoản | Không cần | Các dịch vụ nhạc của bạn, qua trang web của dịch vụ này |
| Nơi chạy | Trên điện thoại Android, máy tính ([Windows, macOS, Linux](desktop)) hoặc máy chủ riêng của bạn ([Docker](docker)) | Trong trình duyệt |
| Ai lưu thông tin đăng nhập vào tài khoản nhạc của bạn | Chỉ thiết bị của bạn, có mã hóa | Bạn cấp cho dịch vụ quyền truy cập từng tài khoản nhạc |
| Máy chủ nhạc riêng | Navidrome và các máy chủ Subsonic khác, Jellyfin, Plex | Không nằm trong danh sách các dịch vụ được hỗ trợ |
| Mã nguồn | Mở (AGPL-3.0) | Không được nhắc đến trên các trang của dịch vụ |

{% include rival-facts.html of="tunemymusic" %}

## Khi nào TuneMyMusic là lựa chọn tốt hơn

- **Chuyển nhanh từ trình duyệt**, không cần cài đặt gì.
- Một dịch vụ mà Trackhop không kết nối được, chẳng hạn KKBOX hoặc Pandora.

## Khi nào Trackhop phù hợp hơn

- Bạn **đã đổi dịch vụ nhưng vẫn giữ dịch vụ cũ**, hoặc dùng cả hai cùng lúc, và muốn có cùng các danh sách phát
  trên cả hai, tự động được cập nhật.
- Bạn có **các danh sách phát lớn** hoặc cần chuyển cả một thư viện, không giới hạn và không cần thuê bao.
- Bạn **không muốn chia sẻ tài khoản nhạc của mình với một dịch vụ trực tuyến**.
- Bạn muốn dùng **Navidrome, Jellyfin hoặc Plex**: nhạc của riêng bạn, trong cùng các danh sách phát với
  dịch vụ phát trực tuyến của bạn.

## Chuyển sang Trackhop

1. Cài đặt [Trackhop](getting-started) trên Android hoặc [Trackhop Desktop](desktop) trên máy tính.
2. Kết nối hai dịch vụ trong **Accounts**.
3. **Syncs → New sync**: chọn danh sách phát nguồn và danh sách phát đích, rồi chọn tần suất
   chạy. Để xử lý nhiều danh sách phát cùng lúc: **Tools → Transfer many playlists**.
   Mục này có trong ứng dụng Android; trên Desktop và Docker, hãy mở dịch vụ trong **Playlists**, đánh dấu
   các danh sách phát, chọn dịch vụ đích rồi nhấn **Copy**.
4. Kiểm tra mục **review** đối với số ít bài hát mà dịch vụ đích không có: Trackhop gợi ý
   các bài thay thế. Những kết quả chưa chắc chắn đã được thêm cũng nằm ở đó để bạn kiểm tra.

Hướng dẫn từng bước: [Spotify sang YouTube Music](spotify-to-youtube-music) ·
[Apple Music sang Spotify](apple-music-to-spotify) · [Spotify sang TIDAL](spotify-to-tidal) ·
[Spotify sang Navidrome, Jellyfin hoặc Plex](spotify-to-navidrome-jellyfin).

## Câu hỏi thường gặp

**Trackhop có thực sự miễn phí không?** Có: phần mềm miễn phí theo giấy phép AGPL-3.0, không có gói trả phí và không giới hạn số bài
hát. Không bản dựng nào có quảng cáo.

**Ứng dụng có hoạt động trên iPhone không?** {% include iphone-app.html no="Không có ứng dụng dành cho iPhone." %} Trên máy tính, [Trackhop Desktop](desktop) thực hiện
những việc như ứng dụng điện thoại; trên máy chủ tại nhà, [Docker](docker) chạy các lần đồng bộ của bạn liên tục
và trang của ứng dụng có thể được thêm vào màn hình chính của iPhone.
Trên Desktop và Docker, Spotify cần khóa của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium.
Ở đó, Apple Music và Amazon Music đang ở bản xem trước, [qua trình duyệt](desktop#sign-in-with-the-browser); trên Linux và Docker, Amazon Music chỉ hoạt động sau khi bạn chấp nhận một thông báo.

{% include iphone-alpha.html %}

**Ứng dụng có chuyển cả bài hát đã thích và album không?** Bài hát đã thích, album đã lưu và nghệ sĩ đang theo dõi đều có thể
là nguồn của một lần đồng bộ, ngoài các danh sách phát.

[Tất cả trang hướng dẫn](./) · [Giải pháp thay thế Soundiiz](soundiiz-alternative)
