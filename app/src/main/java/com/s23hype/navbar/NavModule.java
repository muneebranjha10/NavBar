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
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Bundle;
import android.os.SystemClock;
import android.database.ContentObserver;
import android.graphics.RectF;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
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
    private static final int LIGHT = 0xffffffff, DARK = 0xff111111;
    private static final String PREFIX = "com.android.systemui.navigationbar.gestural.";
    private static final String HOME = PREFIX + "NavigationHandle";
    private static final String HINT = PREFIX + "NavigationHintHandle";
    private static final String DRAWABLE = PREFIX + "GestureHintDrawable";
    private final WeakHashMap<View, State> states = new WeakHashMap<>();
    private boolean installed;
    private Field radius, paint, canvasDark;
    private boolean canvasHookReady;
    private boolean failureLogged;
    private PillConfig config = new PillConfig(null);
    private final NavBackdrop backdrop = new NavBackdrop();
    private boolean configStarted;
    private SharedPreferences remote;
    private final SharedPreferences.OnSharedPreferenceChangeListener remoteListener=(prefs,key)->queueConfigRead();
    private int configRetries;
    private String settingsSource="";
    private Handler configWorker;
    private Context configContext;
    private final Runnable readConfig = () -> readLiveConfig();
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
    private final Runnable endGesture = () -> { if (onHome && config.hideHome()) fadeTo(0f, 220); };

    private final class PillVisual {
        final ChromaDrawable primary;
        final GradientDrawable secondary;
        float dark;
        int color = Integer.MIN_VALUE;
        int opacity = -1;
        PillVisual(ChromaDrawable primary, GradientDrawable secondary, float dark) {
            this.primary = primary; this.secondary = secondary; this.dark = dark;
        }
    }

    private final class State {
        Drawable background;
        Drawable effect;
        int w, h, margin, offset, originalWidth = Integer.MIN_VALUE;
        boolean landscape;
        boolean logged, pending;
        RootPill overlay;
        final PillPainter canvasPainter = new PillPainter();
        final GlassPainter canvasGlass = new GlassPainter();
        final RectF canvasRect = new RectF();
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!"com.android.systemui".equals(param.getPackageName()) || !param.isFirstPackage() || installed) return;
        installed = true;
        Log.i(TAG,"0.9.3 SystemUI module loaded pid="+android.os.Process.myPid());
        ClassLoader cl = param.getClassLoader();
        systemLoader = cl;
        main = new Handler(Looper.getMainLooper());
        installVisualHooks(cl);
        // Each renderer is independent. No Samsung static flags or application access here.
        try {
            Class<?> type = Class.forName(HOME, false, cl);
            try {
            Method setter = type.getDeclaredMethod("setImageDrawable", Drawable.class);
            hook(setter).intercept(chain -> {
                Object result = chain.proceed();
                try { register((View) chain.getThisObject()); } catch (Throwable e) { report(e); }
                return result;
            });
            Log.i(TAG, "0.9.3 installed NavigationHandle.setImageDrawable");
            } catch (Throwable e) { Log.i(TAG, "Image setter unavailable; using independent canvas/layout discovery"); }
            try {
                radius = optionalField(type, "mRadius");
                paint = optionalField(type, "mPaint");
                canvasDark = optionalField(type, "mDarkIntensity");
                if (paint == null) throw new NoSuchFieldException("mPaint");
                hook(type.getDeclaredMethod("onDraw", Canvas.class)).intercept(chain -> {
                    try {
                        View v = (View) chain.getThisObject();
                        if (v != null && (radius == null || radius.getFloat(v) > 0) && !(v.getBackground() instanceof LayerDrawable)) {
                            State st = states.get(v);
                            if (st == null) register(v);
                            else if (st.overlay != null && st.overlay.canRender()) { return null; }
                            else if (st.w > 0 && st.h > 0 && v.isAttachedToWindow()
                                    && v.getWidth() >= v.getHeight()) {
                                Canvas c = (Canvas) chain.getArg(0);
                                android.graphics.Paint nativePaint = (android.graphics.Paint) paint.get(v);
                                float dark = nativeDark(v);
                                int alpha = nativePaint == null ? 255 : nativePaint.getAlpha();
                                float w = Math.min(v.getWidth(),st.w);
                                float h = Math.min(v.getHeight(),st.h);
                                float y = v.getHeight()-Math.min(st.margin,Math.max(0,v.getHeight()-h));
                                st.canvasRect.set((v.getWidth()-w)/2f,y-h,(v.getWidth()+w)/2f,y);
                                drawMaterial(c,st.canvasRect,st.canvasPainter,st.canvasGlass,v,dark,Math.round(alpha*visibility));
                                if((config.animated() || config.glass()) && visibility>0 && config.get("opacity")>0 && v.isShown()) {
                                    if(config.glass()) v.postInvalidateDelayed(1000/config.range("glassFps",15,60));
                                    else v.postInvalidateOnAnimation();
                                }
                                return null;
                            }
                        }
                    } catch (Throwable e) { report(e); }
                    return chain.proceed();
                });
                canvasHookReady = true;
                Log.i(TAG, "0.9.3 independent canvas renderer installed");
            } catch (Throwable e) { Log.w(TAG,"Canvas renderer unavailable",e); }
        } catch (Throwable e) { Log.w(TAG,"NavigationHandle unavailable",e); }
        try {
            Class<?> type = Class.forName(HINT, false, cl);
            Method rotation = type.getDeclaredMethod("setCurrentRotation", int.class, boolean.class);
            hook(rotation).intercept(chain -> {
                Object result = chain.proceed();
                try { register((View) chain.getThisObject()); } catch (Throwable e) { report(e); }
                return result;
            });
            Log.i(TAG, "0.9.3 installed NavigationHintHandle.setCurrentRotation");
        } catch (Throwable e) { report(e); }
        // The Samsung nav view may re-inflate the active handle on rotation.
        // Discover only its visible/current children after native layout completes.
        for(String name : new String[]{
            "com.android.systemui.navigationbar.views.SamsungNavigationBarView",
            "com.android.systemui.navigationbar.SamsungNavigationBarView",
            "com.android.systemui.navigationbar.views.NavigationBarView",
            "com.android.systemui.navigationbar.NavigationBarView"}) {
            try {
                Class<?> bar=Class.forName(name,false,cl);
                try {
                    hook(bar.getDeclaredMethod("onLayout",boolean.class,int.class,int.class,int.class,int.class)).intercept(chain -> {
                        Object result=chain.proceed();
                        try { scanHandles((View)chain.getThisObject()); } catch(Throwable e){report(e);}
                        return result;
                    });
                    Log.i(TAG,"Layout discovery: "+name);
                } catch(NoSuchMethodException ignored){}
                try {
                    hook(bar.getDeclaredMethod("reorient")).intercept(chain -> {
                        Object result=chain.proceed();
                        try {
                            View v=(View)chain.getThisObject();
                            scanHandles(v);
                            v.post(()->{try{scanHandles(v);}catch(Throwable e){report(e);}});
                        } catch(Throwable e){report(e);}
                        return result;
                    });
                } catch(NoSuchMethodException ignored){}
                try {
                    hook(bar.getDeclaredMethod("onFinishInflate")).intercept(chain -> {
                        Object result=chain.proceed();
                        try { View v=(View)chain.getThisObject(); v.post(()->{try{scanHandles(v);}catch(Throwable e){report(e);}}); }catch(Throwable e){report(e);}
                        return result;
                    });
                } catch(NoSuchMethodException ignored){}
            } catch(ClassNotFoundException ignored){} catch(Throwable e){Log.w(TAG,"Discovery hook unavailable: "+name,e);}
        }
    }
    private static Field optionalField(Class<?> owner,String name) {
        for(Class<?> c=owner;c!=null;c=c.getSuperclass()) {
            try{return field(c,name);}catch(ReflectiveOperationException ignored){}
        }
        return null;
    }
    private float nativeDark(View v) throws ReflectiveOperationException {
        if(canvasDark!=null) return Math.max(0f,Math.min(1f,canvasDark.getFloat(v)));
        android.graphics.Paint p=paint==null?null:(android.graphics.Paint)paint.get(v);
        if(p==null)return 0f;
        int c=p.getColor();
        float luminance=(0.2126f*Color.red(c)+0.7152f*Color.green(c)+0.0722f*Color.blue(c))/255f;
        return Math.max(0f,Math.min(1f,1f-luminance));
    }
    private void scanHandles(View v){
        if(v==null||v.getVisibility()!=View.VISIBLE)return;
        if(center(v)){
            State st=states.get(v);
            if(st==null)register(v);
            else schedule(v,st);
            return;
        }
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)scanHandles(g.getChildAt(i));
        }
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
                public void onViewDetachedFromWindow(View view) { removeOverlay(saved); }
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
        if (v.getHeight() > v.getWidth()) { removeOverlay(s); return; }
        ensureLiveConfig(v);
        int screen = displayWidth(v);
        // Portrait reference footage: about 35% of the visible iPhone width.
        int target = Math.round(screen * (landscape ? config.range("landscape",25,80) : config.range("portrait",20,65)) / 100f);
        int thickness = Math.max(2, Math.round(screen * config.range("thickness",70,220) / 10000f));
        int margin = Math.max(0, Math.round(screen * (landscape ? Math.max(2,config.range("bottom",2,14)-3) : config.range("bottom",2,14)) / 393f));
        Drawable bg = v.getBackground();
        boolean layered = bg instanceof LayerDrawable && DRAWABLE.equals(bg.getClass().getName()) && ((LayerDrawable)bg).getNumberOfLayers()==2;
        boolean canvas = canvasHookReady && HOME.equals(v.getClass().getName()) && !(bg instanceof LayerDrawable) && (radius==null || radius.getFloat(v)>0);
        if (!layered && !canvas) { removeOverlay(s); return; }
        boolean rootReady = landscape && ((layered && contrastHookReady) || (!layered && canvas)) && prepareOverlay(v,s,target,thickness,margin);
        if(rootReady) s.overlay.canvasState=layered?null:s;
        if (!rootReady) removeOverlay(s);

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
            int desired = rootReady ? (s.originalWidth == Integer.MIN_VALUE ? lp.width : s.originalWidth) : Math.min(parent.getWidth(), target);
            // Root drawing handles centering in landscape; avoid width/offset feedback loops.
            if ((rootReady || desired >= target) && desired > 0 && lp.width != desired) {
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
        if (s.background == bg && s.effect == effect && s.w == w && s.h == h && s.margin == m && s.offset == offset && s.landscape == landscape) {
            if (s.overlay != null) s.overlay.invalidateSelf();
            return;
        }
        if (contrastHookReady || canvas) ensureTaskListener(v);
        if (layered) {
            style((LayerDrawable) bg, w, h, m, offset, s.overlay, true, v);
            // Keep Samsung's animated visual-indicator child, including native scale/alpha.
            if (effect instanceof LayerDrawable && DRAWABLE.equals(effect.getClass().getName())) {
                style((LayerDrawable) effect, w, h, m, offset, s.overlay, false, ((ViewGroup)v).getChildAt(0));
            }
        }
        // The canvas renderer owns appearance only; never mutate native paint or radius.
        boolean orientationChanged = s.landscape != landscape;
        s.background = bg; s.effect = effect; s.w = w; s.h = h; s.margin = m; s.offset = offset; s.landscape = landscape;
        v.invalidate();
        if (!s.logged || orientationChanged) {
            s.logged = true;
            Log.i(TAG, "0.9.3 APPLIED " + v.getClass().getSimpleName() + " " + w + "x" + h
                    + " bottom=" + m + " targetWidth=" + target + " landscape=" + landscape + " centerOffset=" + offset);
        }
    }

    private void style(LayerDrawable layers, int w, int h, int m, int offset, RootPill overlay, boolean mainLayer, View owner) {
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
            GradientDrawable pill = i == 0 && contrastHookReady ? new ChromaDrawable(owner) : new GradientDrawable();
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
        if (contrastHookReady) {
            ChromaDrawable primary = (ChromaDrawable) children[0];
            PillVisual visual = new PillVisual(primary, children[1], dark);
            primary.visual = visual;
            primary.overlay = overlay;
            if (overlay != null && mainLayer) overlay.visual = visual;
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
                        Object intensity=chain.getArg(0);
                        visual.dark=intensity instanceof Number?Math.max(0f,Math.min(1f,((Number)intensity).floatValue())):visual.secondary.getAlpha()/255f;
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
                    if (onHome && config.hideHome()) {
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
        int alpha = Math.round(255 * visibility);
        if (visual.opacity != alpha || visual.primary.getAlpha() != alpha) {
            visual.primary.setAlpha(alpha);
            visual.opacity = alpha;
        }
        if (visual.secondary.getAlpha() != 0) visual.secondary.setAlpha(0);
        visual.primary.invalidateSelf();
        if (visual.primary.overlay != null) visual.primary.overlay.invalidateSelf();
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
            if(visibility<=0f&&config.glass())backdrop.clear();
            for (PillVisual visual : visuals.values()) render(visual);
            for(View v:states.keySet())if(v!=null && !(v.getBackground() instanceof LayerDrawable)){v.invalidate();State st=states.get(v);if(st!=null&&st.overlay!=null)st.overlay.invalidateSelf();}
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
                    if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction()))backdrop.clear();
                    main.removeCallbacks(refreshTask);
                    main.post(refreshTask);
                }
            }, filter, Context.RECEIVER_NOT_EXPORTED);
            main.post(refreshTask);
            Log.i(TAG, "0.9.3 task visibility listener registered");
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
            fadeTo(onHome && config.hideHome() ? 0f : 1f, onHome ? 220 : 160);
            Log.i(TAG, "0.9.3 home indicator visibility: " + (onHome ? "hidden" : "shown"));
        } catch (Throwable error) {
            onHome = false;
            fadeTo(1f, 160);
            Log.w(TAG, "Task visibility lookup unavailable", error);
        }
    }

    // The provider contains only appearance preferences. Binder queries are off the
    // SystemUI main thread, and external callers cannot mutate configuration.
    private void ensureLiveConfig(View view) {
        if (configStarted) return;
        configStarted = true;
        configContext = view.getContext().getApplicationContext();
        if (configContext == null) configContext = view.getContext();
        try {
            HandlerThread thread = new HandlerThread("NavBarConfig");
            thread.start();
            configWorker = new Handler(thread.getLooper());
            try {
                configContext.getContentResolver().registerContentObserver(PillConfig.URI,true,
                    new ContentObserver(main) {
                        @Override public void onChange(boolean selfChange) { queueConfigRead(); }
                    });
            } catch (Throwable e) { Log.w(TAG,"Optional provider observer unavailable",e); }
            configWorker.post(readConfig);
            Log.i(TAG,"Live settings observer registered");
        } catch (Throwable e) { Log.w(TAG,"Live settings unavailable; using defaults",e); }
    }
    private void queueConfigRead() {
        Handler handler=configWorker;
        if(handler==null)return;
        handler.removeCallbacks(readConfig);
        handler.postDelayed(readConfig,30);
    }
    private void readLiveConfig() {
        try {
            Bundle data=null;
            String source="remote";
            try {
                if(remote==null){
                    remote=getRemotePreferences(PillConfig.REMOTE_GROUP);
                    remote.registerOnSharedPreferenceChangeListener(remoteListener);
                }
                if(remote.getInt(PillConfig.REMOTE_READY,0)==1){
                    java.util.Map<String,?> snapshot=remote.getAll();
                    data=new Bundle();
                    for(String key:PillConfig.KEYS){
                        Object value=snapshot.get(key);
                        if(value instanceof Integer)data.putInt(key,(Integer)value);
                    }
                }
            }catch(Throwable e){
                remote=null;
                if(configRetries==0)Log.w(TAG,"Remote preferences not ready",e);
            }
            if(data==null){
                source="provider";
                try{data=configContext.getContentResolver().call(PillConfig.URI,"read",null,null);}
                catch(Throwable e){if(configRetries==0)Log.w(TAG,"Appearance provider unavailable",e);}
            }
            if(data==null){
                if(configRetries++<8)configWorker.postDelayed(readConfig,1500);
                return;
            }
            if(!source.equals(settingsSource)){settingsSource=source;Log.i(TAG,"0.9.3 settings connected: "+source);}
            configRetries=0;
            PillConfig next=new PillConfig(data);
            main.post(() -> {
                try {
                    boolean geometryChanged=config.get("portrait")!=next.get("portrait")
                        ||config.get("landscape")!=next.get("landscape")
                        ||config.get("thickness")!=next.get("thickness")
                        ||config.get("bottom")!=next.get("bottom");
                    if(config.glass()&&(!next.glass()||geometryChanged||next.get("opacity")==0))backdrop.clear();
                    config=next;
                    Log.i(TAG,"0.9.3 settings applied material="+config.style()+" opacity="+config.get("opacity"));
                    if (!config.hideHome()) fadeTo(1f,160);
                    else if (onHome) fadeTo(0f,220);
                    for (View v:new ArrayList<>(states.keySet())) {
                        State st=states.get(v);
                        if (v==null||st==null) continue;
                        if(geometryChanged){st.background=null;st.effect=null;schedule(v,st);}
                        v.invalidate();
                        if(st.overlay!=null)st.overlay.invalidateSelf();
                    }
                    for (PillVisual pv:new ArrayList<>(visuals.values())) render(pv);
                } catch (Throwable e) { report(e); }
            });
        } catch (Throwable e) { Log.w(TAG,"Appearance read failed",e); }
    }

    private void drawMaterial(Canvas c,RectF r,PillPainter normal,GlassPainter glass,View owner,float dark,int alpha){
        if(config.glass() && alpha>0 && config.get("opacity")>0 && owner!=null && owner.getWindowVisibility()==View.VISIBLE){
            NavBackdrop.Frame frame=backdrop.request(owner,r,config);
            if(glass.draw(c,r,config,dark,alpha,owner,frame))return;
            glass.clear();
        }else glass.clear();
        normal.draw(c,r,config,dark,alpha);
    }

    private final class ChromaDrawable extends GradientDrawable {
        final GlassPainter glass=new GlassPainter();
        final WeakReference<View> owner;
        ChromaDrawable(View v){owner=new WeakReference<>(v);}
        final PillPainter painter=new PillPainter();
        final RectF rect=new RectF();
        final Runnable frame=this::invalidateSelf;
        PillVisual visual;
        RootPill overlay;
        @Override public void draw(Canvas canvas) {
            if (overlay!=null && overlay.canRender()) { unscheduleSelf(frame); glass.clear(); return; }
            if (visual==null) { super.draw(canvas);return; }
            rect.set(getBounds());
            drawMaterial(canvas,rect,painter,glass,owner.get(),visual.dark,getAlpha());
            View v=owner.get();
            if((config.animated()||config.glass())&&getAlpha()>0&&config.get("opacity")>0&&isVisible()&&v!=null&&v.isShown()&&v.getWindowVisibility()==View.VISIBLE){
                unscheduleSelf(frame);
                scheduleSelf(frame,SystemClock.uptimeMillis()+(config.glass()?1000/config.range("glassFps",15,60):8));
            }
        }
    }

    // Draw at the physical display center from the existing full-width navigation
    // window. This is a ViewOverlay, NOT a new window and not a touch overlay.
    private final class RootPill extends Drawable {
        final GlassPainter glass=new GlassPainter();
        final WeakReference<View> source,root;
        final PillPainter painter=new PillPainter();
        final RectF rect=new RectF();
        final Runnable frame=this::invalidateSelf;
        PillVisual visual;
        State canvasState;
        boolean active=true;
        RootPill(View source,View root){this.source=new WeakReference<>(source);this.root=new WeakReference<>(root);}
        boolean canRender(){
            View v=source.get(),r=root.get();
            return active&&(visual!=null||canvasState!=null)&&v!=null&&r!=null&&v.isAttachedToWindow()&&v.isShown()
                &&r.isShown()&&v.getWindowVisibility()==View.VISIBLE&&v.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE
                &&!getBounds().isEmpty();
        }
        @Override public void draw(Canvas c){
            if(!canRender()){glass.clear();unscheduleSelf(frame);return;}
            View v=source.get();
            float a=1f;
            for(View child=v;child!=null;){
                a*=child.getAlpha();
                if(child==root.get()||!(child.getParent() instanceof View))break;
                child=(View)child.getParent();
            }
            float dark=0f;
            int nativeAlpha=255;
            if(canvasState!=null) {
                try {
                    dark=nativeDark(v);
                    android.graphics.Paint p=(android.graphics.Paint)paint.get(v);
                    nativeAlpha=Math.round((p==null?255:p.getAlpha())*visibility);
                }catch(Throwable error){report(error);}
            }else if(visual!=null){dark=visual.dark;nativeAlpha=visual.primary.getAlpha();}
            int alpha=Math.round(nativeAlpha*Math.max(0f,Math.min(1f,a)));
            rect.set(getBounds());
            drawMaterial(c,rect,painter,glass,root.get(),dark,alpha);
            if((config.animated()||config.glass())&&alpha>0&&config.get("opacity")>0){
                unscheduleSelf(frame);scheduleSelf(frame,SystemClock.uptimeMillis()+(config.glass()?1000/config.range("glassFps",15,60):8));
            }
        }
        @Override public void setAlpha(int a){}
        @Override public void setColorFilter(ColorFilter f){}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private boolean prepareOverlay(View v,State state,int w,int h,int margin) {
        View root=v.getRootView();
        if(root==null||root==v||root.getWidth()<h||root.getHeight()<h||v.getDisplay()==null)return false;
        Point size=new Point();v.getDisplay().getRealSize(size);
        int[] p=new int[2];root.getLocationOnScreen(p);
        // Only draw within an actual bottom navigation window. Side-only windows
        // must retain the native renderer; never paint over another system window.
        if(Math.abs(p[1]+root.getHeight()-size.y)>Math.max(h*3,margin*2))return false;
        int center=size.x/2-p[0];
        int available=2*Math.min(center,root.getWidth()-center);
        w=Math.min(w,available);
        if(w<h)return false;
        int x=center-w/2;
        int y=Math.max(0,Math.min(root.getHeight()-h, size.y-p[1]-h-margin));
        if(x<0||x+w>root.getWidth()||y<0)return false;
        if(state.overlay==null||state.overlay.root.get()!=root){
            removeOverlay(state);
            state.overlay=new RootPill(v,root);
            root.getOverlay().add(state.overlay);
            state.background=null;
        }
        state.overlay.setBounds(x,y,x+w,y+h);
        state.overlay.invalidateSelf();
        return true;
    }
    private void removeOverlay(State state){
        if(state.overlay==null)return;
        RootPill old=state.overlay;
        old.active=false;
        old.glass.clear();
        old.unscheduleSelf(old.frame);
        View root=old.root.get();
        if(root!=null)root.getOverlay().remove(old);
        state.overlay=null;
        state.background=null;
    }

    private void report(Throwable error) {
        if (!failureLogged) {
            failureLogged = true;
            Log.w(TAG, "0.9.3 hook error; native behavior retained where possible", error);
        }
    }
}
