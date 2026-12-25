---
title: "Từ Spotify sang Amazon Music, cả bài hát đã thích"
description: "Chuyển danh sách phát, bài hát đã thích, album và nghệ sĩ từ Spotify sang Amazon Music, miễn phí, không giới hạn, và giữ đồng bộ. Ứng dụng Android mã nguồn mở."
lang: vi
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Bài hát đã thích trên Spotify có vào được mục đã thích của Amazon Music không?"
    a: "Có, từ Trackhop 2.4.6. Chọn Liked songs trên Spotify làm nguồn và, trên Amazon Music, danh sách có hình trái tim làm đích. Mỗi bài được đánh dấu thích từng bài một, nên danh sách dài sẽ mất một lúc."
  - q: "Album đã lưu và nghệ sĩ theo dõi có chuyển sang Amazon Music không?"
    a: "Có. Mỗi loại có đồng bộ riêng: Saved albums sang Saved albums, Followed artists sang Followed artists. Những gì Amazon Music không có sẽ được liệt kê sau khi chạy."
  - q: "Có dùng được với Trackhop từ Google Play, hoặc trên máy tính không?"
    a: "Bản thân Trackhop từ Google Play hoặc AppGallery không hỗ trợ Amazon Music: cần thêm ứng dụng Trackhop Bridge riêng, bản 1.11.0 trở lên cho album và nghệ sĩ, 1.15.6 trở lên cho bài hát đã thích. Desktop và Docker không đăng nhập được Amazon Music."
---

# Từ Spotify sang Amazon Music: danh sách phát, bài hát đã thích, album và nghệ sĩ

Trackhop sao chép danh sách phát Spotify sang Amazon Music và, từ phiên bản 2.4.6, đưa **bài hát đã thích** vào mục đã thích của Amazon Music, chứ không chỉ vào một danh sách phát. **Album đã lưu** và **nghệ sĩ theo dõi** cũng chuyển được. Miễn phí, mã nguồn mở, không giới hạn số bài, và có thể giữ hai bên đồng bộ.

## Trước khi bắt đầu

Amazon không có giao diện mở cho những ứng dụng như thế này. Trackhop đăng nhập trên trang của chính Amazon, rồi dùng **giao diện của trình phát web**. Đó không phải giao diện chính thức: hiện nay vẫn chạy, và có thể ngừng khi Amazon thay đổi trình phát. Ứng dụng nói rõ điều này trước lần đăng nhập đầu tiên.

| Phiên bản | Amazon Music |
|---|---|
| Android, từ [GitHub](https://github.com/xlollx/Trackhop/releases/latest) hoặc [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Có sẵn. Bài hát đã thích từ 2.4.6; F-Droid phát hành bản mới muộn hơn, nên hãy xem đang có bản nào |
| Android, từ Google Play hoặc AppGallery | Không có trong ứng dụng: chỉ khi có thêm [Trackhop Bridge](phien-ban-google-play) riêng, 1.11.0 trở lên cho album và nghệ sĩ, 1.15.6 trở lên cho bài hát đã thích |
| Desktop và Docker | Không dùng được |

Bạn cũng cần tài khoản Spotify và tài khoản Amazon Music (Prime hoặc Unlimited). Amazon để một số ít tài khoản ở châu Âu dùng trình phát cũ: với chúng, album đã lưu và nghệ sĩ theo dõi không hoạt động.

## Sao chép danh sách phát

1. **Kết nối Spotify**, rồi **Amazon Music**: *Accounts → Add connector*. Với Amazon, chọn cửa hàng mà tài khoản của bạn thuộc về và đăng nhập trên trang của Amazon.
2. *Tools → Transfer many playlists*: một bên là Spotify, bên kia là Amazon Music. Đánh dấu các danh sách phát, và cả *Saved albums*, *Followed artists* nếu muốn.
3. Bắt đầu, rồi mở **review** (chạm vào trạng thái trên thẻ đồng bộ, ví dụ *Not found: 3*): những gì Amazon Music không có, hoặc Trackhop chưa chắc chắn, nằm ở đó kèm gợi ý.

## Sao chép bài hát đã thích

Bài hát đã thích có đồng bộ riêng:

1. *Syncs → New sync*, nguồn là *Spotify* và *Liked songs*.
2. Chọn đích là *Amazon Music* và danh sách **có hình trái tim** ở đầu danh sách. Tên của nó theo ngôn ngữ tài khoản của bạn.
3. Xem **bản xem trước** rồi chạy.

Amazon nhận từng lượt thích một, khoảng nửa giây mỗi bài: một nghìn bài mất chừng tám phút, chạy nền. Nếu Amazon yêu cầu chậm lại, Trackhop dừng ở đó và lần chạy sau làm tiếp phần còn lại. Nếu bạn thích một danh sách phát bình thường hơn, hãy chọn *Create a new playlist* làm đích.

## Giữ đồng bộ

Đặt lịch cho bất kỳ đồng bộ nào trong số này (mỗi giờ, mỗi 6 giờ, hằng ngày hoặc hằng tuần), và những gì bạn thêm trên Spotify sẽ tự sang Amazon Music.

- **Mirror removals** cũng làm theo những gì bạn xóa trên Spotify. Hãy cẩn thận với bài hát đã thích: nó bỏ thích **mọi** bài trên Amazon Music mà bạn không thích trên Spotify. Hãy để tắt nếu bạn đã có bài hát đã thích ở đó.
- Bài hát được ghép theo tên, nghệ sĩ và thời lượng. Kết quả chưa chắc chắn có thể được thêm, và sau đó nằm trong phần review; lựa chọn của bạn được ghi nhớ.

## Chiều ngược lại

Mọi điều ở đây cũng dùng được từ Amazon Music sang Spotify: xem [Từ Amazon Music sang Spotify](chuyen-amazon-music-sang-spotify).

[Bài hát đã thích](chuyen-bai-hat-da-thich) · [Bắt đầu](bat-dau) · [Khắc phục sự cố](khac-phuc-su-co) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
