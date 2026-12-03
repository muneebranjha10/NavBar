package com.s23hype.navbar;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.animation.ArgbEvaluator;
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
    private static final int LIGHT = 0xffdedede, DARK = 0xff383838;
    private static final String PREFIX = "com.android.systemui.navigationbar.gestural.";
    private static final String HOME = PREFIX + "NavigationHandle";
    private static final String HINT = PREFIX + "NavigationHintHandle";
    private static final String DRAWABLE = PREFIX + "GestureHintDrawable";
    private final WeakHashMap<View, State> states = new WeakHashMap<>();
    private boolean installed;
    private Field radius, bottom, paint, lightColor, darkColor;
    private boolean failureLogged;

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
        // Each renderer is independent. No Samsung static flags or application access here.
        try {
            Class<?> type = Class.forName(HOME, false, cl);
            Method setter = type.getDeclaredMethod("setImageDrawable", Drawable.class);
            hook(setter).intercept(chain -> {
                Object result = chain.proceed();
                try { register((View) chain.getThisObject()); } catch (Throwable e) { report(e); }
                return result;
            });
            Log.i(TAG, "0.5 installed NavigationHandle.setImageDrawable");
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
            Log.i(TAG, "0.5 installed NavigationHintHandle.setCurrentRotation");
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
        int target = Math.round(screen * (landscape ? 160f : 142.1f) / 393f);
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
            Log.i(TAG, "0.5 APPLIED " + v.getClass().getSimpleName() + " " + w + "x" + h
                    + " bottom=" + m + " targetWidth=" + target + " landscape=" + landscape + " centerOffset=" + offset);
        }
    }

    private static void style(LayerDrawable layers, int w, int h, int m, int offset) {
        if (layers.getNumberOfLayers() != 2) return;
        layers.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
        for (int i=0; i<2; i++) {
            Drawable original = layers.getDrawable(i);
            if (original == null) return;
            int alpha = original.getAlpha();
            GradientDrawable pill = new GradientDrawable();
            pill.setColor(i == 0 ? LIGHT : DARK);
            pill.setCornerRadius(h / 2f);
            pill.setSize(w, h);
            pill.setAlpha(alpha);
            layers.setDrawable(i, pill);
            layers.setLayerGravity(i, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            layers.setLayerInset(i, Math.max(0, 2*offset), 0, Math.max(0, -2*offset), m);
            layers.setLayerWidth(i, w);
            layers.setLayerHeight(i, h);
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

    private void report(Throwable error) {
        if (!failureLogged) {
            failureLogged = true;
            Log.w(TAG, "0.5 hook error; native behavior retained where possible", error);
        }
    }
}
