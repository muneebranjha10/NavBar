package com.s23hype.navbar;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.ObjIntConsumer;

/** Cropped, in-memory backdrop for one indicator. Never captures secure layers. */
final class NavBackdrop {
    static final class Frame {
        final Bitmap bitmap;
        final Rect crop;
        final long time;
        Frame(Bitmap b,Rect r,long t){bitmap=b;crop=new Rect(r);time=t;}
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private Handler worker;
    private Frame latest;
    private SurfaceControl lastSurface;
    private long requested,disabledUntil;
    private int token;
    private boolean pending;
    private Object listener;
    private boolean warned;

    void clear(){
        latest=null;lastSurface=null;pending=false;listener=null;token++;
    }
    private static Object invoke(Object target,String name,Class<?>[] types,Object... args)throws Exception{
        Method m=target.getClass().getMethod(name,types);m.setAccessible(true);return m.invoke(target,args);
    }
    private static Object noArgs(Object target,String name)throws Exception{
        return invoke(target,name,new Class<?>[0]);
    }
    private static Class<?> lookup(String prefix,String suffix)throws ClassNotFoundException{
        return Class.forName(prefix+suffix);
    }
    @SuppressWarnings("deprecation")
    Frame request(View owner,RectF local,PillConfig cfg){
        if(owner==null||!owner.isAttachedToWindow()||!owner.isShown()||owner.getDisplay()==null
                ||owner.getDisplay().getDisplayId()!=0||!cfg.glass())return null;
        Context ctx=owner.getContext();
        KeyguardManager kg=ctx.getSystemService(KeyguardManager.class);
        PowerManager power=ctx.getSystemService(PowerManager.class);
        if(kg==null||kg.isKeyguardLocked()||power==null||!power.isInteractive()){
            if(latest!=null||pending)clear();
            return null;
        }
        long now=SystemClock.uptimeMillis();
        if(now<disabledUntil)return null;
        int[] xy=new int[2];owner.getLocationOnScreen(xy);
        Point size=new Point();owner.getDisplay().getRealSize(size);
        int pad=Math.max(24,cfg.range("blur",0,30)*2+16);
        Rect crop=new Rect(Math.max(0,(int)Math.floor(local.left+xy[0])-pad),
            Math.max(0,(int)Math.floor(local.top+xy[1])-pad),
            Math.min(size.x,(int)Math.ceil(local.right+xy[0])+pad),
            Math.min(size.y,(int)Math.ceil(local.bottom+xy[1])+pad));
        if(crop.isEmpty()||crop.width()>1600||crop.height()>240)return null;
        // Do not sample another window or the nav bar itself. Refuse capture if exclusion is unavailable.
        SurfaceControl surface;
        try{
            Object root=noArgs(owner,"getViewRootImpl");
            surface=(SurfaceControl)noArgs(root,"getSurfaceControl");
            if(surface==null||!surface.isValid())return null;
        }catch(Throwable e){fail(e);return null;}
        if(lastSurface!=null&&!lastSurface.equals(surface))clear();
        lastSurface=surface;
        if(pending&&now-requested>750){clear();lastSurface=surface;disabledUntil=now+1000;return null;}
        if(!pending&&now-requested>=1000/cfg.range("glassFps",15,60)){
            if(worker==null){
                HandlerThread t=new HandlerThread("NavBarBackdrop");t.start();worker=new Handler(t.getLooper());
            }
            requested=now;pending=true;
            int id=++token;
            worker.post(()->capture(id,crop,surface));
        }
        Frame f=latest;
        return f!=null&&now-f.time<=250&&f.crop.equals(crop)?f:null;
    }
    private void fail(Throwable e){
        clear();disabledUntil=SystemClock.uptimeMillis()+5000;
        if(!warned){warned=true;Log.w("S23NavBar","Glass backdrop unavailable; using iOS fallback",e);}
    }
    private void capture(int id,Rect crop,SurfaceControl surface){
        try{
            String prefix="android.window.ScreenCapture";
            Class<?> builder;
            try{builder=lookup(prefix,"$CaptureArgs$Builder");}
            catch(ClassNotFoundException e){prefix="android.window.ScreenCaptureInternal";builder=lookup(prefix,"$CaptureArgs$Builder");}
            Constructor<?> ctor=builder.getDeclaredConstructor();ctor.setAccessible(true);
            Object args=ctor.newInstance();
            invoke(args,"setSourceCrop",new Class<?>[]{Rect.class},crop);
            invoke(args,"setFrameScale",new Class<?>[]{float.class},0.5f);
            invoke(args,"setExcludeLayers",new Class<?>[]{SurfaceControl[].class},(Object)new SurfaceControl[]{surface});
            // Default is false; explicitly set it on platforms exposing the setter.
            try{invoke(args,"setCaptureSecureLayers",new Class<?>[]{boolean.class},false);}catch(NoSuchMethodException ignored){}
            try{invoke(args,"setAllowProtected",new Class<?>[]{boolean.class},false);}catch(NoSuchMethodException ignored){}
            Object built=noArgs(args,"build");
            Class<?> lc=lookup(prefix,"$ScreenCaptureListener");
            Constructor<?> listenerCtor=lc.getDeclaredConstructor(ObjIntConsumer.class);listenerCtor.setAccessible(true);
            ObjIntConsumer<Object> callback=(buffer,status)->{
                Bitmap bitmap=null;
                HardwareBuffer hw=null;
                try{
                    if(buffer!=null){
                        hw=(HardwareBuffer)noArgs(buffer,"getHardwareBuffer");
                        boolean secure=false;
                        try{secure=Boolean.TRUE.equals(noArgs(buffer,"containsSecureLayers"));}catch(NoSuchMethodException ignored){}
                        if(status==0&&!secure)bitmap=(Bitmap)noArgs(buffer,"asBitmap");
                    }
                }catch(Throwable ignored){}finally{if(hw!=null)hw.close();}
                Bitmap result=bitmap;
                main.post(()->{
                    if(id!=token)return;
                    pending=false;listener=null;
                    latest=result==null?null:new Frame(result,crop,SystemClock.uptimeMillis());
                    if(result==null)disabledUntil=SystemClock.uptimeMillis()+1000;
                });
            };
            Object localListener=listenerCtor.newInstance(callback);
            main.post(()->{if(id==token&&pending)listener=localListener;});
            Method service=Class.forName("android.view.WindowManagerGlobal").getDeclaredMethod("getWindowManagerService");
            service.setAccessible(true);Object wm=service.invoke(null);
            Method capture=null;
            for(Method m:wm.getClass().getMethods()){
                if(m.getName().equals("captureDisplay")&&m.getParameterCount()==3&&m.getParameterTypes()[0]==int.class
                    &&m.getParameterTypes()[1].isInstance(built)&&m.getParameterTypes()[2].isInstance(localListener)){
                    capture=m;break;
                }
            }
            if(capture==null)throw new NoSuchMethodException("captureDisplay");
            capture.setAccessible(true);capture.invoke(wm,0,built,localListener);
        }catch(Throwable e){main.post(()->{if(id==token)fail(e);});}
    }
}
