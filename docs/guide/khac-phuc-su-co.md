---
title: "Khắc phục sự cố: lỗi Spotify, Apple Music và đồng bộ"
description: "Cách xử lý các lỗi Trackhop hiển thị trong nhật ký, theo từng dịch vụ: Spotify, Apple Music, Amazon Music, YouTube Music và máy chủ cá nhân."
lang: vi
i18n: troubleshooting
---

# Khắc phục sự cố

Mọi lỗi hiện trong ứng dụng cũng có trong *Settings → Advanced → Log*. Nếu lỗi của bạn không có ở đây, hãy xem [Báo cáo sự cố](bao-cao-su-co).

## Spotify

**"Spotify refused the request (Forbidden)" khi dùng khóa của riêng bạn.** Từ tháng 2 năm 2026, ứng dụng ở *Development Mode* của Spotify chỉ đọc được những danh sách phát mà tài khoản đã kết nối tạo ra hoặc cùng cộng tác: không đọc được của người khác, cũng không đọc được của chính Spotify (Discover Weekly, Release Radar, danh sách biên tập). Danh sách phát và bài hát đã thích của bạn vẫn hoạt động. Các ứng dụng này cũng chỉ phục vụ những tài khoản có trong *User Management* trên developer.spotify.com. Với danh sách của người khác, hãy sao chép bài hát vào một danh sách của bạn trên Spotify rồi đồng bộ danh sách đó, hoặc dùng cách kết nối nhanh (*Spotify (web)*), cách này đọc được mọi danh sách mà tài khoản của bạn mở được.

**"Spotify did not hand out a token".** Phiên web cần đăng nhập lại: *Accounts → Spotify (web) → Disconnect*, rồi kết nối lại.

## Apple Music

**"The library needs an active Apple Music subscription".** Apple chỉ cho người đăng ký đọc và sửa thư viện. Không có gói đăng ký, Apple Music không thể là nguồn hay đích.

**Bài hát không bị xóa khỏi Apple Music.** Với token nhà phát triển, Trackhop dùng API của Apple, vốn không thể xóa bài hát khỏi danh sách phát: đồng bộ có mirror removals sang Apple Music chỉ thêm bài, và báo cáo có ghi rõ điều đó. Hãy kết nối Apple Music bằng cách đăng nhập Apple ID, khi đó việc xóa sẽ hoạt động.

## Amazon Music

**"The Amazon session has expired" hoặc "served the player to a signed-out visitor".** Phiên Amazon đã hết hạn: *Accounts → Amazon Music → Disconnect*, rồi kết nối lại. Nếu màn hình đăng nhập không tự đóng, hãy chạm *Done*.

**"Amazon Music updated its web player (… is no longer known)".** Amazon đã đổi trình phát nên trình kết nối cần được cập nhật. Hãy xem [Amazon Music capture](amazon-music-capture) (bằng tiếng Anh) và báo cho chúng tôi.

**Không thể đặt danh sách phát Amazon ở chế độ công khai hoặc riêng tư từ Trackhop.** Hãy đổi trong Amazon Music. Đổi tên thì được: với ứng dụng từ GitHub hoặc F-Droid, hoặc với Trackhop Bridge 1.11.0 trở lên.

## YouTube Music

**Tạm dừng lâu trong lần đồng bộ đầu tiên lớn.** Sau nhiều lượt tìm kiếm, Google làm chậm địa chỉ gửi yêu cầu; ứng dụng chờ đúng thời gian được yêu cầu rồi tiếp tục. Lần đồng bộ đầu tiên với một nghìn bài hát có thể mất một hoặc hai giờ; các lần sau chỉ tìm bài mới.

**Cách chính thức: "Access blocked: Trackhop has not completed the Google verification process".** Khi dùng khóa Google của riêng bạn, địa chỉ Gmail của bạn phải nằm trong danh sách **người dùng thử nghiệm** của khóa (Google Auth Platform › Audience › Test users), và bạn phải đăng nhập đúng tài khoản đó. Lỗi này và mọi lỗi khác của Google (redirect_uri_mismatch, invalid_client, bị đăng xuất hằng tuần…), kèm cách sửa: [YouTube Music với khóa Google của riêng bạn](youtube-google-key) (bằng tiếng Anh).

**Cách chính thức: "quota exceeded".** YouTube Data API cho phép khoảng 100 lượt tìm kiếm mỗi ngày cho mỗi khóa. Với danh sách phát lớn, hãy dùng cách kết nối nhanh.

## Máy chủ cá nhân {#personal-servers}

