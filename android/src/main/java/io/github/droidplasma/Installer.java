package io.github.droidplasma;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;
import android.system.ErrnoException;
import android.system.Os;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** Tải rootfs (Debian + KDE đã cài sẵn) và giải nén vào bộ nhớ riêng của app. */
final class Installer {
    private static final long MIN_FREE_BYTES = 10L * 1024 * 1024 * 1024;

    static void install(Context c, Uri localFile) throws Exception {
        long free = new StatFs(c.getFilesDir().getPath()).getAvailableBytes();
        if (free < MIN_FREE_BYTES)
            throw new IOException("Cần ít nhất 10 GB trống, hiện còn " + free / (1024 * 1024 * 1024) + " GB.");

        File staging = new File(c.getFilesDir(), "rootfs.tmp");
        delete(staging);
        if (!staging.mkdirs()) throw new IOException("Không tạo được thư mục cài đặt");

        if (localFile != null) {
            long size = -1;
            try (android.os.ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(localFile, "r")) {
                if (fd != null) size = fd.getStatSize();
            }
            try (InputStream in = c.getContentResolver().openInputStream(localFile)) {
                extract(in, size, staging);
            }
        } else {
            File archive = new File(c.getFilesDir(), "rootfs.tar.xz");
            download(BuildConfig.ROOTFS_URL, archive);
            try (InputStream in = new FileInputStream(archive)) {
                extract(in, archive.length(), staging);
            } finally {
                //noinspection ResultOfMethodCallIgnored
                archive.delete();
            }
        }

        if (!new File(staging, "usr/bin/startplasma-x11").exists())
            throw new IOException("File rootfs không hợp lệ (thiếu KDE Plasma).");
        new File(staging, ".droidplasma-installed").createNewFile();
        File target = Paths.rootfs(c);
        delete(target);
        if (!staging.renameTo(target)) throw new IOException("Không đổi tên được thư mục rootfs");
    }

    private static HttpURLConnection open(String url, long from) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(60000);
        if (from > 0) conn.setRequestProperty("Range", "bytes=" + from + "-");
        return conn;
    }

    private static void download(String url, File out) throws Exception {
        Status.set("Đang lấy thông tin bản cài...", -1);
        String expected;
        HttpURLConnection sum = open(url + ".sha256", 0);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(sum.getInputStream()))) {
            expected = r.readLine().trim().split("\\s+")[0];
        } catch (FileNotFoundException e) {
            throw new IOException("Không tìm thấy rootfs trên GitHub. Repo phải để Public và workflow Build phải chạy xong.\n" + url);
        }

        // Tải dở lần trước thì tải tiếp, miễn vẫn là cùng một bản.
        File tag = new File(out.getPath() + ".expected");
        if (!expected.equals(readLine(tag))) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            try (FileOutputStream o = new FileOutputStream(tag)) {
                o.write(expected.getBytes());
            }
        }

        long have = out.length();
        HttpURLConnection conn = open(url, have);
        int code = conn.getResponseCode();
        if (code != 416) { // 416 = đã tải đủ
            if (code != 200 && code != 206) throw new IOException("Tải thất bại, HTTP " + code);
            boolean append = code == 206;
            if (!append) have = 0;
            long total = have + conn.getContentLengthLong();
            try (InputStream in = conn.getInputStream(); OutputStream o = new FileOutputStream(out, append)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) != -1) {
                    o.write(buf, 0, n);
                    have += n;
                    Status.set("Đang tải Linux: " + have / (1024 * 1024) + " / " + total / (1024 * 1024) + " MB",
                            total > 0 ? (int) (have * 100 / total) : -1);
                }
            }
        }

        Status.set("Đang kiểm tra file tải về...", -1);
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(out)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) != -1) sha.update(buf, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format("%02x", b & 0xff));
        if (!hex.toString().equalsIgnoreCase(expected)) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            throw new IOException("File tải về bị lỗi, bấm cài lại.");
        }
    }

    private static String readLine(File f) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f)))) {
            return r.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static final class Counting extends FilterInputStream {
        long count;
        Counting(InputStream in) { super(in); }
        @Override public int read() throws IOException {
            int b = super.read();
            if (b >= 0) count++;
            return b;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }
    }

    private static void extract(InputStream raw, long size, File dest) throws Exception {
        Counting counting = new Counting(raw);
        String root = dest.getCanonicalPath();
        List<String[]> hardLinks = new ArrayList<>();
        byte[] buf = new byte[1 << 16];
        try (TarArchiveInputStream tar = new TarArchiveInputStream(new XZInputStream(new BufferedInputStream(counting, 1 << 16)))) {
            TarArchiveEntry e;
            int files = 0;
            while ((e = tar.getNextEntry()) != null) {
                String name = clean(e.getName());
                if (name.isEmpty()) continue;
                File out = new File(dest, name);
                File parent = out.getParentFile();
                if (parent == null) continue;
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
                // Không cho ghi xuyên qua symlink ra ngoài thư mục rootfs.
                if (!(parent.getCanonicalPath() + "/").startsWith(root + "/"))
                    throw new IOException("Đường dẫn không an toàn: " + name);

                if (e.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.mkdir();
                    chmod(out, (e.getMode() & 01777) | 0700);
                } else if (e.isSymbolicLink()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                    Os.symlink(e.getLinkName(), out.getPath());
                } else if (e.isLink()) {
                    hardLinks.add(new String[]{clean(e.getLinkName()), name});
                } else if (e.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                    try (OutputStream o = new FileOutputStream(out)) {
                        int n;
                        while ((n = tar.read(buf)) != -1) o.write(buf, 0, n);
                    }
                    chmod(out, (e.getMode() & 0777) | 0600);
                }
                if (++files % 500 == 0)
                    Status.set("Đang giải nén: " + files + " file", size > 0 ? (int) (counting.count * 100 / size) : -1);
            }
        }
        // Android cấm hard link nên chép thành file riêng.
        for (String[] link : hardLinks) {
            File from = new File(dest, link[0]), to = new File(dest, link[1]);
            if (!from.isFile()) continue;
            try (InputStream in = new FileInputStream(from); OutputStream o = new FileOutputStream(to)) {
                int n;
                while ((n = in.read(buf)) != -1) o.write(buf, 0, n);
            }
            chmod(to, (Os.stat(from.getPath()).st_mode & 0777) | 0600);
        }
    }

    private static String clean(String name) throws IOException {
        while (name.startsWith("./") || name.startsWith("/")) name = name.substring(name.startsWith("/") ? 1 : 2);
        if (name.equals(".") || name.equals("..") || name.startsWith("../") || name.contains("/../") || name.endsWith("/.."))
            if (!name.equals(".")) throw new IOException("Đường dẫn không an toàn: " + name);
        return name.equals(".") ? "" : name;
    }

    private static void chmod(File f, int mode) {
        try {
            Os.chmod(f.getPath(), mode);
        } catch (ErrnoException ignored) {
        }
    }

    /** rm -rf của Android không đi theo symlink, an toàn hơn tự duyệt cây. */
    static void delete(File f) throws Exception {
        new ProcessBuilder("/system/bin/rm", "-rf", f.getAbsolutePath()).start().waitFor();
    }
}
