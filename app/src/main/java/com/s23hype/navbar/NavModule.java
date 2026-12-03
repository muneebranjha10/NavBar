package com.s23hype.navbar;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.animation.PathInterpolator;
import java.lang.reflect.Proxy;
import java.util.List;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

public final class NavModule extends XposedModule {
    private static final String TAG = "S23NavBar";
    // Soft contrast endpoints: retain Samsung dark-intensity interpolation.
    private static final int LIGHT = 0xffe9e9e9, DARK = 0xff282828;
    private static final String PREFIX = "com.android.systemui.navigationbar.gestural.";
    private static final String HOME = PREFIX + "NavigationHandle";
    private static final String HINT = PREFIX + "NavigationHintHandle";
    private static final String DRAWABLE = PREFIX + "GestureHintDrawable";
    private final WeakHashMap<View, State> states = new WeakHashMap<>();
    private boolean installed;
    private Field radius, bottom, paint, lightColor, darkColor;
    private boolean failureLogged;
    private final WeakHashMap<LayerDrawable, PillVisual> visuals = new WeakHashMap<>();
    private ClassLoader systemLoader;
    private Handler main;
    private Context systemContext;
    private Object taskListener;
    private boolean taskRegistrationAttempted, onHome, contrastHookReady;
    private final ArgbEvaluator contrastEvaluator = new ArgbEvaluator();
    private float visibility = 1f;
    private ValueAnimator fade;
    private final Runnable refreshTask = this::updateTopTask;
    private final Runnable endGesture = () -> { if (onHome) fadeTo(0f, 220); };

    private static final class PillVisual {
        final GradientDrawable primary, secondary;
        float dark;
        int color = Integer.MIN_VALUE;
        int opacity = -1;
        PillVisual(GradientDrawable primary, GradientDrawable secondary, float dark) {
            this.primary = primary; this.secondary = secondary; this.dark = dark;
        }
    }

    private static final class State {
        Drawable background;
        Drawable effect;
        int w, h, margin, offset, originalWidth = Integer.MIN_VALUE;
        boolean landscape;
        boolean logged, pending;
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!"com.android.systemui".equals(param.getPackageName()) || !param.isFirstPackage() || installed) return;
        installed = true;
        ClassLoader cl = param.getClassLoader();
        systemLoader = cl;
        main = new Handler(Looper.getMainLooper());
        installVisualHooks(cl);
        // Each renderer is independent. No Samsung static flags or application access here.
        try {
            Class<?> type = Class.forName(HOME, false, cl);
            Method setter = type.getDeclaredMethod("setImageDrawable", Drawable.class);
            hook(setter).intercept(chain -> {
                Object result = chain.proceed();
                try { register((View) chain.getThisObject()); } catch (Throwable e) { report(e); }
                return result;
            });
            Log.i(TAG, "0.6 installed NavigationHandle.setImageDrawable");
            try {
                radius = field(type, "mRadius");
                bottom = field(type, "mBottom");
                paint = field(type, "mPaint");
                lightColor = field(type, "mLightColor");
                darkColor = field(type, "mDarkColor");
                hook(type.getDeclaredMethod("onDraw", Canvas.class)).intercept(chain -> {
                    try {
                        View v = (View) chain.getThisObject();
                        if (v != null && radius.getFloat(v) > 0 && !states.containsKey(v)) register(v);
                    } catch (Throwable e) { report(e); }
                    return chain.proceed();
                });
            } catch (Throwable e) { report(e); }
        } catch (Throwable e) { report(e); }
        try {
            Class<?> type = Class.forName(HINT, false, cl);
            Method rotation = type.getDeclaredMethod("setCurrentRotation", int.class, boolean.class);
            hook(rotation).intercept(chain -> {
                Object result = chain.proceed();
                try { register((View) chain.getThisObject()); } catch (Throwable e) { report(e); }
                return result;
            });
            Log.i(TAG, "0.6 installed NavigationHintHandle.setCurrentRotation");
        } catch (Throwable e) { report(e); }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static boolean center(View v) {
        if (v == null) return false;
        String cls = v.getClass().getName();
        if (HOME.equals(cls)) return true;
        if (!HINT.equals(cls)) return false;
        try {
            return "hint_center".equals(v.getResources().getResourceEntryName(v.getId()));
        } catch (Exception e) { return false; }
    }

