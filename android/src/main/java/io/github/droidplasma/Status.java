package io.github.droidplasma;

/** Trạng thái dùng chung giữa service và màn hình chính. */
final class Status {
    static volatile String message = "";
    static volatile int percent = -1;
    static volatile boolean installing;
    static volatile boolean running;

    static void set(String m, int p) {
        message = m;
        percent = p;
    }
}
