---
title: "Chuyển danh sách phát Spotify sang TIDAL miễn phí"
description: "Chuyển danh sách phát, bài hát đã thích, album và nghệ sĩ từ Spotify sang TIDAL, miễn phí, không giới hạn số bài, và giữ đồng bộ. Android, máy tính, Docker."
lang: vi
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Tôi có thể chuyển thư viện Spotify sang TIDAL mà không cần gói trả phí không?"
    a: "Với Trackhop thì được: không có gói trả phí và không giới hạn số bài hát. Bạn cần tài khoản ở cả hai dịch vụ và một khóa nhà phát triển TIDAL miễn phí, ứng dụng sẽ giúp bạn tạo."
  - q: "Bài hát đã thích trên Spotify có thành bài hát đã thích trên TIDAL không?"
    a: "Có, nếu Liked songs vừa là nguồn vừa là đích: chúng vào My Collection › Tracks, không phải một danh sách phát thông thường. Album đã lưu và nghệ sĩ theo dõi cũng có chỗ riêng trong bộ sưu tập. Trong ứng dụng Android, Transfer many playlists tự chọn các đích này, trừ khi bạn đã có đồng bộ cho chúng sang TIDAL: đồng bộ đó giữ nguyên đích của nó."
  - q: "Có dùng được với tài khoản Spotify miễn phí không?"
    a: "Trên ứng dụng Android thì được: bản GitHub hoặc F-Droid dùng ngay, bản Google Play hoặc AppGallery cần thêm ứng dụng miễn phí Trackhop Bridge. Desktop và Docker cần khóa nhà phát triển Spotify của riêng bạn, và Spotify chỉ cấp khóa cho tài khoản Premium."
---

# Chuyển danh sách phát và bài hát đã thích từ Spotify sang TIDAL

Trackhop sao chép **danh sách phát, bài hát đã thích, album đã lưu và nghệ sĩ theo dõi** từ Spotify sang TIDAL, không giới hạn số bài. Bạn có thể dừng ở đó, hoặc để Trackhop chạy theo lịch: trong lúc bạn dùng cả hai dịch vụ, bài hát thêm trên Spotify tiếp tục sang TIDAL. Miễn phí, mã nguồn mở và không cần tài khoản Trackhop.

## Bạn cần gì

- Trackhop, ở phiên bản phù hợp với bạn (xem bảng).
- Tài khoản TIDAL và một **khóa nhà phát triển TIDAL miễn phí**. Ứng dụng mở đúng trang và chỉ từng bước; bạn chỉ cần sao chép lại một mã.
- Tài khoản Spotify.