    private void register(View v) {
        if (!center(v)) return;
        State state = states.get(v);
        if (state == null) {
            state = new State();
            states.put(v, state);
            final State saved = state;
            v.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob) -> {
                if (l != ol || t != ot || r != or || b != ob) schedule(view, saved);
            });
            v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View view) { schedule(view, saved); }
                public void onViewDetachedFromWindow(View view) {}
            });
        }
        // Native setter can replace the drawable or reset its layer insets.
        state.background = null;
        state.effect = null;
        schedule(v, state);
    }

    private void schedule(View v, State s) {
        if (s.pending) return;
        s.pending = true;
        v.post(() -> {
            s.pending = false;
            try { apply(v, s); } catch (Throwable e) { report(e); }
        });
    }

    @SuppressWarnings("deprecation")
    private static int displayWidth(View v) {
        Point p = new Point();
        if (v.getDisplay() != null) v.getDisplay().getRealSize(p);
        if (p.x <= 0 || p.y <= 0) {
            p.x = v.getResources().getDisplayMetrics().widthPixels;
            p.y = v.getResources().getDisplayMetrics().heightPixels;
        }
        return Math.max(1, Math.min(p.x, p.y));
    }

    private void apply(View v, State s) throws ReflectiveOperationException {
        if (!v.isAttachedToWindow() || v.getWidth() <= 0 || v.getHeight() <= 0) return;
        boolean landscape = v.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        // Side-mounted navigation windows cannot draw a bottom indicator; leave them stock.
        if (v.getHeight() > v.getWidth()) return;
        int screen = displayWidth(v);
        // Portrait reference footage: about 35% of the visible iPhone width.
        int target = Math.round(screen * (landscape ? 160f / 393f : 0.35f));
        int thickness = Math.max(2, Math.round(screen * 5f / 393f));
        int margin = Math.max(0, Math.round(screen * (landscape ? 5f : 8f) / 393f));
        Drawable bg = v.getBackground();
        boolean layered = bg instanceof LayerDrawable && DRAWABLE.equals(bg.getClass().getName());
        boolean canvas = HOME.equals(v.getClass().getName()) && radius != null && radius.getFloat(v) > 0;
        if (!layered && !canvas) return;

        // Center relative to the physical display rather than a cutout-offset nav container.
        // Keep the native input monitor, window flags and gesture insets untouched.
        int[] pos = new int[2];
        v.getLocationOnScreen(pos);
        int fullWidth = v.getResources().getDisplayMetrics().widthPixels;
        if (v.getDisplay() != null) {
            Point real = new Point();
            v.getDisplay().getRealSize(real);
            if (real.x > 0) fullWidth = real.x;
        }
        int centerOffset = fullWidth / 2 - (pos[0] + v.getWidth() / 2);
        if (!landscape) centerOffset = 0;
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.width > 0 && v.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) v.getParent();
            int desired = Math.min(parent.getWidth(), target + (layered ? 2 * Math.abs(centerOffset) : 0));
            if (desired >= target && lp.width != desired) {
                if (s.originalWidth == Integer.MIN_VALUE) s.originalWidth = lp.width;
                lp.width = desired;
                v.setLayoutParams(lp);
            }
        }

        int w = Math.min(v.getWidth(), target);
        int offset = layered ? Math.max(-(v.getWidth()-w)/2, Math.min((v.getWidth()-w)/2, centerOffset)) : 0;
        int h = Math.min(v.getHeight(), thickness);
        int m = Math.min(margin, Math.max(0, v.getHeight()-h));
        Drawable effect = HINT.equals(v.getClass().getName()) && ((ViewGroup)v).getChildCount() > 0
                ? ((ViewGroup)v).getChildAt(0).getBackground() : null;
        if (s.background == bg && s.effect == effect && s.w == w && s.h == h && s.margin == m && s.offset == offset && s.landscape == landscape) return;
        if (layered) {
            if (contrastHookReady) ensureTaskListener(v);
            style((LayerDrawable) bg, w, h, m, offset);
            // Keep Samsung's animated visual-indicator child, including native scale/alpha.
            if (effect instanceof LayerDrawable && DRAWABLE.equals(effect.getClass().getName())) {
                style((LayerDrawable) effect, w, h, m, offset);
            }
        } else {
            radius.setFloat(v, h / 2f);
            bottom.setFloat(v, m);
            lightColor.setInt(v, LIGHT);
            darkColor.setInt(v, DARK);
            // Refresh cached canvas color immediately, even if dark intensity hasn't changed.
            android.graphics.Paint p = (android.graphics.Paint) paint.get(v);
            if (p != null) {
                // Derive the current contrast from the already-rendered native paint.
                // Do not require an undocumented mDarkIntensity field on every firmware.
                int oldColor = p.getColor();
                int alpha = p.getAlpha();
                float luminance = (0.2126f * Color.red(oldColor)
                        + 0.7152f * Color.green(oldColor)
                        + 0.0722f * Color.blue(oldColor)) / 255f;
                p.setColor((Integer) new ArgbEvaluator()
                        .evaluate(1f - luminance, LIGHT, DARK));
                p.setAlpha(alpha);
            }
        }
        boolean orientationChanged = s.landscape != landscape;
        s.background = bg; s.effect = effect; s.w = w; s.h = h; s.margin = m; s.offset = offset; s.landscape = landscape;
        v.invalidate();
        if (!s.logged || orientationChanged) {
            s.logged = true;
            Log.i(TAG, "0.6 APPLIED " + v.getClass().getSimpleName() + " " + w + "x" + h
                    + " bottom=" + m + " targetWidth=" + target + " landscape=" + landscape + " centerOffset=" + offset);
        }
    }

    private void style(LayerDrawable layers, int w, int h, int m, int offset) {
        if (layers.getNumberOfLayers() != 2) return;
        Drawable oldPrimary = layers.getDrawable(0);
        Drawable oldSecondary = layers.getDrawable(1);
        if (oldPrimary == null || oldSecondary == null) return;
        PillVisual existing = visuals.get(layers);
        float dark = existing != null && oldPrimary == existing.primary
                ? existing.dark : oldSecondary.getAlpha() / 255f;
        GradientDrawable[] children = new GradientDrawable[2];
        layers.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
        for (int i=0; i<2; i++) {
            Drawable original = layers.getDrawable(i);
            if (original == null) return;
            GradientDrawable pill = new GradientDrawable();
            children[i] = pill;
            pill.setColor(i == 0 ? LIGHT : (contrastHookReady ? Color.TRANSPARENT : DARK));
            pill.setCornerRadius(h / 2f);
            pill.setSize(w, h);
            pill.setAlpha(contrastHookReady ? (i == 0 ? 255 : 0) : original.getAlpha());
            layers.setDrawable(i, pill);
            layers.setLayerGravity(i, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            layers.setLayerInset(i, Math.max(0, 2*offset), 0, Math.max(0, -2*offset), m);
            layers.setLayerWidth(i, w);
            layers.setLayerHeight(i, h);
        }
        PillVisual visual = new PillVisual(children[0], children[1], dark);
        if (contrastHookReady) {
            visuals.put(layers, visual);
            render(visual);
        }
        // Force LayerDrawable to recalculate the child bounds even when the
        // outer view hasn't been resized.
        Rect bounds = new Rect(layers.getBounds());
        if (!bounds.isEmpty()) {
            layers.setBounds(0, 0, 0, 0);
            layers.setBounds(bounds);
        }
        layers.invalidateSelf();
    }

    private void installVisualHooks(ClassLoader cl) {
        // Let Samsung continue to publish dark intensity, but use a single
        // independently colored pill rather than two overlapping tinted images.
        try {
            Class<?> drawable = Class.forName(DRAWABLE, false, cl);
            hook(drawable.getDeclaredMethod("setDarkIntensity", float.class)).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    PillVisual visual = visuals.get((LayerDrawable) chain.getThisObject());
                    if (visual != null) {
                        // Native code has just written the dark layer's alpha.
                        visual.dark = visual.secondary.getAlpha() / 255f;
                        visual.opacity = -1;
                        render(visual);
                    }
                } catch (Throwable error) { report(error); }
                return result;
            });
            contrastHookReady = true;
        } catch (Throwable error) { Log.w(TAG, "Contrast hook unavailable", error); }

        // The native gesture callback only affects indicator visibility, never input.
        try {
            Class<?> move = Class.forName(PREFIX + "GestureHintAnimator$onActionMove$1", false, cl);
            hook(move.getDeclaredMethod("run")).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    if (onHome) {
                        main.removeCallbacks(endGesture);
                        fadeTo(1f, 100);
                        main.postDelayed(endGesture, 1100);
                    }
                } catch (Throwable error) { report(error); }
                return result;
            });
        } catch (Throwable error) { Log.w(TAG, "Gesture reveal hook unavailable", error); }
    }

    private void render(PillVisual visual) {
        float dark = Math.max(0f, Math.min(1f, visual.dark));
        int color = (Integer) contrastEvaluator.evaluate(dark, LIGHT, DARK);
        if (visual.color != color) {
            visual.primary.setColor(color);
            visual.color = color;
            visual.opacity = -1;
        }
        int alpha = Math.round(255 * visibility);
        if (visual.opacity != alpha || visual.primary.getAlpha() != alpha) {
            visual.primary.setAlpha(alpha);
            visual.opacity = alpha;
        }
        if (visual.secondary.getAlpha() != 0) visual.secondary.setAlpha(0);
    }

    private void fadeTo(float target, long duration) {
        if (fade != null && fade.isRunning()) {
            if (Math.abs(fadeTarget - target) < 0.001f) return;
            fade.cancel();
        }
        if (Math.abs(visibility - target) < 0.001f) return;
        fadeTarget = target;
        fade = ValueAnimator.ofFloat(visibility, target);
        fade.setDuration(duration);
        fade.setInterpolator(new PathInterpolator(0.25f, 0.1f, 0.25f, 1f));
        fade.addUpdateListener(animation -> {
            visibility = (Float) animation.getAnimatedValue();
            for (PillVisual visual : visuals.values()) render(visual);
        });
        fade.start();
    }
    private float fadeTarget = 1f;

    private void ensureTaskListener(View view) {
        if (taskRegistrationAttempted) return;
        taskRegistrationAttempted = true;
        systemContext = view.getContext().getApplicationContext();
        if (systemContext == null) systemContext = view.getContext();
        try {
            Class<?> manager = Class.forName("com.android.systemui.shared.system.TaskStackChangeListeners", false, systemLoader);
            Class<?> listener = Class.forName("com.android.systemui.shared.system.TaskStackChangeListener", false, systemLoader);
            if (!listener.isInterface()) return;
            Object instance = field(manager, "INSTANCE").get(null);
            Object proxy = Proxy.newProxyInstance(systemLoader, new Class<?>[]{listener}, (self, method, args) -> {
                switch (method.getName()) {
                    case "hashCode": return System.identityHashCode(self);
                    case "equals": return args != null && args.length == 1 && self == args[0];
                    case "toString": return "NavBarTaskListener";
                    case "onTaskMovedToFront":
                    case "onTaskStackChanged":
                    case "onTaskFocusChanged":
                        main.removeCallbacks(refreshTask);
                        main.postDelayed(refreshTask, 80);
                        break;
                    default: break;
                }
                return null;
            });
            Method register = manager.getDeclaredMethod("registerTaskStackListener", listener);
            register.setAccessible(true);
            register.invoke(instance, proxy);
            taskListener = proxy;
            // Screen transitions can occur without a task change, so refresh on them too.
            android.content.IntentFilter filter = new android.content.IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            systemContext.registerReceiver(new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    main.removeCallbacks(refreshTask);
                    main.post(refreshTask);
                }
            }, filter, Context.RECEIVER_NOT_EXPORTED);
            main.post(refreshTask);
            Log.i(TAG, "0.6 task visibility listener registered");
        } catch (Throwable error) { Log.w(TAG, "Home fade unavailable; keep native visibility", error); }
    }

    @SuppressWarnings("deprecation")
    private void updateTopTask() {
        try {
            ActivityManager am = systemContext.getSystemService(ActivityManager.class);
            KeyguardManager km = systemContext.getSystemService(KeyguardManager.class);
            if (am == null) return;
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo resolved = systemContext.getPackageManager().resolveActivity(home, 0);
            boolean next = km != null && !km.isKeyguardLocked() && resolved != null
                    && resolved.activityInfo != null && !tasks.isEmpty()
                    && tasks.get(0).topActivity != null
                    && resolved.activityInfo.packageName.equals(tasks.get(0).topActivity.getPackageName());
            if (next == onHome) return;
            onHome = next;
            main.removeCallbacks(endGesture);
            fadeTo(onHome ? 0f : 1f, onHome ? 220 : 160);
            Log.i(TAG, "0.6 home indicator visibility: " + (onHome ? "hidden" : "shown"));
        } catch (Throwable error) {
            onHome = false;
            fadeTo(1f, 160);
            Log.w(TAG, "Task visibility lookup unavailable", error);
        }
    }

    private void report(Throwable error) {
        if (!failureLogged) {
            failureLogged = true;
            Log.w(TAG, "0.6 hook error; native behavior retained where possible", error);
        }
    }
}
