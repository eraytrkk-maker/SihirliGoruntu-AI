package com.sihirli.offline;

import android.graphics.*;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Optional, non-generative retouch: all pixels outside the feature masks stay unchanged. */
final class Retouch {
 static final class Output { final Bitmap bitmap; final boolean face, teeth; Output(Bitmap b,boolean f,boolean t){bitmap=b;face=f;teeth=t;} }
 static float clamp(float a,float min,float max){return Math.max(min,Math.min(max,a));}
 static int ch(int c,int s){return (c>>s)&255;}
 static float lum(int c){return .299f*ch(c,16)+.587f*ch(c,8)+.114f*ch(c,0);}
 static int rgb(float r,float g,float b){return 0xff000000|Math.round(clamp(r,0,255))<<16|Math.round(clamp(g,0,255))<<8|Math.round(clamp(b,0,255));}
 static int blend(int a,int b,float t){return rgb(ch(a,16)+(ch(b,16)-ch(a,16))*t,ch(a,8)+(ch(b,8)-ch(a,8))*t,ch(a,0)+(ch(b,0)-ch(a,0))*t);}
 static List<PointF> points(Face f,int type,float scaleX,float scaleY){FaceContour c=f.getContour(type);List<PointF> a=new ArrayList<>();if(c!=null)for(PointF p:c.getPoints())a.add(new PointF(p.x*scaleX,p.y*scaleY));return a;}
 static Path path(List<PointF> p,boolean close){Path q=new Path();if(p.isEmpty())return q;q.moveTo(p.get(0).x,p.get(0).y);for(int i=1;i<p.size();i++)q.lineTo(p.get(i).x,p.get(i).y);if(close)q.close();return q;}
 static void erase(Canvas c,Paint p,List<PointF> pts,float radius,boolean fill){if(pts.size()<2)return;p.setColor(Color.BLACK);Path q=path(pts,fill);if(fill){p.setStyle(Paint.Style.FILL);c.drawPath(q,p);}p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(radius*2);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);c.drawPath(q,p);p.setStyle(Paint.Style.FILL);}
 static float skin(int c,float base){float r=ch(c,16),g=ch(c,8),b=ch(c,0),y=lum(c);float warm=clamp((r-b+6)/25,0,1)*clamp((r-g+8)/18,0,1);float light=clamp((y-base*.55f)/Math.max(15,base*.25f),0,1);return warm*light;}
 static Output apply(Bitmap src,int blemish,int smooth,int whiten,float mx,float my,float mw,float mh)throws Exception{
  Bitmap out=src.copy(Bitmap.Config.ARGB_8888,true);if(whiten==0)return new Output(out,true,true);int w=src.getWidth(),h=src.getHeight();boolean manual=mw>0&&mh>0;List<PointF> poly=new ArrayList<>();
  try{if(manual){poly.add(new PointF(mx*w,my*h));poly.add(new PointF((mx+mw)*w,my*h));poly.add(new PointF((mx+mw)*w,(my+mh)*h));poly.add(new PointF(mx*w,(my+mh)*h));}else{
   float k=Math.min(1f,1000f/Math.max(w,h));Bitmap probe=Bitmap.createScaledBitmap(src,Math.max(1,Math.round(w*k)),Math.max(1,Math.round(h*k)),true);List<Face> faces;float sx=w/(float)probe.getWidth(),sy=h/(float)probe.getHeight();FaceDetector d=FaceDetection.getClient(new FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL).setMinFaceSize(.05f).build());try{faces=Tasks.await(d.process(InputImage.fromBitmap(probe,0)),15,TimeUnit.SECONDS);}finally{d.close();if(probe!=src)probe.recycle();}if(faces.isEmpty())return new Output(out,false,false);Face f=faces.get(0);List<PointF> upper=points(f,FaceContour.UPPER_LIP_BOTTOM,sx,sy),lower=points(f,FaceContour.LOWER_LIP_TOP,sx,sy);if(upper.size()<3||lower.size()<3)return new Output(out,true,false);upper.sort(Comparator.comparingDouble(q->q.x));lower.sort(Comparator.comparingDouble(q->q.x));poly.addAll(upper);for(int i=lower.size()-1;i>=0;i--)poly.add(lower.get(i));}
   Path path=path(poly,true);RectF bb=new RectF();path.computeBounds(bb,true);int l=Math.max(0,(int)Math.floor(bb.left)),t=Math.max(0,(int)Math.floor(bb.top)),r=Math.min(w,(int)Math.ceil(bb.right)),b=Math.min(h,(int)Math.ceil(bb.bottom));int rw=r-l,rh=b-t;if(rw<3||rh<2)return new Output(out,true,false);Bitmap mask=Bitmap.createBitmap(rw,rh,Bitmap.Config.ARGB_8888);boolean changed=false;try{Canvas c=new Canvas(mask);c.translate(-l,-t);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.WHITE);c.drawPath(path,paint);int[] mp=new int[rw],px=new int[rw];for(int y=t;y<b;y++){if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");mask.getPixels(mp,0,rw,0,y-t,rw,1);src.getPixels(px,0,rw,l,y,rw,1);for(int x=0;x<rw;x++){int v=HybridPixels.whiten(px[x],whiten,((mp[x]>>>24)&255)/255f);if(v!=px[x])changed=true;px[x]=v;}out.setPixels(px,0,rw,l,y,rw,1);}}finally{mask.recycle();}return new Output(out,true,changed);
  }catch(Exception|Error e){out.recycle();throw e;}
 }
}
