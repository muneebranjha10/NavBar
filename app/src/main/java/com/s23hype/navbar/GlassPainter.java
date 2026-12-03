package com.s23hype.navbar;
import android.graphics.*;
import android.view.View;

/** Independent capsule-specific refraction, sampled from a cropped live backdrop. */
final class GlassPainter {
    private static final String SOURCE = """
        uniform shader backdrop;
        uniform float2 origin;
        uniform float2 extent;
        uniform float2 sampleOrigin;
        uniform float2 sampleScale;
        uniform float blur;
        uniform float bend;
        uniform float rim;
        uniform float tone;
        half4 at(float2 p) { return backdrop.eval((p-sampleOrigin)*sampleScale); }
        half4 softened(float2 p) {
            half4 c=at(p)*0.24;
            c+=(at(p+float2(blur,0))+at(p-float2(blur,0))+at(p+float2(0,blur))+at(p-float2(0,blur)))*0.12;
            c+=(at(p+float2(blur,blur))+at(p+float2(-blur,blur))+at(p+float2(blur,-blur))+at(p-float2(blur,blur)))*0.07;
            return c;
        }
        half4 main(float2 p) {
            float radius=extent.y*0.5;
            float2 q=p-origin-extent*0.5;
            float2 d=float2(q.x-clamp(q.x,-max(0.0,extent.x*0.5-radius),max(0.0,extent.x*0.5-radius)),q.y);
            float distance=length(d);
            float2 n=d/max(distance,0.01);
            float t=clamp(distance/max(radius,0.01),0.0,1.0);
            float2 shift=-n*bend*t*t;
            half4 c=softened(p+shift);
            if(bend>0.0){
                c.r=softened(p+shift*1.08).r;
                c.b=softened(p+shift*0.92).b;
            }
            half3 tint=half3(mix(0.94,0.09,tone));
            c.rgb=mix(c.rgb,tint,half(0.18));
            float edge=smoothstep(0.70,1.0,t)*rim;
            c.rgb=clamp(c.rgb+half3(edge*(0.10+0.25*max(0.0,-n.y)))-half3(edge*0.16*max(0.0,n.y)),0.0,1.0);
            return half4(c.rgb,1.0);
        }
        """;
    private RuntimeShader shader;
    private Bitmap last;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private boolean failed;
    boolean draw(Canvas c,RectF r,PillConfig cfg,float dark,int alpha,View owner,NavBackdrop.Frame f){
        if(failed||f==null||!c.isHardwareAccelerated()||r.isEmpty()||f.bitmap.isRecycled())return false;
        int[] xy=new int[2];if(owner!=null)owner.getLocationOnScreen(xy);
        try{
            if(shader==null)shader=new RuntimeShader(SOURCE);
            if(last!=f.bitmap){
                shader.setInputShader("backdrop",new BitmapShader(f.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP));
                last=f.bitmap;
            }
            shader.setFloatUniform("origin",r.left,r.top);
            shader.setFloatUniform("extent",r.width(),r.height());
            shader.setFloatUniform("sampleOrigin",f.crop.left-xy[0],f.crop.top-xy[1]);
            shader.setFloatUniform("sampleScale",f.bitmap.getWidth()/(float)f.crop.width(),f.bitmap.getHeight()/(float)f.crop.height());
            boolean glass=cfg.style()==3;
            shader.setFloatUniform("blur",cfg.range("blur",0,30)*(glass?0.42f:0.8f));
            shader.setFloatUniform("bend",glass?r.height()*0.85f*cfg.range("refraction",0,100)/100f:0f);
            shader.setFloatUniform("rim",glass?cfg.range("rim",0,100)/100f:0f);
            shader.setFloatUniform("tone",cfg.get("contrast")==1?0f:cfg.get("contrast")==2?1f:Math.max(0f,Math.min(1f,dark)));
            paint.setShader(shader);paint.setAlpha(Math.round(alpha*cfg.range("opacity",0,100)/100f));
            c.drawRoundRect(r,r.height()/2f,r.height()/2f,paint);
            return true;
        }catch(Throwable e){
            failed=true;android.util.Log.w("S23NavBar","Glass shader unsupported; using iOS fallback",e);return false;
        }
    }
    void clear(){last=null;shader=null;paint.setShader(null);}
}
