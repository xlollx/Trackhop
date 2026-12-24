---
title: Đồng bộ danh sách phát Spotify sang YouTube Music
description: Sao chép danh sách phát Spotify sang YouTube Music và tự động giữ danh sách luôn được đồng bộ, miễn phí và mã nguồn mở, ngay trên điện thoại Android của bạn. Không cần tài khoản, không cần máy chủ.
lang: vi
i18n: spotify-ytm
faq: transfer
---

# Đồng bộ danh sách phát Spotify sang YouTube Music

Trackhop sao chép danh sách phát Spotify (hoặc các bài hát bạn đã thích) sang YouTube Music rồi
**giữ danh sách luôn được đồng bộ**: khi bạn thêm một bài hát trên Spotify, bài hát đó sẽ xuất
hiện trên YouTube Music ở lần chạy tiếp theo, dù chạy thủ công hay theo lịch. Ứng dụng miễn phí,
có mã nguồn mở và chạy trên điện thoại Android của bạn: không cần tài khoản, không cần đăng ký
thuê bao, không có trang web nào xem được danh sách phát của bạn.

## Bạn cần gì

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) trên điện thoại Android (8.0 trở
  lên), tải từ F-Droid, Obtainium hoặc GitHub. Không có điện thoại? [Trackhop Desktop](desktop)
  cũng hoạt động trên Windows, macOS và Linux.
- Tài khoản Spotify và YouTube Music của bạn.
  Với ứng dụng Android, tài khoản Spotify miễn phí là đủ: bản từ GitHub hoặc F-Droid dùng được ngay, bản
  từ Google Play hoặc AppGallery cần thêm [Trackhop Bridge](google-play-version) miễn phí. Các trường hợp
  khác cần khóa Spotify của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium.

## Các bước thực hiện

1. **Kết nối Spotify.** *Accounts → Add connector → Spotify.* Với cách nhanh, bạn chỉ cần đăng nhập
   trên trang của Spotify, không phải tạo thêm gì; với cách chính thức, bạn dùng khóa nhà phát
   triển miễn phí của riêng mình và ứng dụng sẽ hướng dẫn bạn từng bước.
2. **Kết nối YouTube Music** theo cách tương tự. Cách nhanh không có giới hạn hằng ngày; cách
   chính thức (API của YouTube, với [khóa Google miễn phí của riêng bạn](youtube-google-key)) cho
   phép thêm khoảng 200 bài hát mỗi ngày. Nếu danh sách phát lớn hơn, Trackhop sẽ tự động tiếp tục
   vào ngày hôm sau.
3. **Tạo bản đồng bộ.** *Syncs → New sync*: chọn nguồn *Spotify*, danh sách phát (hoặc
   *Liked songs*); đích *YouTube Music*, *create a new playlist*. Để trống tên nếu bạn muốn giữ
   nguyên tên trên Spotify.
4. **Mở bản xem trước.** Bạn sẽ thấy những gì sắp được thêm trước khi có bất kỳ thay đổi nào.
5. **Chạy đồng bộ**, rồi chọn lịch chạy (mỗi giờ, mỗi 6 giờ, hằng ngày hoặc hằng tuần) để hai
   danh sách luôn khớp nhau.

## Mẹo

- Khi bật **Mirror removals**, những bài hát bạn xóa trên Spotify cũng sẽ bị xóa trên YouTube Music.
  Nếu một lần chạy sắp xóa phần lớn danh sách phát, Trackhop sẽ dừng lại và hỏi bạn trước.
- **Keep the source order** sắp xếp danh sách phát trên YouTube Music theo thứ tự trên Spotify sau
  khi thêm bài hát.
- Danh sách phát trên YouTube Music **cũng xuất hiện trong ứng dụng YouTube**. Điều này là bình thường: đó là cùng một
  danh sách phát, nên nếu bạn xóa ở đó, nó cũng biến mất khỏi YouTube Music. Danh sách phát do Trackhop tạo chỉ
  mình bạn xem được.
- Những bài hát Trackhop không thể xác định chắc chắn sẽ được đưa vào mục **review**: hãy chọn một
  trong các gợi ý hoặc dán liên kết; lựa chọn của bạn sẽ được ghi nhớ cho những lần sau.
- Video âm nhạc, bản trình diễn trực tiếp và bản remaster: công cụ so khớp so sánh tiêu đề, nghệ sĩ
  và thời lượng, đồng thời ưu tiên bản audio chính thức.
- Với khóa nhà phát triển của Spotify, Spotify chỉ cho phép ứng dụng đọc những danh sách phát do
  **bạn** tạo hoặc tham gia cộng tác. Với danh sách phát do người khác tạo, hãy dùng cách kết nối
  nhanh, hoặc sao chép các bài hát sang một danh sách phát của bạn trước.

## Chiều ngược lại

Bạn cũng có thể thực hiện các bước tương tự để đồng bộ từ YouTube Music sang Spotify, hoặc cả hai
chiều cùng lúc: đồng bộ **hai chiều** giúp hai danh sách phát luôn giống nhau dù bạn chỉnh sửa bên
nào.

[Bắt đầu](getting-started) · [Khắc phục sự cố](troubleshooting) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
