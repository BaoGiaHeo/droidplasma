package io.github.droidplasma;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Window;

import com.termux.x11.LorieApp;
import com.termux.x11.MainActivity;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.WeakHashMap;

/** Application: đặt cấu hình hiển thị mặc định và gắn bộ ánh xạ tay cầm vào màn hình desktop. */
public class DeskApp extends LorieApp {
    private final Map<Activity, GamepadMapper> mappers = new WeakHashMap<>();

    @Override
    public void onCreate() {
        applyDefaults();
        super.onCreate();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityPostCreated(Activity a, Bundle b) {
                if (a instanceof MainActivity) hook((MainActivity) a);
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityPaused(Activity a) {
                GamepadMapper m = mappers.get(a);
                if (m != null) m.releaseAll();
            }
            @Override public void onActivityDestroyed(Activity a) { mappers.remove(a); }
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityResumed(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        });
    }

    private void applyDefaults() {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(this);
        if (p.getBoolean("droid_defaults_set", false)) return;
        p.edit()
                .putBoolean("droid_defaults_set", true)
                .putString("touchMode", "1")                  // cảm ứng = touchpad
                .putBoolean("fullscreen", true)
                .putBoolean("hideCutout", true)
                .putString("screenIdleTimeout", "never")
                .putString("displayResolutionMode", "scaled")
                .putInt("displayScale", 200)                  // chữ to dễ nhìn, game nhẹ hơn
                .putString("forceOrientation", "landscape")
                .apply();
    }

    /** Chen vào Window.Callback để nhận sự kiện tay cầm trước khi Termux:X11 xử lý. */
    private void hook(MainActivity activity) {
        GamepadMapper mapper = new GamepadMapper(activity);
        mappers.put(activity, mapper);
        Window window = activity.getWindow();
        Window.Callback original = window.getCallback();
        window.setCallback((Window.Callback) Proxy.newProxyInstance(
                getClassLoader(), new Class<?>[]{Window.Callback.class}, (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("dispatchKeyEvent") && mapper.onKey((KeyEvent) args[0]))
                        return true;
                    if (name.equals("dispatchGenericMotionEvent") && mapper.onMotion((MotionEvent) args[0]))
                        return true;
                    if (name.equals("onWindowFocusChanged") && !(Boolean) args[0])
                        mapper.releaseAll();
                    try {
                        return method.invoke(original, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
    }
}
