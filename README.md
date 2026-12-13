# DroidPlasma — KDE Plasma chạy trực tiếp trên Android (không cần root)

Một app Android duy nhất chạy **Debian 13 + KDE Plasma** ngay trên điện thoại. Không cần cài Termux hay Termux:X11.
Đây là Linux chạy *bên trong* Android, không thay thế Android và không đụng tới bootloader.

**Máy cần:** Snapdragon 8 Gen 2 trở lên (GPU Adreno), RAM trên 6 GB, trống ít nhất 10 GB.

> **Trạng thái: bản đầu tiên, chưa chạy thử trên điện thoại thật.** Lần đầu có thể gặp lỗi. Xem mục "Khi gặp lỗi".

## 1. Đưa mã lên GitHub (làm được ngay trên điện thoại)

1. Đăng nhập github.com → **New repository** → tên `droidplasma` → chọn **Public** → tích **Add a README** → Create.
   Repo phải Public để app tải được Linux về.
2. Trong repo: **Code → Codespaces → Create codespace on main**. Trên điện thoại hãy bật "Trang web cho máy tính".
3. Trong codespace, tải `droidplasma.zip` lên khung danh sách file (nhấn giữ → **Upload**).
4. Trong Terminal chạy:

   ```bash
   unzip -o droidplasma.zip && rm droidplasma.zip
   git add -A && git commit -m "DroidPlasma" && git push
   ```

## 2. Chờ GitHub build

Vào tab **Actions** → workflow **Build** tự chạy (ước chừng 30–60 phút lần đầu). Nó tạo 2 thứ trong tab **Releases**:

- `DroidPlasma APK` → file **DroidPlasma.apk** để cài vào máy.
- `Linux rootfs` → Linux đã cài sẵn, app tự tải.

Nếu một bước có dấu ✗ đỏ: bấm vào, chép khoảng 30 dòng cuối của log rồi gửi lại để sửa.

## 3. Cài trên điện thoại

1. Tải `DroidPlasma.apk`, cài (cho phép "cài từ nguồn không xác định"; Play Protect có thể cảnh báo).
2. **Bắt buộc:** tắt cơ chế Android tự diệt tiến trình, nếu không KDE sẽ bị văng.
   - Android 14+: Tùy chọn nhà phát triển → bật **Tắt các hạn chế đối với tiến trình con** → khởi động lại.
   - Android 12/13 (chạy từ máy tính có ADB):
     ```bash
     adb shell "/system/bin/device_config set_sync_disabled_for_tests persistent"
     adb shell "/system/bin/device_config put activity_manager max_phantom_processes 2147483647"
     adb shell settings put global settings_enable_monitor_phantom_procs false
     ```
3. Mở app → cho phép bộ nhớ và chạy nền → **Cài đặt Linux** (dùng Wi-Fi) → **Khởi động desktop**.

## Điều khiển

| Cách | Hoạt động |
|---|---|
| Cảm ứng (kiểu touchpad) | Vuốt = di chuột, chạm = click trái, chạm 2 ngón = click phải, vuốt 2 ngón = cuộn |
| Chuột + bàn phím USB/Bluetooth | Ghép đôi trong Android như bình thường. Game 3D: bật "Khóa chuột" |
| Bàn phím ảo | Nút Back của Android |
| Gõ tiếng Việt | Ctrl+Space (fcitx5 Unikey) |
| Tay cầm | Đổi thành chuột/phím. **START + SELECT** đổi kiểu |

Ba kiểu tay cầm:

| Nút | Desktop | Game 3D | Game 2D / đua xe |
|---|---|---|---|
| Cần trái | Chuột | WASD | Mũi tên |
| Cần phải | Cuộn | Chuột (nhìn) | Chuột |
| A / B | Click trái / phải | Space / Ctrl | Space / Esc |
| X / Y | Enter / Meta | E / Q | E / N |
| L1 / R1 | Alt / Tab | Shift / R | Shift / R |
| L2 / R2 | Click phải / trái | Click phải / trái | Click phải / trái |

## Có gì sẵn trong Linux

Firefox, Dolphin, Konsole, Kate, LibreOffice, VLC, Synaptic (cài thêm phần mềm), RetroArch, SuperTuxKart,
SuperTux, Luanti (kiểu Minecraft). Gói tùy chọn nào kho Debian không có sẽ bị bỏ qua khi build.
File của Android nằm ở `/sdcard`.

Game/phần mềm Windows: chạy `droid-install-wine` trong Konsole (**thử nghiệm**, nhiều game sẽ không chạy).

## Giới hạn cần biết

- Wi-Fi, Bluetooth, SIM, pin, độ sáng do Android quản lý. Linux dùng chung mạng của máy, nhưng không chỉnh
  được các thứ đó từ trong KDE.
- Linux không nhận tay cầm như tay cầm thật (không có quyền đọc `/dev/input`), chỉ nhận chuột/phím.
- Chưa có micro và camera. Không có systemd, nên Snap/Flatpak/Docker không chạy.
- Game PC x86 nặng không phải mục tiêu; game ARM Linux và giả lập chạy tốt hơn.
- Chạy qua proot nên mở ứng dụng và đọc/ghi file chậm hơn máy tính thật.

## Khi gặp lỗi

| Hiện tượng | Cách xử lý |
|---|---|
| KDE tự thoát, "signal 9" | Làm mục 3.2 |
| Màn hình đen / hình bị xé, lỗi | Dừng Linux → tắt "Dùng GPU Adreno" → khởi động lại |
| Đen mãi ở màn hình chờ | App → **Xem nhật ký lỗi → Sao chép** rồi gửi lại |
| Chữ quá nhỏ hoặc game giật | "Cỡ hiển thị" → 200% hoặc 250% |

Kiểm tra GPU trong Konsole: `glxinfo -B` (phải thấy Adreno, không phải llvmpipe).

## Cấu trúc & giấy phép

- `android/` app (ghép vào [Termux:X11](https://github.com/termux/termux-x11) khi build)
- `rootfs/` tạo Debian + KDE; `tools/` tải mã nguồn và proot
- Driver GPU: [lfdevs/mesa-for-android-container](https://github.com/lfdevs/mesa-for-android-container)
- proot lấy từ kho gói Termux

Phát hành theo **GPL-3.0** (do dùng Termux:X11). APK ký bằng khóa thử nghiệm công khai, chỉ dùng cá nhân.
