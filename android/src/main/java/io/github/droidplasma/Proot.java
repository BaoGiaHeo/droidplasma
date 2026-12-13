package io.github.droidplasma;

import android.content.Context;
import android.content.res.AssetManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Environment;
import android.preference.PreferenceManager;
import android.system.ErrnoException;
import android.system.Os;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

/** Chuẩn bị môi trường và dựng lệnh proot (chạy Linux không cần root). */
final class Proot {

    static void prepare(Context c) throws IOException, ErrnoException {
        File tools = Paths.tools(c);
        mkdirs(tools);
        for (String name : new String[]{"proot", "loader", "libtalloc.so.2", "libandroid-shmem.so"}) {
            File out = new File(tools, name);
            copyAsset(c.getAssets(), "proot/" + name, out);
            Os.chmod(out.getPath(), 0700);
        }

        File root = Paths.rootfs(c);
        File tmp = new File(root, "tmp");
        mkdirs(tmp);
        Os.chmod(tmp.getPath(), 01777);
        mkdirs(new File(root, ".l2s"));
        mkdirs(new File(root, ".fake"));

        File session = new File(root, "usr/local/bin/droid-session");
        copyAsset(c.getAssets(), "linux/droid-session", session);
        Os.chmod(session.getPath(), 0755);
        File wine = new File(root, "usr/local/bin/droid-install-wine");
        copyAsset(c.getAssets(), "linux/droid-install-wine", wine);
        Os.chmod(wine.getPath(), 0755);

        writeNetworkFiles(c, root);

        // Android chặn một số file trong /proc; đưa bản giả vào cho công cụ Linux khỏi lỗi.
        write(new File(root, ".fake/loadavg"), "0.12 0.07 0.02 2/165 765\n");
        write(new File(root, ".fake/stat"), "cpu  1957 0 2877 93280 262 342 254 87 0 0\n"
                + "cpu0 31 0 226 12027 82 10 4 9 0 0\nctxt 140223\nbtime 1680020856\nprocesses 772\nprocs_running 2\nprocs_blocked 0\n");
        write(new File(root, ".fake/uptime"), "124.08 932.80\n");
        write(new File(root, ".fake/version"), "Linux version 6.2.1-droidplasma (proot) #1 SMP PREEMPT\n");
        write(new File(root, ".fake/vmstat"), "nr_free_pages 797964\n");
        write(new File(root, ".fake/cap_last_cap"), "40\n");
    }

    /** DNS lấy theo mạng Android đang dùng (Wi-Fi/4G/VPN). Gọi lại khi đổi mạng. */
    static void writeNetworkFiles(Context c, File root) throws IOException {
        StringBuilder dns = new StringBuilder();
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        Network net = cm.getActiveNetwork();
        LinkProperties link = net == null ? null : cm.getLinkProperties(net);
        if (link != null)
            for (InetAddress a : link.getDnsServers())
                if (a.getHostAddress() != null && !a.getHostAddress().contains("%"))
                    dns.append("nameserver ").append(a.getHostAddress()).append('\n');
        dns.append("nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
        write(new File(root, "etc/resolv.conf"), dns.toString());
        write(new File(root, "etc/hosts"), "127.0.0.1 localhost droidplasma\n::1 localhost ip6-localhost\n");
        write(new File(root, "etc/hostname"), "droidplasma\n");
    }

    static ProcessBuilder command(Context c, String... program) {
        File root = Paths.rootfs(c);
        File tools = Paths.tools(c);
        List<String> cmd = new ArrayList<>(Arrays.asList(
                new File(tools, "proot").getPath(),
                "--kill-on-exit", "--link2symlink", "--sysvipc", "-L",
                "--kernel-release=6.2.1-droidplasma",
                "-0", "-r", root.getPath(), "-w", "/root",
                "-b", "/dev", "-b", "/proc", "-b", "/sys",
                "-b", "/dev/urandom:/dev/random",
                "-b", "/proc/self/fd:/dev/fd",
                "-b", new File(root, "tmp").getPath() + ":/dev/shm"));

        String[][] fakes = {{"loadavg", "/proc/loadavg"}, {"stat", "/proc/stat"}, {"uptime", "/proc/uptime"},
                {"version", "/proc/version"}, {"vmstat", "/proc/vmstat"}, {"cap_last_cap", "/proc/sys/kernel/cap_last_cap"}};
        for (String[] f : fakes)
            if (!readable(f[1])) {
                cmd.add("-b");
                cmd.add(new File(root, ".fake/" + f[0]).getPath() + ":" + f[1]);
            }

        File sdcard = Environment.getExternalStorageDirectory();
        if (sdcard.canRead()) {
            cmd.add("-b");
            cmd.add(sdcard.getPath() + ":/sdcard");
        }

        boolean gpu = PreferenceManager.getDefaultSharedPreferences(c).getBoolean("useGpu", true);
        cmd.addAll(Arrays.asList("/usr/bin/env", "-i",
                "HOME=/root", "USER=root", "LOGNAME=root", "TERM=xterm-256color",
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/usr/games:/usr/local/games",
                "LANG=vi_VN.UTF-8", "TZ=" + TimeZone.getDefault().getID(),
                "DROID_GPU=" + (gpu ? "1" : "0")));
        cmd.addAll(Arrays.asList(program));

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().remove("LD_PRELOAD");
        pb.environment().put("LD_LIBRARY_PATH", tools.getPath());
        pb.environment().put("PROOT_LOADER", new File(tools, "loader").getPath());
        pb.environment().put("PROOT_TMP_DIR", c.getCacheDir().getPath());
        pb.environment().put("PROOT_L2S_DIR", new File(root, ".l2s").getPath());
        return pb;
    }

    private static boolean readable(String path) {
        try (InputStream in = new java.io.FileInputStream(path)) {
            return in.read() >= 0;
        } catch (IOException e) {
            return false;
        }
    }

    private static void mkdirs(File f) throws IOException {
        if (!f.isDirectory() && !f.mkdirs()) throw new IOException("Không tạo được " + f);
    }

    private static void write(File f, String text) throws IOException {
        // Có thể là symlink (vd resolv.conf): xóa trước để không ghi xuyên ra ngoài rootfs.
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(text.getBytes());
        }
    }

    private static void copyAsset(AssetManager assets, String name, File out) throws IOException {
        File parent = out.getParentFile();
        if (parent != null) mkdirs(parent);
        //noinspection ResultOfMethodCallIgnored
        out.delete();
        try (InputStream in = assets.open(name); OutputStream o = new FileOutputStream(out)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) != -1) o.write(buf, 0, n);
        }
    }
}
