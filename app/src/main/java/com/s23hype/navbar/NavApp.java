package com.s23hype.navbar;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.UserManager;
import android.util.Log;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Uses the framework's private preference channel rather than depending on app-provider visibility. */
public final class NavApp extends Application implements XposedServiceHelper.OnServiceListener {
    static final String GROUP="navbar_appearance_v1", READY="_ready";
    private volatile XposedService service;
    private volatile boolean synced;
    private Handler worker;
    private final Runnable sync=this::publish;
    @Override public void onCreate(){
        super.onCreate();
        HandlerThread thread=new HandlerThread("NavBarPreferences");
        thread.start();worker=new Handler(thread.getLooper());
        try{XposedServiceHelper.registerListener(this);}
        catch(Throwable e){Log.w("S23NavBar","Framework service unavailable",e);}
    }
    @Override public void onServiceBind(XposedService next){
        service=next;synced=false;queueSync();
    }
    @Override public void onServiceDied(XposedService dead){
        if(service==dead){service=null;synced=false;}
    }
    void queueSync(){
        if(worker==null)return;
        worker.removeCallbacks(sync);worker.postDelayed(sync,40);
    }
    private void publish(){
        XposedService current=service;
        if(current==null)return;
        try{
            UserManager user=getSystemService(UserManager.class);
            if(user!=null&&!user.isUserUnlocked())return;
            Bundle snapshot=PillConfig.read(this);
            SharedPreferences.Editor editor=current.getRemotePreferences(GROUP).edit();
            for(String key:PillConfig.KEYS)editor.putInt(key,snapshot.getInt(key));
            editor.putInt(READY,1);
            synced=editor.commit();
            if(!synced)Log.w("S23NavBar","Remote preference commit not acknowledged");
        }catch(Throwable e){synced=false;Log.w("S23NavBar","Remote preference sync failed",e);}
    }
    String status(){
        if(service==null)return "LSPosed service not connected — check module activation and System UI scope.";
        if(!synced)return "LSPosed connected — settings synchronization pending.";
        return "LSPosed connected • settings synchronized. Restart once after installing; this does not verify the System UI hook.";
    }
}
