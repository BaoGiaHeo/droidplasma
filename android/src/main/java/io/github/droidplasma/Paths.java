package io.github.droidplasma;

import android.content.Context;

import java.io.File;

final class Paths {
    static File rootfs(Context c) { return new File(c.getFilesDir(), "rootfs"); }
    static File installedMarker(Context c) { return new File(rootfs(c), ".droidplasma-installed"); }
    static File tools(Context c) { return new File(c.getFilesDir(), "proot"); }
    static File x11Log(Context c) { return new File(c.getFilesDir(), "x11.log"); }
    static File sessionLog(Context c) { return new File(c.getFilesDir(), "session.log"); }
    static boolean installed(Context c) { return installedMarker(c).exists(); }
}
