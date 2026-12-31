---
bridge: false
title: "Spotify và hơn nữa trên bản Google Play, trong 3 bước"
description: "Trackhop từ Google Play không đăng nhập được Spotify, YouTube Music hay Amazon Music? Thêm Trackhop Bridge miễn phí trong ba bước, hoặc chuyển sang bản GitHub."
lang: vi
i18n: google-play-version
---

# Spotify và các dịch vụ khác trên bản Google Play, trong ba bước

Trackhop từ Google Play chỉ dùng giao diện chính thức của các dịch vụ. Một số yêu cầu những thứ mà người bình thường không có: Spotify cần một ứng dụng nhà phát triển của riêng bạn, YouTube Music cần khóa Google Cloud, còn Amazon Music không hề có giao diện mở. Ứng dụng miễn phí **Trackhop Bridge** thêm cách đăng nhập nhanh cho tất cả: bạn đăng nhập trên trang của chính dịch vụ, như trong trình duyệt, chỉ vậy thôi.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Tải Trackhop Bridge</a></p>

## Trước khi bắt đầu

Đăng nhập nhanh dùng cùng giao diện web với trình phát web của các dịch vụ, không phải API chính thức. Điều này trái với điều khoản sử dụng của các dịch vụ đó, có thể ngừng hoạt động khi dịch vụ thay đổi, và trong trường hợp xấu nhất dịch vụ có thể hạn chế tài khoản bạn dùng để đăng nhập. Mật khẩu chỉ được nhập trên trang của dịch vụ và không bao giờ được lưu. Chi tiết: [Connector plugins](/plugin-interface) (bằng tiếng Anh).

## 1. Tải xuống

Mở trang này trên điện thoại và chạm **Tải Trackhop Bridge**. Trên trang mở ra, chạm tệp có tên kết thúc bằng `.apk` (trong mục *Assets*). Trình duyệt có thể nói tệp này có thể gây hại: đó là cảnh báo hiện với mọi ứng dụng ngoài Google Play. Bridge là mã nguồn mở, mã nằm trên [GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Cho phép cài đặt, chỉ một lần

Mở tệp vừa tải. Android hỏi trình duyệt có được cài ứng dụng không: chạm **Cài đặt**, cho phép cài từ nguồn này, quay lại rồi chạm nút cài đặt. Bạn chỉ làm một lần; sau đó có thể tắt công tắc này.

## 3. Mở và đăng nhập

Mở **Trackhop Bridge** và chạm vào dịch vụ, ví dụ **Spotify**. Đọc lưu ý, đăng nhập trên trang của Spotify là xong: quay lại Trackhop, *Accounts › Add connector* giờ hiện Spotify với cách đăng nhập nhanh. Bridge sẽ báo khi có phiên bản mới của chính nó.

## Hoặc: một ứng dụng có sẵn mọi thứ

[APK Trackhop từ GitHub](https://github.com/xlollx/Trackhop/releases/latest) (và bản trên [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) đã có sẵn các cách đăng nhập này nên không cần Bridge, và bản GitHub tự cài bản cập nhật chỉ bằng một lần chạm. Trước khi gỡ bản Google Play, hãy lưu một bản sao lưu (*Settings › Backup & restore*) và để tệp ở ngoài ứng dụng: gỡ ứng dụng sẽ xóa dữ liệu của nó. Sau đó gỡ, cài bản này và khôi phục bản sao lưu, từng bước trong [Switching between builds](versions#switching-between-builds) (bằng tiếng Anh).

[Bắt đầu](bat-dau) · [Khắc phục sự cố](khac-phuc-su-co) · [Tất cả trang hướng dẫn](./)
