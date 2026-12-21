# Rokid Home (Launcher riêng cho Rokid RV101)

Trình khởi chạy màn hình chính (`HOME`) siêu nhẹ bằng Kotlin thuần dành riêng cho kính **Rokid RV101 (YodaOS-Sprite / Android 12)**, thay thế hoàn toàn nhu cầu dùng chuột Bluetooth của EK Home và không cần ADB.

## Điểm nổi bật
- **Không cần ADB:** Chọn trực tiếp trong *Ứng dụng mặc định trên màn hình chính* (`Rokid Home` ↔ `Màn hình Sprite`).
- **Luôn giữ Wi-Fi & Bluetooth song song:** Không đặt nút gạt tắt mạng tránh mất kết nối Hi Rokid; thanh trên cùng chỉ đọc trạng thái và nhắc nhẹ nếu vô tình bị tắt.
- **Giữ nguyên AI gốc (`"Hi Rokid"` & nhấn giữ gọng kính):** Không xin quyền micro, không chiếm thao tác nhấn giữ (`202` chỉ kích hoạt chọn khi chạm ngắn `< 420 ms`), trả toàn bộ phím hệ thống khác về OS.
- **Điều khiển 1 trục 100% bằng gọng kính:** Mã phím `183` (tiến), `184` (lùi), `202` (chọn), chống dội `240 ms`, tùy chọn đảo chiều vuốt trong *Cài đặt*.
- **3 kiểu bố cục chọn 1 chạm:** *Tối giản*, *Cân đối (có Vừa dùng)*, *Đồng hồ kim* trên nền `#000000` chữ/viền `#00FF66`.
- **Chỉnh nội bộ không văng về Sprite:** Độ sáng, Âm lượng (tự đóng sau 3s), Hẹn tắt màn (`10s / 20s / 30s / Luôn sáng`).
- **Quản lý ứng dụng ngay trên kính:** Ghim tối đa 6 app, sắp xếp vị trí, đổi tên ngắn, ẩn app rác/trùng tên.
- **100% tiếng Việt** & hỗ trợ kiểm tra cập nhật tự động từ GitHub Releases.

## Tự động build APK trên GitHub Actions
1. Tạo repo mới (ví dụ `longmin1996/rokid-launcher`) và bật *Settings → Actions → General → Read and write permissions*.
2. Tùy chọn thêm Secret `DEBUG_KEYSTORE_BASE64` trong *Settings → Secrets → Actions* để sau này cập nhật cài đè không mất cấu hình app ghim.
3. Đẩy mã nguồn lên nhánh `main` — GitHub Actions sẽ tự biên dịch `RokidLauncher-v1.0.0.apk` và đăng lên mục **Releases**.
