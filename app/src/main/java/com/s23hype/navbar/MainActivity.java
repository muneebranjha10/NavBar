package com.s23hype.navbar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int BG=0xff090909, CARD=0xff19191c, TEXT=0xffeeeeef, MUTED=0xff93939c, ACCENT=0xff89aaff;
    private LinearLayout root,section;
    private Preview preview;
    private PillConfig config;
    private TextView serviceStatus;
    private final android.os.Handler statusHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable statusTick=new Runnable(){public void run(){if(serviceStatus!=null)serviceStatus.setText(((NavApp)getApplication()).status());statusHandler.postDelayed(this,1000);}};
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        config=new PillConfig(PillConfig.read(this));
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(BG);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18),dp(18),dp(18),dp(30));scroll.addView(root);
        root.addView(label("NavBar",32,TEXT));
        root.addView(label("iOS home indicator • Live customization",14,MUTED));
        preview=new Preview();
        LinearLayout.LayoutParams pv=new LinearLayout.LayoutParams(-1,dp(116));pv.topMargin=dp(18);
        root.addView(preview,pv);
        group("MODULE CONNECTION");
        serviceStatus=label(((NavApp)getApplication()).status(),13,MUTED);
        serviceStatus.setPadding(0,dp(10),0,dp(10));section.addView(serviceStatus);
        group("APPEARANCE");
        select("Style","material",PillConfig.STYLES);
        select("iOS bar color","contrast",new String[]{"Adaptive","Light / White","Dark / Black"});
        slider("Opacity","opacity",0,100,"%");
        toggle("Hide on home screen","hideHome");
        group("FADE");
        color("Fade color 1","color1");
        color("Fade color 2","color2");
        slider("Fade animation interval","fade",20,2000,"s");
        group("GLASS");
        slider("Blur radius","blur",0,30,"px");
        slider("Refraction strength","refraction",0,100,"%");
        slider("Edge highlight","rim",0,100,"%");
        slider("Backdrop frame cap","glassFps",15,60,"FPS");
        section.addView(label("Glass samples the area behind the indicator while unlocked. Unsupported or protected content uses the normal iOS bar. The preview uses a synthetic background for glass.",12,MUTED));
        group("DIMENSIONS");
        slider("Portrait width","portrait",20,65,"%");
        slider("Landscape width","landscape",25,80,"%");
        slider("Thickness","thickness",70,220,"");
        slider("Bottom spacing","bottom",2,14,"pt");
        group("MODULE");
        TextView help=label("Activate NavBar in LSPosed with System UI scope, then restart once. Keep NavBar enabled and System UI selected after an APK update. Live settings use LSPosed remote preferences, with a read-only settings provider fallback. No restart is intended for later changes.\n\nDisable this module in LSPosed if SystemUI becomes unstable.",13,MUTED);
        section.addView(help);
        Button reset=new Button(this);reset.setText("Restore iOS defaults");reset.setAllCaps(false);
        reset.setOnClickListener(v->{PillConfig.reset(this);recreate();});section.addView(reset);
        TextView credit=label("s23_hype  •  Phase 1",12,MUTED);credit.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(22);root.addView(credit,cp);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        setContentView(scroll);
        scroll.requestApplyInsets();
    }
    @Override protected void onResume(){super.onResume();((NavApp)getApplication()).queueSync();statusHandler.removeCallbacks(statusTick);statusHandler.post(statusTick);}
    @Override protected void onPause(){statusHandler.removeCallbacks(statusTick);super.onPause();}
    private TextView label(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;
    }
    private GradientDrawable surface(int color,float radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private void group(String name){
        TextView h=label(name,11,MUTED);h.setPadding(dp(12),dp(22),0,dp(8));root.addView(h);
        section=new LinearLayout(this);section.setOrientation(LinearLayout.VERTICAL);section.setPadding(dp(14),dp(5),dp(14),dp(5));
        section.setBackground(surface(CARD,18));root.addView(section,new LinearLayout.LayoutParams(-1,-2));
    }
    private void line(){
        View v=new View(this);v.setBackgroundColor(0xff2b2b30);section.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));
    }
    private void changed(String key,int value){
        if(config.get(key)==value)return;
        PillConfig.save(this,key,value);config=new PillConfig(PillConfig.read(this));preview.invalidate();
    }
    private void toggle(String title,String key){
        Switch sw=new Switch(this);sw.setText(title);sw.setTextColor(TEXT);sw.setTextSize(16);
        sw.setMinHeight(dp(53));sw.setChecked(config.get(key)!=0);
        sw.setOnCheckedChangeListener((b,c)->changed(key,c?1:0));section.addView(sw);line();
    }
    private void select(String title,String key,String[] choices){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(52));
        row.addView(label(title,16,TEXT),new LinearLayout.LayoutParams(0,-2,1));
        Spinner sp=new Spinner(this,Spinner.MODE_DIALOG);
        ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,choices);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);sp.setAdapter(a);
        sp.setSelection(config.range(key,0,choices.length-1));sp.setContentDescription(title);
        sp.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> parent,View view,int pos,long id){changed(key,pos);}
            @Override public void onNothingSelected(AdapterView<?> p){}
        });
        row.addView(sp,new LinearLayout.LayoutParams(dp(154),-2));section.addView(row);line();
    }
    private String value(int n,String unit){
        return "s".equals(unit)?String.format(Locale.US,"%.2f s",n/100f):"".equals(unit)?String.format(Locale.US,"%.2f%% of screen",n/100f):n+" "+unit;
    }
    private void slider(String title,String key,int min,int max,String unit){
        LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);col.setPadding(0,dp(12),0,dp(6));
        LinearLayout header=new LinearLayout(this);header.addView(label(title,15,TEXT),new LinearLayout.LayoutParams(0,-2,1));
        TextView val=label(value(config.range(key,min,max),unit),13,ACCENT);header.addView(val);col.addView(header);
        SeekBar seek=new SeekBar(this);seek.setMax(max-min);seek.setProgress(config.range(key,min,max)-min);
        seek.setProgressTintList(ColorStateList.valueOf(ACCENT));seek.setThumbTintList(ColorStateList.valueOf(ACCENT));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int p,boolean fromUser){val.setText(value(p+min,unit));if(fromUser)changed(key,p+min);}
            @Override public void onStartTrackingTouch(SeekBar b){}
            @Override public void onStopTrackingTouch(SeekBar b){}
        });
        col.addView(seek);section.addView(col);line();
    }
    private void color(String title,String key){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(52));
        row.addView(label(title,16,TEXT),new LinearLayout.LayoutParams(0,-2,1));
        View swatch=new View(this);swatch.setBackground(surface(config.get(key),99));
        row.addView(swatch,new LinearLayout.LayoutParams(dp(27),dp(27)));
        row.setOnClickListener(v->{
            EditText edit=new EditText(this);edit.setSingleLine(true);edit.setInputType(InputType.TYPE_CLASS_TEXT);
            edit.setText(String.format(Locale.US,"#%06X",config.get(key)&0xffffff));
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setMessage("Enter a custom HEX color, e.g. #00CCFF")
                .setView(edit).setNegativeButton("Cancel",null).setPositiveButton("Apply",null).create();
            dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                try {
                    String str=edit.getText().toString().trim();if(!str.startsWith("#"))str="#"+str;
                    int c=Color.parseColor(str)|0xff000000;changed(key,c);swatch.setBackground(surface(c,99));dialog.dismiss();
                } catch(IllegalArgumentException e){edit.setError("Use a valid HEX color");}
            }));dialog.show();
        });
        section.addView(row);line();
    }
    private final class Preview extends View{
        final PillPainter painter=new PillPainter();final RectF r=new RectF();
        final GlassPainter glass=new GlassPainter();
        NavBackdrop.Frame sample;
        final android.graphics.Paint text=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        Preview(){super(MainActivity.this);setBackground(surface(CARD,22));}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            text.setColor(MUTED);text.setTextSize(dp(12));text.setTextAlign(android.graphics.Paint.Align.CENTER);
            c.drawText("LIVE PREVIEW",getWidth()/2f,dp(22),text);
            float w=getWidth()*config.range("portrait",20,65)/100f,h=getWidth()*config.range("thickness",70,220)/10000f;
            r.set((getWidth()-w)/2f,getHeight()-dp(18)-h,(getWidth()+w)/2f,getHeight()-dp(18));
            if(config.glass()&&getWidth()>0&&getHeight()>0){
                if(sample==null||sample.crop.width()!=getWidth()||sample.crop.height()!=getHeight()){
                    android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(getWidth(),getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
                    Canvas bg=new Canvas(b);android.graphics.Paint p=new android.graphics.Paint();
                    p.setShader(new android.graphics.LinearGradient(0,0,getWidth(),getHeight(),new int[]{0xff263879,0xffbd5989,0xffdd9a48,0xff2b8090},null,android.graphics.Shader.TileMode.CLAMP));
                    bg.drawPaint(p);p.setShader(null);p.setColor(0xff8ac4de);bg.drawCircle(getWidth()*0.42f,getHeight()*0.87f,dp(14),p);
                    sample=new NavBackdrop.Frame(b,new android.graphics.Rect(0,0,getWidth(),getHeight()),0);
                }
                c.drawBitmap(sample.bitmap,0,0,null);
                if(!glass.draw(c,r,config,0,255,null,sample))painter.draw(c,r,config,0,255);
            }else {glass.clear();painter.draw(c,r,config,0,255);}
            if(config.animated()&&isShown())postInvalidateOnAnimation();
        }
    }
}
