---
title: "Báo cáo sự cố của Trackhop"
description: "Cách báo cáo sự cố của Trackhop kèm nhật ký: cần ghi những gì, xuất nhật ký thế nào khi không có GitHub, và điều gì giúp một báo cáo hữu ích."
lang: vi
i18n: reporting-a-problem
---

# Báo cáo sự cố

1. Nếu được, hãy làm sự cố xảy ra thêm một lần để nhật ký còn mới.
2. *Settings → Advanced → Log → Report on GitHub* mở một issue mới trên GitHub với báo cáo đã điền sẵn. Issue là công khai: hãy đọc lại, xóa những gì bạn không muốn cho người khác thấy, thêm một hai câu về việc bạn đang làm rồi gửi.
3. Không có tài khoản GitHub? *Export log* trên cùng trang đó lưu báo cáo và toàn bộ nhật ký thành một tệp văn bản để đính kèm hoặc gửi đi. Khi bật *Settings → Advanced → Show developer tools*, *Share technical details* cho báo cáo ở dạng văn bản. Nếu bạn dùng Trackhop Bridge, chỉ 600 dòng cuối trong nhật ký của nó được đưa vào.

Báo cáo gồm phiên bản ứng dụng và Android, các trình kết nối đang dùng, các đồng bộ cùng dịch vụ nguồn và đích, những lần chạy gần nhất kèm số lượng, và các dòng cuối của nhật ký. Trackhop xóa những gì nó nhận ra là riêng tư: token và mật khẩu, địa chỉ máy chủ của bạn, email, tên tài khoản và tên trong đường dẫn thư mục. Nó không thể nhận ra tất cả, và tên danh sách phát, bài hát, nghệ sĩ vẫn còn trong báo cáo của ứng dụng: hãy đọc trước khi đăng. (Báo cáo của máy chủ Trackhop cũng bỏ các tên này, trừ khi bạn yêu cầu giữ lại. Tuy vậy, tên chỉ có một hai chữ cái vẫn có thể còn lại: hãy đọc cả báo cáo đó.)

Điều giúp một báo cáo hữu ích:

- bạn mong đợi điều gì, và thực tế xảy ra điều gì;
- đồng bộ nào và chạy lúc mấy giờ (nhật ký theo thứ tự thời gian);
- nếu ghép sai bài: bài ở nguồn, bài đã được chọn và bài đúng, nếu bạn biết.

Vấn đề bảo mật: xem [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md) (bằng tiếng Anh), đừng mở issue công khai.

[Bắt đầu](bat-dau) · [Khắc phục sự cố](khac-phuc-su-co) · [Tất cả trang hướng dẫn](./)
