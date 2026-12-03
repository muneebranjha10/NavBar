package com.s23hype.navbar;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;

final class PillPainter {
    private static final int[] RAINBOW={0xffff3050,0xffffc233,0xff5cfa72,0xff00d8ff,0xff4355ff,0xffdd44fa,0xffff3050};
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix=new Matrix();
    private final float[] hsv={0,0.85f,1f};
    private LinearGradient wave;
    private float waveWidth=-1;
    private LinearGradient fade;
    private float fadeWidth=-1;
    private int fadeA,fadeB;
    static int mix(int a,int b,float f) {
        float t=Math.max(0f,Math.min(1f,f));
        return Color.rgb(Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),
            Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),
            Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));
    }
    private static float phase(int hundredths) {
        long period=Math.max(100L,hundredths*10L);
        return (SystemClock.uptimeMillis()%period)/(float)period;
    }
    int adaptive(PillConfig c,float dark) {
        switch(c.range("contrast",0,2)) {
            case 1:return 0xfff2f2f2;
            case 2:return 0xff252525;
            default:return mix(0xffefefef,0xff303030,dark);
        }
    }
    void draw(Canvas canvas,RectF r,PillConfig c,float dark,int nativeAlpha) {
        if(r.width()<=0||r.height()<=0||nativeAlpha<=0) return;
        int style=c.style();
        int alpha=Math.round(nativeAlpha*c.range("opacity",0,100)/100f);
        int a=c.get("color1")|0xff000000,b=c.get("color2")|0xff000000;
        paint.setShader(null);
        paint.setColor(adaptive(c,dark));
        switch(style) {
            case 1: {
                if(wave==null||waveWidth!=r.width()) {
                    waveWidth=r.width();
                    wave=new LinearGradient(0,0,waveWidth,0,RAINBOW,null,Shader.TileMode.REPEAT);
                }
                float t=phase(c.range("wave",10,500));
                matrix.setTranslate(r.left+(c.get("direction")==0?t:-t)*waveWidth,r.top);
                wave.setLocalMatrix(matrix);
                paint.setColor(Color.WHITE);paint.setShader(wave);
                break;
            }
            case 2:
                hsv[0]=phase(c.range("spectrum",10,500))*360f;
                paint.setColor(Color.HSVToColor(hsv));break;
            case 3: {
                if(fade==null||fadeWidth!=r.width()||fadeA!=a||fadeB!=b){
                    fadeWidth=r.width();fadeA=a;fadeB=b;
                    fade=new LinearGradient(0,0,fadeWidth,0,a,b,Shader.TileMode.MIRROR);
                }
                float t=phase(c.range("fade",20,2000))*2f;
                matrix.setTranslate(r.left+t*fadeWidth,r.top);fade.setLocalMatrix(matrix);
                paint.setColor(Color.WHITE);paint.setShader(fade);
                break;
            }
            case 4:
                paint.setColor(a);
                alpha=Math.round(alpha*(0.18f+0.82f*(1f-(float)Math.cos(phase(c.range("breathing",20,1000))*2*Math.PI))/2f));break;
            case 5:paint.setColor(a);break;
            default:break;
        }
        paint.setAlpha(alpha);
        float radius=r.height()/2f;
        canvas.drawRoundRect(r,radius,radius,paint);
        paint.setShader(null);
    }
}
