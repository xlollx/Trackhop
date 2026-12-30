---
title: "Bắt đầu với Trackhop: cài đặt và đồng bộ lần đầu"
description: "Trackhop đồng bộ danh sách phát giữa các dịch vụ nhạc. Cài APK Android (GitHub, F-Droid), bản cho máy tính hoặc Docker, rồi thiết lập lần đồng bộ đầu tiên."
lang: vi
i18n: start
---

# Bắt đầu

**Songport giờ là Trackhop**: vẫn ứng dụng đó với một tên mới (một dịch vụ không liên quan có tên "SongPort" cũng hoạt động trong cùng lĩnh vực); ứng dụng vẫn cập nhật bình thường, giữ nguyên toàn bộ dữ liệu và các liên kết cũ vẫn hoạt động.

## Cài đặt

| Nguồn cài đặt | Ghi chú |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Được F-Droid dựng từ mã nguồn, ký bằng cùng khóa với APK trên GitHub (bản dựng có thể tái tạo), nên có thể cập nhật qua lại giữa hai nguồn. Bản này có thể chậm hơn GitHub vài phiên bản. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | Thêm `https://github.com/xlollx/Trackhop`: mỗi bản phát hành trên GitHub đều tự động được đưa về điện thoại. |
| [GitHub Releases](https://github.com/xlollx/Trackhop/releases/latest) | APK đã được ký của mọi phiên bản. |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | Phiên bản trên cửa hàng: chỉ dùng API chính thức. Plugin [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) miễn phí bổ sung các kết nối nhanh ([Nên chọn Trackhop nào?](versions)). |

Android 8.0 trở lên.

## Kết nối một dịch vụ

*Accounts → Add connector.* Nhiều dịch vụ có thể kết nối theo hai cách:

- **Quick route** (Spotify, Apple Music, YouTube Music, Amazon Music, Deezer, SoundCloud và nhiều dịch vụ khác): bạn đăng nhập trên trang của chính dịch vụ trong ứng dụng, giống như trên trình duyệt. Không cần tạo gì cả. Đây không phải giao diện chính thức nên có thể ngừng hoạt động khi trang web thay đổi (ứng dụng sẽ cảnh báo trước lần đăng nhập đầu tiên).
  Với YouTube Music, nếu danh sách phát của bạn nằm trên một tài khoản thương hiệu (một kênh riêng), hãy chọn tài khoản đó trong *YouTube Music channel* tại menu của trình kết nối trên trang Accounts sau khi đăng nhập.
  Với gói Deezer **Family**, ứng dụng sẽ hỏi bạn muốn dùng hồ sơ nào ngay sau khi đăng nhập; sau đó bạn có thể đổi trong *Deezer profile* ở cùng menu.
- **Official route** (Spotify, YouTube Music, TIDAL, Apple Music): bạn tạo một khóa nhà phát triển miễn phí dưới tên mình (Spotify chỉ cấp khóa cho tài khoản Premium; Apple Music cần chương trình nhà phát triển có trả phí của Apple); ứng dụng sẽ hướng dẫn từng bước trong vài phút (với YouTube, mọi thao tác nhấp và mọi lỗi của Google cũng có trong [hướng dẫn này](youtube-google-key)). Nếu tạo khóa Google theo cách dài hơn, hãy thêm Gmail của bạn trong *Google Auth Platform › Audience › Test users*, nếu không Google sẽ báo "Access blocked: has not completed the Google verification process"; chế độ Personal của Google không cần người dùng thử nghiệm).
  Trackhop không có ứng dụng Deezer riêng và Deezer không còn chấp nhận ứng dụng mới: kết nối chính thức chỉ dành cho những ai đã có ID ứng dụng riêng (*Why is there no Deezer?* trong ứng dụng có giải thích).

