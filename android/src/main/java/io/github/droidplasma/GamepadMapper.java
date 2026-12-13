package io.github.droidplasma;

import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.Toast;

import com.termux.x11.LorieView;
import com.termux.x11.MainActivity;

import java.util.HashMap;
import java.util.Map;

/**
 * Đổi tay cầm thành chuột + bàn phím (Linux trong proot không đọc được tay cầm trực tiếp).
 * Ba kiểu, đổi bằng cách bấm START + SELECT: Desktop -> FPS (WASD) -> Phím mũi tên.
 * Muốn đổi nút thì sửa hàm outputFor() và build lại.
 */
final class GamepadMapper {
    private static final String[] PROFILE_NAMES = {"Desktop (cần trái = chuột)", "Game 3D (WASD)", "Game 2D / đua xe (mũi tên)"};
    private static final int DESKTOP = 0, FPS = 1, ARROWS = 2;

    // Output > 0 là keycode Android, output < 0 là nút chuột (-1 trái, -2 giữa, -3 phải), 0 là bỏ trống.
    private static final int MOUSE_LEFT = -1, MOUSE_MIDDLE = -2, MOUSE_RIGHT = -3;

    private static final float DEAD_ZONE = 0.18f;
    private static final float STICK_DIGITAL = 0.45f;

    private final MainActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Integer> held = new HashMap<>();
    private float leftX, leftY, rightX, rightY, scrollAccX, scrollAccY;
    private boolean ticking, startDown, selectDown;

    GamepadMapper(MainActivity activity) {
        this.activity = activity;
    }

    private int profile() {
        return PreferenceManager.getDefaultSharedPreferences(activity).getInt("gamepadProfile", DESKTOP);
    }

    private boolean enabled() {
        return PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("gamepadMapping", true);
    }

    private static boolean fromGamepad(int source) {
        return (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    boolean onKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean dpad = code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER;
        if (!enabled() || !(KeyEvent.isGamepadButton(code) || dpad) || !fromGamepad(e.getSource()))
            return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (down && e.getRepeatCount() > 0) return true;

        if (code == KeyEvent.KEYCODE_BUTTON_START) startDown = down;
        if (code == KeyEvent.KEYCODE_BUTTON_SELECT) selectDown = down;
        if (down && startDown && selectDown) {
            releaseAll();
            int next = (profile() + 1) % PROFILE_NAMES.length;
            PreferenceManager.getDefaultSharedPreferences(activity).edit().putInt("gamepadProfile", next).apply();
            Toast.makeText(activity, "Tay cầm: " + PROFILE_NAMES[next], Toast.LENGTH_SHORT).show();
            return true;
        }
        set("key" + code, outputFor(code), down);
        return true;
    }

    private int outputFor(int button) {
        int p = profile();
        switch (button) {
            case KeyEvent.KEYCODE_BUTTON_A: return p == DESKTOP ? MOUSE_LEFT : KeyEvent.KEYCODE_SPACE;
            case KeyEvent.KEYCODE_BUTTON_B: return p == DESKTOP ? MOUSE_RIGHT : p == FPS ? KeyEvent.KEYCODE_CTRL_LEFT : KeyEvent.KEYCODE_ESCAPE;
            case KeyEvent.KEYCODE_BUTTON_X: return p == DESKTOP ? KeyEvent.KEYCODE_ENTER : KeyEvent.KEYCODE_E;
            case KeyEvent.KEYCODE_BUTTON_Y: return p == DESKTOP ? KeyEvent.KEYCODE_META_LEFT : p == FPS ? KeyEvent.KEYCODE_Q : KeyEvent.KEYCODE_N;
            case KeyEvent.KEYCODE_BUTTON_L1: return p == DESKTOP ? KeyEvent.KEYCODE_ALT_LEFT : KeyEvent.KEYCODE_SHIFT_LEFT;
            case KeyEvent.KEYCODE_BUTTON_R1: return p == DESKTOP ? KeyEvent.KEYCODE_TAB : KeyEvent.KEYCODE_R;
            case KeyEvent.KEYCODE_BUTTON_L2: return MOUSE_RIGHT;
            case KeyEvent.KEYCODE_BUTTON_R2: return MOUSE_LEFT;
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return KeyEvent.KEYCODE_F;
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return MOUSE_MIDDLE;
            case KeyEvent.KEYCODE_BUTTON_START: return p == DESKTOP ? 0 : KeyEvent.KEYCODE_ENTER;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return KeyEvent.KEYCODE_ESCAPE;
            case KeyEvent.KEYCODE_DPAD_UP: return KeyEvent.KEYCODE_DPAD_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return KeyEvent.KEYCODE_DPAD_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER: return KeyEvent.KEYCODE_ENTER;
            default: return 0;
        }
    }

    boolean onMotion(MotionEvent e) {
        if (!enabled() || (e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || e.getAction() != MotionEvent.ACTION_MOVE)
            return false;

        leftX = dead(e.getAxisValue(MotionEvent.AXIS_X));
        leftY = dead(e.getAxisValue(MotionEvent.AXIS_Y));
        rightX = dead(e.getAxisValue(MotionEvent.AXIS_Z));
        rightY = dead(e.getAxisValue(MotionEvent.AXIS_RZ));

        float hatX = e.getAxisValue(MotionEvent.AXIS_HAT_X), hatY = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        set("hatL", KeyEvent.KEYCODE_DPAD_LEFT, hatX < -0.5f);
        set("hatR", KeyEvent.KEYCODE_DPAD_RIGHT, hatX > 0.5f);
        set("hatU", KeyEvent.KEYCODE_DPAD_UP, hatY < -0.5f);
        set("hatD", KeyEvent.KEYCODE_DPAD_DOWN, hatY > 0.5f);

        float lt = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
        float rt = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS));
        set("lt", MOUSE_RIGHT, lt > 0.35f);
        set("rt", MOUSE_LEFT, rt > 0.35f);

        int p = profile();
        if (p != DESKTOP) {
            boolean wasd = p == FPS;
            set("lsL", wasd ? KeyEvent.KEYCODE_A : KeyEvent.KEYCODE_DPAD_LEFT, leftX < -STICK_DIGITAL);
            set("lsR", wasd ? KeyEvent.KEYCODE_D : KeyEvent.KEYCODE_DPAD_RIGHT, leftX > STICK_DIGITAL);
            set("lsU", wasd ? KeyEvent.KEYCODE_W : KeyEvent.KEYCODE_DPAD_UP, leftY < -STICK_DIGITAL);
            set("lsD", wasd ? KeyEvent.KEYCODE_S : KeyEvent.KEYCODE_DPAD_DOWN, leftY > STICK_DIGITAL);
        }
        if (!ticking) {
            ticking = true;
            handler.post(tick);
        }
        return true;
    }