| Phiên bản | Spotify | TIDAL |
|---|---|---|
| Android, từ [GitHub](https://github.com/xlollx/Trackhop/releases/latest) hoặc [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Đăng nhập trên trang của Spotify: không cần khóa, tài khoản miễn phí cũng được | Khóa miễn phí của riêng bạn |
| Android, từ Google Play hoặc AppGallery | Có [Trackhop Bridge](phien-ban-google-play) miễn phí: đăng nhập trên trang của Spotify, không cần khóa. Không có: khóa Spotify của riêng bạn, từ tài khoản Premium | Khóa miễn phí của riêng bạn |
| [Desktop](desktop) (Windows, macOS, Linux) và [Docker](docker) | Khóa Spotify của riêng bạn, từ tài khoản Premium | Khóa miễn phí của riêng bạn |

Với khóa của riêng bạn, Spotify chỉ cho Trackhop thấy những danh sách phát bạn tạo hoặc cùng cộng tác. Với danh sách khác, hãy sao chép bài hát vào một danh sách của bạn trước.

Đăng nhập không cần khóa đi qua trình phát web của Spotify, không phải giao diện chính thức: có thể ngừng hoạt động khi Spotify thay đổi trình phát. TIDAL được kết nối qua giao diện chính thức ở mọi phiên bản.

## Chuyển tất cả một lần

1. **Kết nối Spotify**: *Accounts → Add connector → Spotify*.
2. **Kết nối TIDAL** và làm theo các bước tạo khóa. Hãy đánh dấu mọi quyền (scopes) mà ứng dụng liệt kê: TIDAL để tắt chúng trong khóa mới, và thiếu chúng thì TIDAL từ chối danh sách phát hoặc bộ sưu tập.
3. Mở *Tools → Transfer many playlists*, một bên là Spotify, bên kia là TIDAL. Đánh dấu các danh sách phát bạn muốn, cùng *Liked songs*, *Saved albums* và *Followed artists* ở đầu danh sách.
4. Bắt đầu. Các danh sách phát được sao chép lần lượt, mỗi danh sách vào một danh sách TIDAL mới cùng tên. Bài hát đã thích, album và nghệ sĩ vào đúng chỗ của mình trong bộ sưu tập TIDAL. Những gì đã được đồng bộ sang TIDAL sẽ dùng lại đồng bộ ấy, với cài đặt và đích riêng của nó: nếu bài hát đã thích vốn đi vào một danh sách phát thông thường ở đó, chúng vẫn tiếp tục vào đấy.
5. Mở **review** (chạm vào trạng thái trên thẻ đồng bộ, ví dụ *Not found: 3*, hoặc liên kết *Review* trên Desktop và Docker). Những bài TIDAL không có, hoặc Trackhop chưa chắc chắn, nằm ở đó kèm gợi ý. Lựa chọn của bạn được ghi nhớ.

*Transfer many playlists* có trong ứng dụng Android. Trên Desktop và Docker, mở Spotify trong *Playlists*, đánh dấu các danh sách phát, chọn TIDAL ở *Copy the ticked playlists to*, đánh dấu *Keep them in sync (daily)* nếu bạn muốn tiếp tục đồng bộ, rồi nhấn *Copy*: việc sao chép bắt đầu ngay, không có bản xem trước. Ở đó, bài hát đã thích, album và nghệ sĩ mỗi loại cần một đồng bộ riêng: trong *New sync*, chọn cùng một mục ở cả hai bên (*Liked songs*, *Saved albums* hoặc *Followed artists*), vì biểu mẫu đề xuất một danh sách phát mới. Với một danh sách phát duy nhất, bạn cũng tạo một đồng bộ: *New sync*, nguồn là Spotify, đích là TIDAL và một danh sách phát mới. **Bản xem trước** cho thấy những gì sẽ được thêm trước khi ghi bất cứ thứ gì.

## Giữ Spotify và TIDAL giống nhau

Mỗi lần chuyển đều nằm lại trong danh sách đồng bộ, nên bạn có thể chạy lại hoặc đặt lịch: mỗi giờ, mỗi 6 giờ, hằng ngày hoặc hằng tuần.

- Mặc định là **chỉ thêm bài mới**: bài bạn thêm trên Spotify được thêm vào TIDAL.
- **Mirror removals** cũng xóa khỏi TIDAL những bài không còn trên Spotify. Nếu sắp xóa rất nhiều bài một lúc, việc xóa chờ bạn xác nhận, trừ khi bật *The source renews itself*, tùy chọn dành cho daylist hoặc Blend.
- **Two-way** giữ hai danh sách phát giống nhau dù bạn thay đổi ở bên nào ([cách hoạt động](two-way-sync), bằng tiếng Anh).

Khi đã chọn một dịch vụ, hãy xóa đồng bộ. Danh sách phát ở cả hai bên vẫn giữ nguyên.

## Cách ghép bài hát

Mỗi bản thu có một mã, gọi là **ISRC**, và có thể tìm trên TIDAL theo mã này. Với khóa của riêng bạn, Spotify cung cấp mã và đúng bản thu đó được tìm thấy, nếu TIDAL có. Đăng nhập không cần khóa không cho mã, nên Trackhop tra trong danh mục công khai của Deezer: không cần tài khoản, và bạn có thể tắt trong phần cài đặt. Khi không có mã, tên bài, nghệ sĩ và thời lượng sẽ quyết định. Kết quả chưa chắc chắn có thể được thêm, và sau đó nằm trong phần review.

## Nếu bạn chỉ cần sao chép ít, một lần

TIDAL có trang riêng cho việc này, `tidal.com/transfer-music`, vận hành cùng TuneMyMusic. Khi chúng tôi xem, vào tháng 12 năm 2026, trang này miễn phí đến 500 bài hát. Với vài danh sách ngắn, cách đó nhanh hơn việc tạo khóa. Trackhop phù hợp với thư viện lớn hơn, hoặc khi hai dịch vụ cần luôn giống nhau.

[Từ TIDAL sang Spotify](chuyen-tidal-sang-spotify) · [Bài hát đã thích](chuyen-bai-hat-da-thich) · [Bắt đầu](bat-dau) · [Khắc phục sự cố](khac-phuc-su-co) · [Tất cả trang hướng dẫn](./)

{% include related-transfers.html %}