Máy chủ cá nhân (Navidrome/Subsonic, Jellyfin, Emby, Plex) chỉ cần địa chỉ máy chủ và thông tin đăng nhập của bạn.
Với **Jellyfin**, bạn cũng có thể đăng nhập bằng **Quick Connect**: nhập địa chỉ máy chủ, rồi phê duyệt mã từ một thiết bị mà bạn đã đăng nhập (không cần mật khẩu, nên cũng dùng được với đăng nhập một lần).
Với **Ampache**, khi kết nối như một máy chủ Subsonic, mật khẩu không phải mật khẩu tài khoản của bạn: xem
[Khắc phục sự cố](khac-phuc-su-co#personal-servers).
Nguồn tệp không cần thiết lập gì.

Sau khi kết nối, *⋮ → Test the connection* trên tài khoản sẽ kiểm tra đăng nhập, danh sách phát và tìm kiếm trong một lần.

**Start over**: đăng nhập qua web có thể ghi nhớ một tài khoản trước đó (ví dụ tài khoản đã đăng nhập bằng Google)
và đưa bạn thẳng trở lại tài khoản đó. *⋮ → Start over* trên trình kết nối sẽ đăng xuất và xóa những gì
Trackhop đã lưu về trang đó, kể cả khi trình kết nối hiển thị là chưa kết nối; sau đó hãy kết nối lại. Tài khoản
của bạn trên dịch vụ không bị ảnh hưởng.

**Last.fm**: từ tháng 12/2026, khóa API Last.fm chỉ hoạt động khi tài khoản tạo ra nó có **Last.fm Pro**. Bản GitHub và F-Droid, Desktop và Docker đọc được hồ sơ công khai không cần khóa, chỉ cần tên người dùng. Bản Google Play, AppGallery và Microsoft Store cần khóa API (và khóa bí mật dùng chung) của một tài khoản Pro. Có khóa đó, thêm cả mật khẩu thì *Loved tracks* cũng dùng làm đích được (mật khẩu chỉ dùng một lần để lấy phiên và không được lưu). Nếu không có khóa, bản GitHub và F-Droid, Desktop và Docker vẫn làm được như vậy khi bạn đăng nhập trên trang web last.fm (cách không chính thức; trên Desktop và Docker, bạn dán cookie của trình duyệt).

**Nhiều tài khoản của cùng một dịch vụ**: thêm lại cùng dịch vụ đó (*Accounts → Add connector*), ví dụ
hai tài khoản Spotify hoặc hai máy chủ Jellyfin, rồi đặt tên cho từng tài khoản. Đồng bộ giữa hai tài khoản
của cùng một dịch vụ phát trực tuyến sẽ sao chép nguyên các bài hát, không cần tìm kiếm; giữa hai máy chủ
của riêng bạn, các bài hát được so khớp như thường lệ. Trên Desktop và Docker, chức năng này nằm ở trang
*Services* (*Add another account*).

## Lần đồng bộ đầu tiên

*Syncs → New sync*: chọn nguồn (một danh sách phát, bài hát đã thích, một mục trong thư viện hoặc một liên kết),
đích (một danh sách phát hiện có hoặc "create a new playlist"; để trống tên để dùng lại tên của nguồn)
và lịch chạy: vài giờ một lần, hằng ngày, **hằng tuần vào ngày bạn chọn** ("Every Saturday at 09:00") hoặc
vào những ngày đã chọn. Một số tùy chọn đáng chú ý:

- **Mirror removals**: bài bị xóa khỏi nguồn cũng bị xóa khỏi đích. Một lần chạy sắp xóa phần lớn đích sẽ dừng lại
  và chờ bạn xác nhận trong bản xem trước.
- **Keep every track (archive)**: không bao giờ xóa gì khỏi đích; chỉ thêm bài mới vào cuối. Phù hợp với các danh sách
  phát tự thay đổi (Discover Weekly, Release Radar, daylist, bảng xếp hạng): đích giữ lại mọi bài mà chúng từng có.
  Khi nguồn là một trong những danh sách này, trình chỉnh sửa sẽ hỏi ngay bên dưới nguồn: *Copy the latest version (replace)*
  (đồng bộ cả việc xóa, phù hợp khi danh sách thay đổi lớn) hoặc *Keep every track (archive)*. Chế độ lưu trữ
  sẽ ẩn các tùy chọn xóa và thứ tự.
- **Keep the source order**: sau khi thêm, đích được sắp xếp theo thứ tự của nguồn (Spotify, YouTube
  Music, TIDAL, Deezer, Jellyfin, Navidrome/Subsonic).
- **Wi-Fi only**, **Enabled** và các quy tắc so khớp.

Sau khi lưu, **preview** sẽ mở ra: phía trên là nơi các bài hát đi từ đâu đến đâu và các bước trong khi ứng dụng
xử lý; tiếp theo là số lượng (sẽ thêm, sẽ xóa, đã có, không tìm thấy) rồi đến chính các danh sách.
*Run now* nằm ở cuối. Những bài không tìm thấy được đưa vào **review**, nơi bạn tự tìm trên đích
hoặc chọn một gợi ý; ứng dụng sẽ ghi nhớ lựa chọn của bạn.

**Các phiên bản của một bài hát có bị lẫn không?** Trackhop tìm đúng phiên bản đó. Nếu ở đích bài hát của bạn chỉ có bản trực tiếp, remix, acoustic hoặc karaoke, ứng dụng không tự thêm: nó hiện bài đó như một gợi ý và bạn là người chọn. Khi chỉ hơi không chắc (một ấn bản nó không biết, hoặc bài trực tiếp của bạn mà ở đó chỉ có bản phòng thu), nó thêm bài và đánh dấu *To review*: *Looks right* giữ lại, *Change* đổi bài khác. Bản remaster được tính là cùng một bài. Có một giới hạn: nếu dịch vụ không ghi rằng bài đó là phiên bản khác, Trackhop không thể biết.

**Bản trình diễn trực tiếp**: một bài hát có tên buổi hòa nhạc trong phụ đề được xem là bản trực tiếp, ngay cả khi không có chữ
"live": iTunes Festival, BBC Session, Live Lounge, MTV, On Tour và ở các ngôn ngữ khác en vivo, ao
vivo, dal vivo, en directo, en concert hoặc Konzert. Một bài từ album trực tiếp (Live at…, Unplugged,
iTunes Festival…) được dùng thay cho album phòng thu của nguồn sẽ bị đánh giá thấp đi, nhờ đó bản thu trong phòng thu được ưu tiên.
Các tựa như "Live Forever", tuyển tập như Greatest Hits và trường hợp cả hai phía cùng một album
không bị ảnh hưởng. Với **Studio versions only**, bản thu trực tiếp sẽ không bao giờ được dùng. Nếu một bài đã ghép trước đó
là bản trực tiếp trong khi nguồn thì không, bài đó giờ sẽ xuất hiện trong phần xem lại: *Change* đổi bài,
*Looks right* giữ nguyên và ứng dụng sẽ không hỏi lại. Không có gì tự động bị xóa.

## Với một dịch vụ duy nhất

Trackhop cũng hữu ích khi bạn chỉ dùng một dịch vụ. Khi đã kết nối một dịch vụ, tab *Syncs* còn trống (và
thông báo sau lần đăng nhập đầu tiên) sẽ đưa ra những ý tưởng có sẵn; mỗi ý tưởng mở trang tương ứng với thông tin
đã điền sẵn để bạn kiểm tra và lưu:

- **Save your weekly playlist every week**: Discover Weekly trên Spotify (qua kết nối nhanh), Discover Mix
  trên YouTube Music (qua kết nối nhanh), New Music Mix trên Apple Music (sau khi thêm vào thư viện), được lưu
  dưới dạng kho lưu trữ trong một danh sách phát của riêng bạn trên cùng tài khoản.
- **Back up all your playlists**, theo lịch (trang Backup).
- **Liked songs as a playlist you can share**, trên cùng dịch vụ và luôn được cập nhật.
- **Your country's chart in your library**: Top 100 của Apple Music tại quốc gia bạn (hoặc bảng xếp hạng
  toàn cầu của Deezer) dưới dạng danh sách phát trên dịch vụ của bạn, với phiên bản mới nhất mỗi ngày.
