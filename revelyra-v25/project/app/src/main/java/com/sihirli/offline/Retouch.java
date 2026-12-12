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
 private static List<Face> detectFaces(Bitmap bitmap, boolean contours)throws Exception {
  FaceDetector detector=FaceDetection.getClient(new FaceDetectorOptions.Builder()
    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
    .setContourMode(contours?FaceDetectorOptions.CONTOUR_MODE_ALL:FaceDetectorOptions.CONTOUR_MODE_NONE)
    .setMinFaceSize(.04f).build());
  try {
   return Tasks.await(detector.process(InputImage.fromBitmap(bitmap,0)),15,TimeUnit.SECONDS);
  } finally {
   detector.close();
  }
 }

 static List<Path> mouthPaths(Bitmap src)throws Exception {
  int w=src.getWidth(),h=src.getHeight();
  float scale=Math.min(1f,1800f/Math.max(w,h));
  Bitmap probe=Bitmap.createScaledBitmap(src,Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)),true);
  List<Face> faces;
  float sx=w/(float)probe.getWidth(),sy=h/(float)probe.getHeight();
  try {
   faces=detectFaces(probe,false);
  } finally {
   if(probe!=src)probe.recycle();
  }
  List<Path> mouths=new ArrayList<>();
  for(Face face:faces) {
   if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");
   Rect bounds=face.getBoundingBox();
   float x=bounds.left*sx,y=bounds.top*sy,fw=bounds.width()*sx,fh=bounds.height()*sy;
   int left=Math.max(0,(int)Math.floor(x-fw*.18f));
   int top=Math.max(0,(int)Math.floor(y-fh*.20f));
   int right=Math.min(w,(int)Math.ceil(x+fw*1.18f));
   int bottom=Math.min(h,(int)Math.ceil(y+fh*1.20f));
   if(right-left<20||bottom-top<20)continue;
   Bitmap crop=Bitmap.createBitmap(src,left,top,right-left,bottom-top);
   Bitmap input=crop;
   try {
    float k=Math.min(4f,640f/Math.max(crop.getWidth(),crop.getHeight()));
    input=Bitmap.createScaledBitmap(crop,Math.max(1,Math.round(crop.getWidth()*k)),
      Math.max(1,Math.round(crop.getHeight()*k)),true);
    List<Face> details=detectFaces(input,true);
    if(details.isEmpty())continue;
    float cx=crop.getWidth()/(float)input.getWidth(),cy=crop.getHeight()/(float)input.getHeight();
    List<PointF> upper=points(details.get(0),FaceContour.UPPER_LIP_BOTTOM,cx,cy);
    List<PointF> lower=points(details.get(0),FaceContour.LOWER_LIP_TOP,cx,cy);
    if(upper.size()<3||lower.size()<3)continue;
    // Follow the lip contours even when the head is tilted.
    PointF start=upper.get(0),first=lower.get(0),last=lower.get(lower.size()-1);
    if(Math.hypot(start.x-last.x,start.y-last.y)<Math.hypot(start.x-first.x,start.y-first.y))
     Collections.reverse(lower);
    List<PointF> polygon=new ArrayList<>(upper);
    for(int i=lower.size()-1;i>=0;i--)polygon.add(lower.get(i));
    Path opening=path(polygon,true);
    opening.offset(left,top);
    RectF openingBounds=new RectF();
    opening.computeBounds(openingBounds,true);
    if(openingBounds.width()>=3&&openingBounds.height()>=2)mouths.add(opening);
   } finally {
    if(input!=crop)input.recycle();
    if(crop!=src)crop.recycle();
   }
  }
  return mouths;
 }

 static Output apply(Bitmap src,int whiten)throws Exception{
  return edit(src,whiten,false,src);
 }

 static Output restore(Bitmap src,Bitmap landmarks)throws Exception{
  return edit(src,0,true,landmarks);
 }

 private static Output edit(Bitmap src,int whiten,boolean restore,Bitmap landmarks)throws Exception{
  Bitmap out=src.copy(Bitmap.Config.ARGB_8888,true);
  if(!restore&&whiten==0)return new Output(out,true,true);
  int w=src.getWidth(),h=src.getHeight();
  try {
   List<Path> mouths=mouthPaths(landmarks);
   if(landmarks!=src){
    Matrix scale=new Matrix();
    scale.setScale(w/(float)landmarks.getWidth(),h/(float)landmarks.getHeight());
    for(Path mouth:mouths)mouth.transform(scale);
   }
   boolean changed=false;
   for(Path path:mouths){
    RectF bb=new RectF();
    path.computeBounds(bb,true);
    int l=Math.max(0,(int)Math.floor(bb.left)),r=Math.min(w,(int)Math.ceil(bb.right));
    int bottom=Math.min(h,(int)Math.ceil(bb.bottom));
    int rw=r-l;
    if(rw<3)continue;
    int reach=Math.max(2,Math.round(rw*.105f));
    int margin=Math.max(1,Math.round(rw*.06f));
    int top=Math.max(0,(int)Math.floor(bb.top)-(restore?0:margin));
    int rh=bottom-top;
    if(rh<2)continue;
    Bitmap mask=Bitmap.createBitmap(rw,rh,Bitmap.Config.ARGB_8888);
    try{
     Canvas canvas=new Canvas(mask);
     canvas.translate(-l,-top);
     Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
     paint.setColor(Color.WHITE);
     canvas.drawPath(path,paint);
     if(restore){
      if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");
      int[] pixels=new int[rw*rh],coverage=new int[rw*rh];
      src.getPixels(pixels,0,rw,l,top,rw,rh);
      mask.getPixels(coverage,0,rw,0,0,rw,rh);
      int[] repaired=pixels.clone();
      if(PearlSmile.apply(pixels,coverage,repaired,rw,rh)){
       out.setPixels(repaired,0,rw,l,top,rw,rh);
       changed=true;
      }
      continue;
     }
     int[] rowOriginal=new int[rw],mp=new int[rw],px=new int[rw],distance=new int[rw],next=new int[rw],outside=new int[rw];
     Arrays.fill(distance,reach+1);
     // Scan upward from bright enamel. Stop at dark gaps and red tissue.
     for(int y=bottom-1;y>=top;y--){
      if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");
      mask.getPixels(mp,0,rw,0,y-top,rw,1);
      src.getPixels(px,0,rw,l,y,rw,1);
      int[] original=rowOriginal;
      System.arraycopy(px,0,original,0,rw);
      HybridPixels.whitenRow(px,mp,distance,next,outside,reach,margin,whiten);
      int[] swap=distance;distance=next;next=swap;
      if(!Arrays.equals(original,px))changed=true;
      out.setPixels(px,0,rw,l,y,rw,1);
     }
    }finally{mask.recycle();}
   }
   return new Output(out,!mouths.isEmpty(),changed);
  }catch(Exception|Error e){out.recycle();throw e;}
 }
}