    private static float dead(float v) {
        float a = Math.abs(v);
        return a < DEAD_ZONE ? 0 : Math.signum(v) * (a - DEAD_ZONE) / (1 - DEAD_ZONE);
    }

    /** Chuột và cuộn chạy liên tục khi cần analog đang nghiêng. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            LorieView view = activity.getLorieView();
            boolean desktop = profile() == DESKTOP;
            float mx = desktop ? leftX : rightX, my = desktop ? leftY : rightY;
            float sx = desktop ? rightX : 0, sy = desktop ? rightY : 0;
            if (view == null || (mx == 0 && my == 0 && sx == 0 && sy == 0)) {
                ticking = false;
                return;
            }
            if (mx != 0 || my != 0)
                view.sendMouseEvent(mx * Math.abs(mx) * 16f, my * Math.abs(my) * 16f, 0, false, true);
            if (sx != 0 || sy != 0) {
                scrollAccX += sx * 18f;
                scrollAccY += sy * 18f;
                if (Math.abs(scrollAccX) >= 120 || Math.abs(scrollAccY) >= 120) {
                    view.sendMouseWheelEvent((int) (scrollAccX / 120) * 120f, (int) (scrollAccY / 120) * 120f);
                    scrollAccX %= 120;
                    scrollAccY %= 120;
                }
            }
            handler.postDelayed(this, 8);
        }
    };

    /** Nhiều nguồn (nút, trục) có thể cùng giữ một phím: chỉ nhả khi không còn nguồn nào giữ. */
    private void set(String source, int output, boolean down) {
        if (down) {
            if (output == 0 || held.containsKey(source)) return;
            boolean already = held.containsValue(output);
            held.put(source, output);
            if (!already) send(output, true);
        } else {
            Integer old = held.remove(source);
            if (old != null && !held.containsValue(old)) send(old, false);
        }
    }

    private void send(int output, boolean down) {
        LorieView view = activity.getLorieView();
        if (view == null) return;
        if (output < 0) view.sendMouseEvent(0, 0, -output, down, true);
        else view.sendKeyEvent(0, output, down);
    }

    void releaseAll() {
        for (Integer output : new java.util.HashSet<>(held.values())) send(output, false);
        held.clear();
        leftX = leftY = rightX = rightY = 0;
        startDown = selectDown = false;
        handler.removeCallbacks(tick);
        ticking = false;
    }
}
