package io.github.droidplasma;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.Uri;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;

import java.io.File;
import java.io.IOException;

/** Service chạy nền: cài đặt, khởi động X server + phiên KDE, và dừng tất cả. */
public class LinuxService extends Service {
    static final String ACTION_INSTALL = "install";
    static final String ACTION_START = "start";
    static final String ACTION_STOP = "stop";

    private PowerManager.WakeLock wakeLock;
    private AudioBridge audio;
    private ConnectivityManager.NetworkCallback networkCallback;
    private volatile int generation;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_STOP : intent.getAction();
        if (ACTION_INSTALL.equals(action)) {
            foreground("Đang cài đặt Linux");
            install(intent.getData());
        } else if (ACTION_START.equals(action)) {
            foreground("Linux đang chạy");
            startDesktop();
        } else {
            stopDesktop();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void foreground(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("linux", "Linux", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, LauncherActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, LinuxService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "linux")
                .setSmallIcon(R.drawable.ic_droidplasma)
                .setContentTitle("DroidPlasma")
                .setContentText(text)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Dừng Linux", stop).build())
                .setOngoing(true)
                .build());
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "droidplasma:linux");
            wakeLock.acquire();
        }
    }

    private void install(Uri localFile) {
        if (Status.installing || Status.running) return;
        Status.installing = true;
        new Thread(() -> {
            try {
                Installer.install(this, localFile);
                Status.set("Cài xong. Bấm \"Khởi động desktop\".", -1);
            } catch (Throwable e) {
                Status.set("Lỗi cài đặt: " + e.getMessage(), -1);
            } finally {
                Status.installing = false;
                stopForeground(true);
                stopSelf();
            }
        }).start();
    }

    private synchronized void startDesktop() {
        if (Status.running || !Paths.installed(this)) return;
        Status.running = true;
        Status.set("Đang khởi động...", -1);
        int mine = ++generation;
        new Thread(() -> {
            try {
                killChildren(); // dọn tiến trình sót từ lần trước
                Proot.prepare(this);
                File tmp = new File(Paths.rootfs(this), "tmp");
                Installer.delete(new File(tmp, ".X11-unix"));
                Installer.delete(new File(tmp, ".X0-lock"));
                File audioSocket = new File(tmp, "droid-audio.sock");
                Installer.delete(audioSocket);

                startXServer(tmp);
                File x = new File(tmp, ".X11-unix/X0");
                for (int i = 0; i < 150 && !x.exists(); i++) Thread.sleep(100);
                if (!x.exists()) throw new IOException("X server không chạy được. Xem nhật ký.");

                java.lang.Process session = Proot.command(this, "/usr/local/bin/droid-session")
                        .redirectErrorStream(true)
                        .redirectOutput(Paths.sessionLog(this))
                        .start();
                audio = new AudioBridge(audioSocket);
                audio.start();
                watchNetwork();
                Status.set("Linux đang chạy.", -1);

                int code = session.waitFor();
                if (mine == generation) {
                    Status.set("Phiên KDE đã thoát (mã " + code + "). Nếu không phải bạn đăng xuất, xem nhật ký.", -1);
                    stopDesktop();
                    stopSelf();
                }
            } catch (Throwable e) {
                if (mine == generation) {
                    Status.set("Lỗi khởi động: " + e.getMessage(), -1);
                    stopDesktop();
                    stopSelf();
                }
            }
        }).start();
    }

    /** Chạy X server của Termux:X11 bằng app_process; nó tự báo cho màn hình desktop kết nối vào. */
    private void startXServer(File tmp) throws IOException {
        File root = Paths.rootfs(this);
        File xkb = new File(root, "usr/share/xkeyboard-config-2");
        if (!xkb.isDirectory()) xkb = new File(root, "usr/share/X11/xkb");
        ProcessBuilder pb = new ProcessBuilder("/system/bin/app_process", "-Xnoimage-dex2oat", "/",
                "com.termux.x11.CmdEntryPoint", ":0");
        pb.environment().put("CLASSPATH", getApplicationInfo().sourceDir);
        pb.environment().put("TMPDIR", tmp.getPath());
        pb.environment().put("XKB_CONFIG_ROOT", xkb.getPath());
        pb.environment().remove("LD_LIBRARY_PATH");
        pb.environment().remove("LD_PRELOAD");
        pb.redirectErrorStream(true).redirectOutput(Paths.x11Log(this)).start();
    }

    private void watchNetwork() {
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network network, LinkProperties lp) {
                try {
                    Proot.writeNetworkFiles(LinuxService.this, Paths.rootfs(LinuxService.this));
                } catch (IOException ignored) {
                }
            }
        };
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networkCallback);
    }

    private synchronized void stopDesktop() {
        generation++;
        if (audio != null) audio.shutdown();
        audio = null;
        if (networkCallback != null) getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
        networkCallback = null;
        killChildren();
        sendBroadcast(new Intent("com.termux.x11.ACTION_STOP").setPackage(getPackageName()));
        Status.running = false;
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
        stopForeground(true);
    }

    /** App chỉ nhìn thấy tiến trình của chính mình trong /proc, nên diệt mọi PID khác là dọn sạch Linux. */
    static void killChildren() {
        String[] entries = new File("/proc").list();
        if (entries == null) return;
        for (String name : entries) {
            if (!name.matches("\\d+")) continue;
            int pid = Integer.parseInt(name);
            if (pid == Process.myPid()) continue;
            try {
                if (android.system.Os.stat("/proc/" + pid).st_uid == Process.myUid()) Process.killProcess(pid);
            } catch (android.system.ErrnoException ignored) {
            }
        }
    }

    static void send(Context c, String action, Uri data) {
        Intent i = new Intent(c, LinuxService.class).setAction(action).setData(data);
        if (ACTION_STOP.equals(action)) c.startService(i);
        else c.startForegroundService(i);
    }

    @Override
    public void onDestroy() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
        super.onDestroy();
    }
}
