package com.s23hype.navbar;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

final class PillConfig {
    static final Uri URI=Uri.parse("content://com.s23hype.navbar.config/appearance");
    static final String[] STYLES={"iOS Adaptive","Wave","Spectrum","Fade","Breathing","Static"};
    static final String[] KEYS={"enabled","style","contrast","opacity","direction","wave","spectrum","fade","breathing","color1","color2","portrait","landscape","thickness","bottom","hideHome"};
    static final int[] DEFAULTS={0,1,0,100,0,50,100,150,250,0xffa000ff,0xff0055ff,35,52,127,8,1};
    final Bundle values;
    PillConfig(Bundle input) {
        values=new Bundle();
        for(int i=0;i<KEYS.length;i++) values.putInt(KEYS[i],input==null?DEFAULTS[i]:input.getInt(KEYS[i],DEFAULTS[i]));
    }
    int get(String key) { return values.getInt(key); }
    int range(String key,int min,int max) { return Math.max(min,Math.min(max,get(key))); }
    int style() { return get("enabled")==0?0:range("style",0,5); }
    boolean animated() { int s=style(); return s>=1&&s<=4; }
    boolean hideHome() { return get("hideHome")!=0; }
    static Bundle read(Context context) {
        SharedPreferences p=context.getSharedPreferences("appearance",Context.MODE_PRIVATE);
        Bundle b=new Bundle();
        for(int i=0;i<KEYS.length;i++) b.putInt(KEYS[i],p.getInt(KEYS[i],DEFAULTS[i]));
        return b;
    }
    static void save(Context context,String key,int value) {
        context.getSharedPreferences("appearance",Context.MODE_PRIVATE).edit().putInt(key,value).apply();
        context.getContentResolver().notifyChange(URI,null);
    }
    static void reset(Context context) {
        context.getSharedPreferences("appearance",Context.MODE_PRIVATE).edit().clear().apply();
        context.getContentResolver().notifyChange(URI,null);
    }
}