- **Clean up duplicates** (Tools) và **Hopback** (Discover).

Đồng bộ giữa hai danh sách phát trên cùng tài khoản sẽ thêm chính các bài từ nguồn, không cần tìm kiếm. Một thẻ
*Ideas* nhỏ vẫn nằm trên tab Syncs khi bạn chỉ có một dịch vụ và ít lần đồng bộ; đóng thẻ bằng ×.

Spotify không cho phép kết nối chính thức (khóa nhà phát triển của riêng bạn) đọc các danh sách phát do chính Spotify
tạo (Discover Weekly, Release Radar, daylist): chúng trông trống hoặc không xuất hiện. Đây là quy định của
Spotify, không phải lỗi; kết nối nhanh đọc được chúng. Xem [Khắc phục sự cố](khac-phuc-su-co#spotify).

[Tất cả các trang hướng dẫn](./)

## Giao diện

Settings › Appearance có phần giao diện (theo hệ thống, sáng hoặc tối) và **Style**: mặc định là Vinyl, hoặc Classic,
Satin aluminium và Walnut. **Accents from your wallpaper** (Android 12 trở lên, tắt theo mặc định) cho nút, lựa chọn và liên kết
lấy màu từ hình nền (Material You); phần còn lại vẫn theo phong cách. Ứng dụng dùng cỡ chữ của hệ thống, và khi cỡ chữ trên
130%, thanh dưới chỉ hiển thị tên tab đang chọn. **Card style** gom các tùy chọn về giao diện thẻ đồng bộ:
màu sắc, trạng thái, các lần chạy trước, **Card size** (Large, Medium, Small) và **Minimal view** (các ô nhỏ
xếp dạng lưới), giúp hiển thị nhiều lần đồng bộ hơn trên màn hình. Trên máy tính bảng hoặc điện thoại xoay ngang,
các tab chuyển sang thanh dọc và thẻ được xếp thành cột.

## Thứ tự và màu sắc

Sync all và các widget đều theo thứ tự của danh sách. Nhấn giữ một thẻ rồi kéo đến vị trí mong muốn, hoặc dùng
*⋮ → Move to position* và nhập số thứ tự. *⋮ → Style* cho phép chọn một màu có sẵn hoặc màu tùy ý
(vòng tròn cuối cùng) cho thẻ, và nếu đặt tên cho màu đó thì nó trở thành nhãn. *⋮ → Add to favourites* gắn sao cho
lần đồng bộ, còn nhóm **Tags** trong trình chỉnh sửa giúp bạn phân nhóm các lần đồng bộ theo ý mình. Tìm kiếm phía trên
danh sách xuất hiện ngay từ lần đồng bộ đầu tiên, còn các bộ lọc xuất hiện khi có từ năm lần đồng bộ trở lên:
chúng chỉ hiển thị những thẻ bạn muốn. Xem thêm trong [Yêu thích, nhãn và thẻ](organise-syncs). Trên Desktop và Docker:
dùng các mũi tên trên từng thẻ, hoặc trường vị trí trên trang của lần đồng bộ.
