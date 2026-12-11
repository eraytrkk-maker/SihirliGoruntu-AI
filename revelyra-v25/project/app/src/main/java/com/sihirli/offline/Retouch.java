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
 static final class ToothMask {
  final int left, top, width, height;
  final byte[] weights;

  ToothMask(int left, int top, int width, int height) {
   this.left=left;
   this.top=top;
   this.width=width;
   this.height=height;
   weights=new byte[width*height];
  }

  String preview() {
   float scale=Math.min(1f,512f/Math.max(width,height));
   int previewWidth=Math.max(1,Math.round(width*scale));
   int previewHeight=Math.max(1,Math.round(height*scale));
   int[] colors=new int[previewWidth*previewHeight];
   for(int y=0;y<previewHeight;y++) {
    int row=y*height/previewHeight*width;
    for(int x=0;x<previewWidth;x++) {
     int weight=weights[row+x*width/previewWidth]&255;
     if(weight!=0)colors[y*previewWidth+x]=((90+weight/2)<<24)|0x50f1cf;
    }
   }
   Bitmap overlay=Bitmap.createBitmap(colors,previewWidth,previewHeight,Bitmap.Config.ARGB_8888);
   try {
    java.io.ByteArrayOutputStream png=new java.io.ByteArrayOutputStream();
    overlay.compress(Bitmap.CompressFormat.PNG,100,png);
    return "data:image/png;base64,"+android.util.Base64.encodeToString(png.toByteArray(),android.util.Base64.NO_WRAP);
   } finally {
    overlay.recycle();
   }
  }
 }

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

 static Path mouthPath(Bitmap src,RectF search)throws Exception {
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
  Path mouths=new Path();
  for(Face face:faces) {
   if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");
   Rect bounds=face.getBoundingBox();
   float x=bounds.left*sx,y=bounds.top*sy,fw=bounds.width()*sx,fh=bounds.height()*sy;
   if(search!=null&&!RectF.intersects(search,new RectF(x,y,x+fw,y+fh)))continue;
   int left=Math.max(0,(int)Math.floor(x-fw*.18f));
   int top=Math.max(0,(int)Math.floor(y-fh*.20f));
   int right=Math.min(w,(int)Math.ceil(x+fw*1.18f));
   int bottom=Math.min(h,(int)Math.ceil(y+fh*1.20f));
   if(right-left<20||bottom-top<20)continue;
   Bitmap crop=Bitmap.createBitmap(src,left,top,right-left,bottom-top);
   Bitmap input=crop;
   try {
    float k=Math.min(1f,640f/Math.max(crop.getWidth(),crop.getHeight()));
    input=Bitmap.createScaledBitmap(crop,Math.max(1,Math.round(crop.getWidth()*k)),
      Math.max(1,Math.round(crop.getHeight()*k)),true);
    List<Face> details=detectFaces(input,true);
    if(details.isEmpty())continue;
    float cx=crop.getWidth()/(float)input.getWidth(),cy=crop.getHeight()/(float)input.getHeight();
    List<PointF> upper=points(details.get(0),FaceContour.UPPER_LIP_BOTTOM,cx,cy);
    List<PointF> lower=points(details.get(0),FaceContour.LOWER_LIP_TOP,cx,cy);
    if(upper.size()<3||lower.size()<3)continue;
    upper.sort(Comparator.comparingDouble(point->point.x));
    lower.sort(Comparator.comparingDouble(point->point.x));
    List<PointF> polygon=new ArrayList<>(upper);
    for(int i=lower.size()-1;i>=0;i--)polygon.add(lower.get(i));
    Path opening=path(polygon,true);
    opening.offset(left,top);
    RectF openingBounds=new RectF();
    opening.computeBounds(openingBounds,true);
    if(search==null||RectF.intersects(search,openingBounds))mouths.addPath(opening);
   } finally {
    if(input!=crop)input.recycle();
    if(crop!=src)crop.recycle();
   }
  }
  return mouths.isEmpty()?null:mouths;
 }

 static ToothMask detectTeeth(Bitmap src,float x,float y,float width,float height)throws Exception {
  if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(width)||!Float.isFinite(height))return null;
  int w=src.getWidth(),h=src.getHeight();
  int left=(int)Math.floor(clamp(x,0,1)*w), top=(int)Math.floor(clamp(y,0,1)*h);
  int right=(int)Math.ceil(clamp(x+width,0,1)*w), bottom=(int)Math.ceil(clamp(y+height,0,1)*h);
  int rw=right-left,rh=bottom-top;
  if(rw<3||rh<2)return null;

  Path mouth=mouthPath(src,new RectF(left,top,right,bottom));
  RectF opening=new RectF();
  if(mouth!=null)mouth.computeBounds(opening,true);
  boolean useContour=RectF.intersects(opening,new RectF(left,top,right,bottom));
  ToothMask selection=new ToothMask(left,top,rw,rh);
  Bitmap clip=null;
  try {
   if(useContour) {
    clip=Bitmap.createBitmap(rw,rh,Bitmap.Config.ARGB_8888);
    Canvas canvas=new Canvas(clip);
    canvas.translate(-left,-top);
    Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setColor(Color.WHITE);
    canvas.drawPath(mouth,paint);
   }
   int[] pixels=new int[rw], bounds=new int[rw];
   int count=0;
   for(int row=0;row<rh;row++) {
    if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");
    src.getPixels(pixels,0,rw,left,top+row,rw,1);
    if(clip!=null)clip.getPixels(bounds,0,rw,0,row,rw,1);
    for(int col=0;col<rw;col++) {
     int color=pixels[col];
     float confidence=HybridPixels.toothConfidence(color);
     // Without a mouth contour, require a tighter box and stronger enamel evidence.
     if(confidence<(useContour?.30f:.64f))continue;
     float edge=useContour?(bounds[col]>>>24)/255f:1f;
     int weight=Math.round(255f*edge*clamp((confidence-.24f)/.46f,0,1));
     if(weight<20||HybridPixels.whiten(color,100,weight/255f)==color)continue;
     selection.weights[row*rw+col]=(byte)weight;
     count++;
    }
   }
   return count>=Math.max(5,rw*rh/2000)?selection:null;
  } finally {
   if(clip!=null)clip.recycle();
  }
 }

 static void applySelection(Bitmap src,Bitmap out,int whiten,ToothMask selection)throws IOException {
  if(whiten==0)return;
  int[] original=new int[selection.width],edited=new int[selection.width];
  for(int y=0;y<selection.height;y++) {
   if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");
   src.getPixels(original,0,original.length,selection.left,selection.top+y,original.length,1);
   out.getPixels(edited,0,edited.length,selection.left,selection.top+y,edited.length,1);
   for(int x=0;x<edited.length;x++) {
    int weight=selection.weights[y*edited.length+x]&255;
    if(weight!=0)edited[x]=HybridPixels.whiten(original[x],whiten,weight/255f);
   }
   out.setPixels(edited,0,edited.length,selection.left,selection.top+y,edited.length,1);
  }
 }

 static Output apply(Bitmap src,int whiten)throws Exception{
  Bitmap out=src.copy(Bitmap.Config.ARGB_8888,true);
  if(whiten==0)return new Output(out,true,true);
  int w=src.getWidth(),h=src.getHeight();
  try {
   Path mouth=mouthPath(src,null);
   if(mouth==null)return new Output(out,false,false);
   Path path=mouth;RectF bb=new RectF();path.computeBounds(bb,true);int l=Math.max(0,(int)Math.floor(bb.left)),t=Math.max(0,(int)Math.floor(bb.top)),r=Math.min(w,(int)Math.ceil(bb.right)),b=Math.min(h,(int)Math.ceil(bb.bottom));int rw=r-l,rh=b-t;if(rw<3||rh<2)return new Output(out,true,false);Bitmap mask=Bitmap.createBitmap(rw,rh,Bitmap.Config.ARGB_8888);boolean changed=false;try{Canvas c=new Canvas(mask);c.translate(-l,-t);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.WHITE);c.drawPath(path,paint);int[] mp=new int[rw],px=new int[rw];for(int y=t;y<b;y++){if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");mask.getPixels(mp,0,rw,0,y-t,rw,1);src.getPixels(px,0,rw,l,y,rw,1);for(int x=0;x<rw;x++){int v=HybridPixels.whiten(px[x],whiten,((mp[x]>>>24)&255)/255f);if(v!=px[x])changed=true;px[x]=v;}out.setPixels(px,0,rw,l,y,rw,1);}}finally{mask.recycle();}return new Output(out,true,changed);
  }catch(Exception|Error e){out.recycle();throw e;}
 }
}
