package com.s23hype.navbar;

import android.graphics.Color;
import android.graphics.Point;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

public final class NavModule extends XposedModule {
    private static final String TAG = "S23NavBar";
    private static final String HANDLE = "com.android.systemui.navigationbar.gestural.NavigationHandle";
    private static final String HINT = "com.android.systemui.navigationbar.gestural.GestureHintDrawable";
    private final WeakHashMap<View, Boolean> observed = new WeakHashMap<>();
    private boolean installed;
    private boolean loggedFailure;
    private Field radius, bottom, lightColor, darkColor;
    private Field hintDrawable;
    private boolean loggedApplied;

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!"com.android.systemui".equals(param.getPackageName()) || !param.isFirstPackage() || installed) return;
        try {
            ClassLoader cl = param.getClassLoader();
            Class<?> handle = Class.forName(HANDLE, false, cl);
            if (!FrameLayout.class.isAssignableFrom(handle)) return;
            // SystemUI's Application is not created yet. Never read Samsung static flags here.
            hintDrawable = field(handle, "mHintDrawable");
            radius = field(handle, "mRadius");
            bottom = field(handle, "mBottom");
            lightColor = field(handle, "mLightColor");
            darkColor = field(handle, "mDarkColor");
            Method image = handle.getDeclaredMethod("setImageDrawable", Drawable.class);
            hook(image).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object target = chain.getThisObject();
                    if (target != null && target.getClass() == handle) {
                        View v = (View) target;
                        watch(v);
                        apply(v);
                    }
                } catch (Throwable error) { report(error); }
                return result;
            });
            {
                Method draw = handle.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
                hook(draw).intercept(chain -> {
                    try {
                        Object target = chain.getThisObject();
                        if (target != null && target.getClass() == handle) {
                            View v = (View) target;
                            if (!observed.containsKey(v)) {
                                watch(v);
                                // Apply once; subsequent geometry changes are handled by layout callbacks.
                                apply(v);
                            }
                        }
                    } catch (Throwable error) { report(error); }
                    return chain.proceed();
                });
            }
            installed = true;
            Log.i(TAG, "Phase 1 hook installed; native gesture handling retained");
        } catch (Throwable error) { report(error); }
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private void watch(View v) {
        if (observed.put(v, Boolean.TRUE) != null) return;
        v.addOnLayoutChangeListener((view, l,t,r,b,ol,ot,or,ob) -> {
            if (r-l == or-ol && b-t == ob-ot) return;
            try { apply(view); } catch (Throwable error) { report(error); }
        });
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                try { apply(view); } catch (Throwable error) { report(error); }
            }
            @Override public void onViewDetachedFromWindow(View view) {}
        });
    }

    // iPhone reference: 142.1 x 5 pt, bottom 8 pt, reference screen width 393 pt.
    // Scale to the short physical screen dimension; do not change input insets.
    @SuppressWarnings("deprecation")
    private static int shortSide(View v) {
        Point size = new Point();
        if (v.getDisplay() != null) v.getDisplay().getRealSize(size);
        if (size.x <= 0 || size.y <= 0) {
            android.util.DisplayMetrics dm = v.getResources().getDisplayMetrics();
            size.set(dm.widthPixels, dm.heightPixels);
        }
        return Math.max(1, Math.min(size.x, size.y));
    }
    private static int pillWidth(int size) { return Math.max(1, Math.round(size * 142.1f / 393f)); }
    private static int pillHeight(int size) { return Math.max(2, Math.round(size * 5f / 393f)); }
    private static int pillBottom(int size) { return Math.max(0, Math.round(size * 8f / 393f)); }

    private static void widenIfRoom(View v, int target) {
        if (v.getWidth() <= 0 || v.getWidth() >= target) return;
        if (!(v.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) v.getParent();
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp == null || lp.width <= 0 || lp.width >= target || parent.getWidth() < target) return;
        // Existing view only: no change to input monitor, navigation mode, or window insets.
        lp.width = target;
        v.setLayoutParams(lp);
    }

    private void apply(View v) throws ReflectiveOperationException {
        if (v.getWidth() <= 0 || v.getHeight() <= 0 || !v.isAttachedToWindow()) return;
        Object nativeHint = hintDrawable.get(v);
        if (nativeHint == null) {
            if (radius.getFloat(v) <= 0f) return;
            canvasGeometry(v);
            widenIfRoom(v, pillWidth(shortSide(v)));
            v.invalidate();
            applied("canvas", v, pillWidth(shortSide(v)), pillHeight(shortSide(v)));
            return;
        }
        Drawable bg = v.getBackground();
        if (bg != nativeHint) return;
        if (!(bg instanceof LayerDrawable) || !HINT.equals(bg.getClass().getName())) return;
        LayerDrawable layers = (LayerDrawable) bg;
        if (layers.getNumberOfLayers() != 2) return;
        // The original GestureHintDrawable continues controlling both layer alphas.
        layers.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
        if (v.getWidth() <= 0 || v.getHeight() <= 0) return;
        int size = shortSide(v);
        int desired = pillWidth(size);
        widenIfRoom(v, desired);
        int width = Math.min(desired, v.getWidth());
        int height = Math.min(pillHeight(size), v.getHeight());
        int margin = Math.min(pillBottom(size), Math.max(0, v.getHeight()-height));
        for (int i=0; i<2; i++) {
            Drawable original = layers.getDrawable(i);
            int alpha = original.getAlpha();
            GradientDrawable shape;
            if (original instanceof GradientDrawable) {
                shape = (GradientDrawable) original.mutate();
            } else {
                shape = new GradientDrawable();
                layers.setDrawable(i, shape);
            }
            shape.setColor(i == 0 ? Color.WHITE : Color.BLACK);
            shape.setAlpha(alpha);
            shape.setCornerRadius(height / 2f);
            shape.setSize(width, height);
            layers.setLayerGravity(i, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            layers.setLayerInset(i, 0, 0, 0, margin);
            layers.setLayerWidth(i, width);
            layers.setLayerHeight(i, height);
        }
        layers.invalidateSelf();
        v.invalidate();
        applied("Samsung drawable", v, width, height);
    }

    private void canvasGeometry(View v) throws ReflectiveOperationException {
        int size = shortSide(v);
        int height = Math.min(pillHeight(size), Math.max(2, v.getHeight()));
        radius.setFloat(v, height / 2f);
        bottom.setFloat(v, Math.min(pillBottom(size), Math.max(0, v.getHeight()-height)));
        lightColor.setInt(v, Color.WHITE);
        darkColor.setInt(v, Color.BLACK);
    }

    private void applied(String mode, View v, int width, int height) {
        if (loggedApplied) return;
        loggedApplied = true;
        Log.i(TAG, "Phase 1 styled " + mode + ": " + width + "x" + height
                + ", view=" + v.getWidth() + "x" + v.getHeight());
    }

    private void report(Throwable error) {
        if (loggedFailure) return;
        loggedFailure = true;
        Log.w(TAG, "Unsupported renderer or hook; original SystemUI behavior retained where possible", error);
    }
}
