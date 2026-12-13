package io.github.droidplasma;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.termux.x11.LoriePreferences;
import com.termux.x11.MainActivity;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Màn hình chính của app. */
public class LauncherActivity extends Activity {
    private static final int PICK_ROOTFS = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status;
    private ProgressBar progress;
    private Button install, start, stop, open, importFile;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        TextView title = text("DroidPlasma — KDE Plasma trên Android", 20);
        box.addView(title);
        String soc = Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : Build.HARDWARE;
        box.addView(text("Máy: " + Build.MODEL + " · chip " + soc + " · Android " + Build.VERSION.RELEASE, 13));

        status = text("", 15);
        box.addView(status);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        box.addView(progress);

        install = button(box, "Cài đặt Linux (tải về)", v -> confirmInstall(null));
        importFile = button(box, "Cài từ file rootfs.tar.xz trên máy", v ->
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_ROOTFS));
        start = button(box, "Khởi động desktop", v -> {
            LinuxService.send(this, LinuxService.ACTION_START, null);
            startActivity(new Intent(this, MainActivity.class));
        });
        open = button(box, "Mở lại màn hình desktop", v -> startActivity(new Intent(this, MainActivity.class)));
        stop = button(box, "Dừng Linux", v -> LinuxService.send(this, LinuxService.ACTION_STOP, null));

        box.addView(text("Tùy chọn", 17));
        toggle(box, "Dùng GPU Adreno (tắt nếu màn hình đen/lỗi hình)", prefs.getBoolean("useGpu", true),
                on -> prefs.edit().putBoolean("useGpu", on).apply());
        toggle(box, "Cảm ứng kiểu touchpad (tắt = chạm thẳng)", "1".equals(prefs.getString("touchMode", "1")),
                on -> prefs.edit().putString("touchMode", on ? "1" : "3").apply());
        toggle(box, "Khóa chuột (cho game 3D xoay góc nhìn)", prefs.getBoolean("pointerCapture", false),
                on -> prefs.edit().putBoolean("pointerCapture", on).apply());
        toggle(box, "Tay cầm → chuột/phím (START+SELECT đổi kiểu)", prefs.getBoolean("gamepadMapping", true),
                on -> prefs.edit().putBoolean("gamepadMapping", on).apply());

        button(box, "Cỡ hiển thị (độ phân giải)", v -> {
            String[] names = {"100% (nét nhất, chữ rất nhỏ)", "150%", "200% (khuyên dùng)", "250% (chữ to, game mượt)"};
            int[] values = {100, 150, 200, 250};
            new AlertDialog.Builder(this).setItems(names, (d, i) ->
                    prefs.edit().putString("displayResolutionMode", "scaled").putInt("displayScale", values[i]).apply()).show();
        });
        button(box, "Cài đặt nâng cao (bàn phím, chuột, màn hình)", v ->
                startActivity(new Intent(this, LoriePreferences.class).setAction(Intent.ACTION_MAIN)));
        button(box, "QUAN TRỌNG: chống Android tự tắt Linux", v -> showKillerHelp());
        button(box, "Xem nhật ký lỗi", v -> showLog());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        scroll.setFitsSystemWindows(true);
        setContentView(scroll);

        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_EXTERNAL_STORAGE}, 0);
        askBattery();
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            boolean installed = Paths.installed(LauncherActivity.this);
            boolean busy = Status.installing, running = Status.running;
            String base = installed ? "Đã cài Linux." : "Chưa cài Linux. Cần khoảng 10 GB trống, nên dùng Wi-Fi.";
            status.setText(Status.message.isEmpty() ? base : Status.message);
            progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            progress.setIndeterminate(Status.percent < 0);
            if (Status.percent >= 0) progress.setProgress(Status.percent);
            install.setText(installed ? "Cài lại Linux (xóa dữ liệu trong Linux)" : "Cài đặt Linux (tải về)");
            install.setEnabled(!busy && !running);
            importFile.setEnabled(!busy && !running);
            start.setEnabled(installed && !busy && !running);
            open.setVisibility(running ? View.VISIBLE : View.GONE);
            stop.setVisibility(running ? View.VISIBLE : View.GONE);
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == PICK_ROOTFS && result == RESULT_OK && data != null) confirmInstall(data.getData());
    }

    private void confirmInstall(Uri file) {
        if (!Paths.installed(this)) {
            LinuxService.send(this, LinuxService.ACTION_INSTALL, file);
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("Cài lại sẽ XÓA mọi file và phần mềm bạn đã thêm bên trong Linux. Tiếp tục?")
                .setPositiveButton("Xóa và cài lại", (d, w) -> LinuxService.send(this, LinuxService.ACTION_INSTALL, file))
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void askBattery() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) return;
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {
        }
    }

    private void showKillerHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Chống Android tự tắt Linux")
                .setMessage("Android 12 trở lên tự diệt tiến trình con, làm KDE bị văng (lỗi signal 9).\n\n"
                        + "Android 14+: Cài đặt → Thông tin điện thoại → chạm \"Số bản dựng\" 7 lần → Tùy chọn nhà phát triển → "
                        + "bật \"Tắt các hạn chế đối với tiến trình con\" (Disable child process restrictions) → khởi động lại máy.\n\n"
                        + "Android 12/13: cần chạy lệnh qua ADB, xem README.")
                .setPositiveButton("Mở Tùy chọn nhà phát triển", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                    } catch (Exception e) {
                        Toast.makeText(this, "Hãy bật Tùy chọn nhà phát triển trước", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showLog() {
        String log = "== KDE ==\n" + tail(Paths.sessionLog(this)) + "\n== X server ==\n" + tail(Paths.x11Log(this));
        TextView view = text(log, 11);
        view.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new AlertDialog.Builder(this).setView(scroll)
                .setPositiveButton("Sao chép", (d, w) -> getSystemService(ClipboardManager.class)
                        .setPrimaryClip(ClipData.newPlainText("log", log)))
                .setNegativeButton("Đóng", null).show();
    }

    private static String tail(File f) {
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            int n = (int) Math.min(in.length(), 8000);
            byte[] buf = new byte[n];
            in.seek(in.length() - n);
            in.readFully(buf);
            return new String(buf);
        } catch (IOException e) {
            return "(chưa có)";
        }
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, 12, 0, 12);
        return t;
    }

    private Button button(LinearLayout box, String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        box.addView(b);
        return b;
    }

    private interface OnToggle {
        void set(boolean on);
    }

    private void toggle(LinearLayout box, String label, boolean value, OnToggle onToggle) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setChecked(value);
        s.setPadding(0, 16, 0, 16);
        s.setOnCheckedChangeListener((v, on) -> onToggle.set(on));
        box.addView(s);
    }
}
