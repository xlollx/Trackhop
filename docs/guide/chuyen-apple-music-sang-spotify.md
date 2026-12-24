---
title: Chuyển danh sách phát Apple Music sang Spotify
description: Chuyển danh sách phát và thư viện Apple Music sang Spotify, hoặc giữ chúng luôn đồng bộ, bằng một ứng dụng Android mã nguồn mở miễn phí. Không cần Mac hay iPhone.
lang: vi
i18n: apple-spotify
faq: transfer
---

# Chuyển danh sách phát Apple Music sang Spotify

Bạn đang rời bỏ Apple Music hay sử dụng cả hai dịch vụ? Trackhop chuyển các danh sách phát Apple Music
sang Spotify và, nếu bạn muốn, **giữ chúng luôn đồng bộ** sau đó. Ứng dụng chạy trên điện thoại
Android: không cần Mac, không cần iPhone, không cần dịch vụ chuyển dữ liệu trả phí. (Apple Music đăng
nhập qua một trang web trong ứng dụng, nên tính năng này chỉ dùng được trên điện thoại: Trackhop
Desktop và Docker không kết nối được với Apple Music.)

## Những gì bạn cần

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) trên Android 8.0 trở lên.
- Gói đăng ký Apple Music của bạn và một tài khoản Spotify.
  Với ứng dụng Android, tài khoản Spotify miễn phí là đủ: bản từ GitHub hoặc F-Droid dùng được ngay, bản
  từ Google Play hoặc AppGallery cần thêm [Trackhop Bridge](google-play-version) miễn phí. Các trường hợp
  khác cần khóa Spotify của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium.

## Từng bước thực hiện

1. **Kết nối Apple Music.** *Accounts → Add connector → Apple Music.* Cách nhanh sẽ đăng nhập bằng
   Apple ID của bạn trên trang chính thức của Apple; không cần thiết lập gì thêm.
2. **Kết nối Spotify**, bằng cách nhanh hoặc với khóa dành cho nhà phát triển miễn phí của riêng bạn.
3. **Một danh sách phát:** *Syncs → New sync*, chọn nguồn là *Apple Music* cùng danh sách phát, đích là
   *Spotify* và *create a new playlist*. **Nhiều danh sách cùng lúc:** *Tools → Transfer many playlists*
   sẽ chuyển toàn bộ các danh sách đã chọn trong một lần.
4. **Kiểm tra bản xem trước**, chạy đồng bộ rồi xem phần **review** để xử lý những bản nhạc cần bạn lựa chọn.

## Điều cần biết

- Việc ghép bài hát sử dụng mã ISRC của bản ghi khi cả hai dịch vụ đều có, nên phần lớn các bài hát được
  ghép chính xác; những bài còn lại được ghép theo tên bài, nghệ sĩ và thời lượng.
- **Library** của bạn (các bài hát đã thêm vào Apple Music nhưng không nằm trong danh sách phát nào) cũng
  có thể làm nguồn, cả các album đã lưu của bạn nữa.
- Cứ để tính năng đồng bộ chạy theo lịch, những bài hát mới bạn thêm vào Apple Music sẽ tự động được
  chuyển sang Spotify.

## Các hướng chuyển khác

Việc chuyển từ Spotify sang Apple Music cũng được thực hiện tương tự, và bạn cũng có thể dùng YouTube
Music, TIDAL, Deezer, Amazon Music cùng máy chủ Navidrome, Jellyfin hoặc Plex của riêng mình: chuyển từ
bất kỳ nguồn nào sang bất kỳ đích nào.

[Bắt đầu](getting-started) · [Khắc phục sự cố](troubleshooting) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