**Ampache: "Ampache refused the password".** Trackhop kết nối với Ampache qua API Subsonic của nó, bằng *Subsonic / Navidrome*. Ampache kiểm tra các lần đăng nhập này bằng một **mật khẩu Subsonic** riêng, không phải mật khẩu bạn dùng trên trang web của nó. Trong Ampache, mở *Preferences → Account*, đặt *Subsonic Password* (hoặc sao chép *API key* của bạn), lưu lại rồi nhập vào Trackhop làm mật khẩu. Tên người dùng giữ nguyên.

**Plex: danh sách phát mới nằm ở đâu?** Đồng bộ "tạo danh sách phát mới" sẽ tạo một danh sách nhạc trên máy chủ, giống như ứng dụng của Plex; bạn thấy nó trong *Playlists* của Plex.

## Đăng nhập web không kết nối được

Cách kết nối nhanh đăng nhập ngay trên trang của dịch vụ. Nếu trang nhớ một tài khoản cũ (thường là tài khoản đăng nhập bằng Google) và trình kết nối vẫn chưa kết nối, hãy dùng *⋮ → Start over* ở trình kết nối: Trackhop đăng xuất và quên những gì đã lưu của trang đó. Sau đó kết nối lại. Tài khoản của bạn trên dịch vụ không bị thay đổi. Nếu vẫn không được, hãy [báo cáo](bao-cao-su-co) từ *Settings → Advanced → Log*: báo cáo cho biết việc đăng nhập đã đi đến đâu.

## Đồng bộ theo lịch không chạy

Một số điện thoại (Samsung, Xiaomi, Huawei, Oppo) dừng ứng dụng chạy nền. Mở *Settings → Syncing → Scheduled syncs not running? → Open battery settings* và loại Trackhop khỏi chế độ tối ưu hóa pin. Lần đồng bộ theo lịch bị hệ thống ngắt sẽ tự tiếp tục ("paused by the system … will resume" trong nhật ký là bình thường).

**Đồng bộ trong nền có ổn định không?** Đồng bộ theo lịch vẫn chạy khi ứng dụng đã đóng và hoạt động lại sau khi khởi động lại điện thoại. Android quyết định thời điểm chính xác: lần chạy có thể bắt đầu trễ vài phút, và trễ hơn nữa khi bật tiết kiệm pin. Trang *Syncs* cho biết mỗi đồng bộ chạy lần cuối khi nào và lần tới khi nào. Nếu bạn muốn giờ cố định cả ngày lẫn đêm, hãy chạy trên một máy tính luôn bật, bằng [Docker](docker) hoặc [Trackhop Desktop](desktop).

## Đồng bộ muốn xóa nhiều bài hát

Khi bật *Mirror removals*, nếu một lần đồng bộ sắp xóa hơn 10 bài và hơn một phần tư danh sách đích, việc xóa sẽ được giữ lại, còn bài mới vẫn được thêm: trạng thái hiện *Removals on hold*. Với đồng bộ *Two-way*, chỉ cần hai bài nếu đó là một phần tư số bài chung của hai bên. Chạm vào trạng thái để mở **bản xem trước**: nếu nguồn thật sự không còn những bài đó, hãy đánh dấu *Remove these … tracks from the target* (với bài hát đã thích là *Unlike these … songs*) và chạy từ đó; nếu không, dịch vụ đã trả về danh sách thiếu và không nên xóa gì cả. Chỉ đồng bộ một chiều có bật *The source renews itself* mới xóa nhiều như vậy mà không hỏi. Các bài trùng ở đích (cùng một bài hai lần, hai phiên bản) cũng hiện ở đây. Nếu chính dịch vụ đếm được nhiều bài hơn số bài đã trả về, lần đồng bộ có thể dừng lại mà không thay đổi gì, và có thông báo.

Đồng bộ đặt là **Keep every track (archive)** không bao giờ xóa gì, nên không có việc xóa nào bị giữ lại: đích chỉ dài thêm.

## Liên kết dán vào không được nhận ra

Hãy dùng liên kết chia sẻ của danh sách phát (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, liên kết ngắn của Spotify cũng được). Liên kết album và nghệ sĩ không phải là danh sách phát.

## Tạm dừng và dừng không có tác dụng ngay

Chúng có tác dụng giữa hai bước. Khi một bước dài đang chạy (đọc danh sách lớn, khởi động trình phát web), thẻ sẽ báo rằng việc đó diễn ra sau bước hiện tại.

[Bắt đầu](bat-dau) · [Giữ các playlist luôn đồng bộ](dong-bo-danh-sach-phat) · [Tất cả trang hướng dẫn](./)
