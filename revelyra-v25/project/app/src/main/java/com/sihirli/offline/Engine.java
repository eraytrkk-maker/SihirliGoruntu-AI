package com.sihirli.offline;
import android.content.Context;
import android.graphics.*;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import java.util.concurrent.TimeUnit;
import ai.onnxruntime.*;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.*;

final class Engine implements AutoCloseable {
 private static final float MIN_SOURCE_EYE_DISTANCE=7f;
 interface Status { void show(String s); }
 final Context ctx; final OrtEnvironment env=OrtEnvironment.getEnvironment(); final Status status;
 static OrtSession cachedSr,cachedFace; static String cachedSrName=""; long srMillis,faceMillis; OrtSession sr,face; boolean detailed; final boolean restoreFaces; int photoInputCap=768; float originalWeight=.12f; volatile boolean cancelled; int faceCount=0;
 Engine(Context c, boolean detail, boolean faces, Status s) throws Exception {this(c,detail,faces,s,false);}
 Engine(Context c, boolean detail, boolean faces, Status s,boolean natural) throws Exception {ctx=c;status=s;detailed=detail; restoreFaces=faces;  }
 synchronized static void releaseCache(){if(cachedSr!=null)try{cachedSr.close();}catch(Exception ignored){}if(cachedFace!=null)try{cachedFace.close();}catch(Exception ignored){}cachedSr=null;cachedFace=null;cachedSrName="";}
 OrtSession shared(String name)throws Exception{synchronized(Engine.class){if(name.equals("face.onnx")){if(cachedFace==null)cachedFace=open(model(name,null));return cachedFace;}if(cachedSr==null||!name.equals(cachedSrName)){if(cachedSr!=null)cachedSr.close();cachedSr=null;cachedSr=open(model(name,null));cachedSrName=name;}return cachedSr;}}
 OrtSession open(File f) throws Exception {try(OrtSession.SessionOptions o=new OrtSession.SessionOptions()){o.setIntraOpNumThreads(Math.max(1,Math.min(6,Runtime.getRuntime().availableProcessors())));o.setInterOpNumThreads(1);o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);return env.createSession(f.getAbsolutePath(),o);}}
 File model(String name,String ignored) throws Exception {
  File f=new File(ctx.getFilesDir(),"v15_"+name); if(f.exists()&&f.length()>1000000)return f;
  File tmp=new File(ctx.getFilesDir(),"v15_"+name+".part");
  try {status.show("Görüntü motoru hazırlanıyor • %2"); try(InputStream in=ctx.getAssets().open(name);OutputStream out=new FileOutputStream(tmp)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){check();out.write(b,0,n);}} if(tmp.length()<1000000||!tmp.renameTo(f))throw new IOException("Yerleşik motor dosyası geçersiz");return f;}finally{if(tmp.exists())tmp.delete();}
 }
 void check() throws IOException {if(cancelled||Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");}
 Bitmap run(OrtSession session,Bitmap in,boolean isFace)throws Exception{check();int w=in.getWidth(),h=in.getHeight(),n=w*h;int[] px=new int[n];in.getPixels(px,0,w,0,0,w,h);float[] data=new float[n*3];for(int i=0;i<n;i++){int p=px[i];data[i]=norm((p>>16)&255,isFace);data[n+i]=norm((p>>8)&255,isFace);data[2*n+i]=norm(p&255,isFace);}String key=session.getInputNames().iterator().next();try(OnnxTensor t=OnnxTensor.createTensor(env,FloatBuffer.wrap(data),new long[]{1,3,h,w});OrtSession.Result r=session.run(Collections.singletonMap(key,t))){OnnxTensor out=(OnnxTensor)r.get(0);long[] sh=((TensorInfo)out.getInfo()).getShape();if(sh.length!=4||sh[0]!=1||sh[1]!=3||sh[2]<=0||sh[3]<=0)throw new IOException("Motor tensör boyutu geçersiz");int oh=(int)sh[2],ow=(int)sh[3],z=ow*oh;FloatBuffer buf=out.getFloatBuffer();int[] result=new int[z];for(int i=0;i<z;i++){if(!Float.isFinite(buf.get(i))||!Float.isFinite(buf.get(z+i))||!Float.isFinite(buf.get(2*z+i)))throw new IOException("Motor geçersiz piksel üretti");result[i]=0xff000000|(rgb(buf.get(i),isFace)<<16)|(rgb(buf.get(z+i),isFace)<<8)|rgb(buf.get(2*z+i),isFace);}return Bitmap.createBitmap(result,ow,oh,Bitmap.Config.ARGB_8888);}}
 static float norm(int x,boolean face){return face?x/127.5f-1:x/255f;}static int rgb(float x,boolean face){return Math.max(0,Math.min(255,Math.round((face?(x+1)*.5f:x)*255)));}
 static Bitmap scale(Bitmap b,int w,int h){return Bitmap.createScaledBitmap(b,Math.max(1,w),Math.max(1,h),true);}
 Bitmap enhance(Bitmap src,int tw,int th,boolean video)throws Exception {
  long srStart=android.os.SystemClock.elapsedRealtime(); check(); if(!video){status.show("Fotoğraf inceleniyor • %3");detailed=HybridPixels.useHeavy(src.getWidth(),src.getHeight(),detailScore(src));photoInputCap=detailed?896:1280;} sr=shared(detailed?"bsrgan.onnx":"fast.onnx"); status.show("Motor hazır • %5"); int maxInput=video?Math.max(2,Math.min(256,(Math.max(tw,th)+3)/4)):photoInputCap;
  double k=Math.min(1.0,maxInput/(double)Math.max(src.getWidth(),src.getHeight()));
  Bitmap small=scale(src,(int)Math.round(src.getWidth()*k),(int)Math.round(src.getHeight()*k));
  int w=small.getWidth(),h=small.getHeight(); Bitmap out=Bitmap.createBitmap(tw,th,Bitmap.Config.ARGB_8888);
  Canvas c=new Canvas(out);Paint p=new Paint(Paint.FILTER_BITMAP_FLAG);int tile=detailed?224:192,pad=detailed?16:16,total=((w+tile-1)/tile)*((h+tile-1)/tile),done=0;
  try {for(int y=0;y<h;y+=tile)for(int x=0;x<w;x+=tile){check();int x1=Math.max(0,x-pad),y1=Math.max(0,y-pad),x2=Math.min(w,x+tile+pad),y2=Math.min(h,y+tile+pad);Bitmap patch=Bitmap.createBitmap(small,x1,y1,x2-x1,y2-y1);Bitmap big=null;try{big=run(sr,patch,false);if(big.getWidth()!=patch.getWidth()*4||big.getHeight()!=patch.getHeight()*4)throw new IOException("Motor çıktı boyutu geçersiz");int rw=Math.min(tile,w-x),rh=Math.min(tile,h-y);c.drawBitmap(big,new Rect((x-x1)*4,(y-y1)*4,(x-x1+rw)*4,(y-y1+rh)*4),new Rect(Math.round(x*tw/(float)w),Math.round(y*th/(float)h),Math.round((x+rw)*tw/(float)w),Math.round((y+rh)*th/(float)h)),p);}finally{if(patch!=small)patch.recycle();if(big!=null)big.recycle();}done++;if(!video)status.show("Görüntü işleniyor • %"+Math.round(8+52f*done/total)+" ("+done+"/"+total+")");}
   float weight=video?.15f:0f;
   if(weight>0){p.setAlpha(Math.round(weight*255));c.drawBitmap(src,null,new Rect(0,0,tw,th),p);}
   srMillis=android.os.SystemClock.elapsedRealtime()-srStart;if(!video){long fs=android.os.SystemClock.elapsedRealtime();restoreSourceDetail(src,out);
    if(restoreFaces){
     try{restore(src,out);}
     catch(Exception ex){
      check();
      android.util.Log.w("Revelyra","Face restoration unavailable",ex);
      status.show("Yüz modeli çalışmadı, HD görüntü korunuyor");
     }
    }
    correctSkinTone(src,out,false);faceMillis=android.os.SystemClock.elapsedRealtime()-fs;}
   return out;
  }catch(Exception|Error ex){out.recycle();throw ex;}finally{if(small!=src)small.recycle();}
 }
 void restoreSourceDetail(Bitmap src,Bitmap out)throws IOException{
  status.show("HD ayrıntılar korunuyor • %63");
  int w=out.getWidth(),h=out.getHeight();
  Bitmap ref=scale(src,w,h);
  int[] prev=new int[w],cur=new int[w],next=new int[w],dst=new int[w];
  try{
   ref.getPixels(cur,0,w,0,0,w,1);System.arraycopy(cur,0,prev,0,w);
   for(int y=0;y<h;y++){
    check();ref.getPixels(next,0,w,0,Math.min(h-1,y+1),w,1);out.getPixels(dst,0,w,0,y,w,1);
    for(int x=1;x<w-1;x++){
     int v=luma(cur[x]),base=(luma(prev[x])+luma(next[x])+luma(cur[x-1])+luma(cur[x+1]))/4;
     int detail=v-base;
     int gradient=Math.max(Math.abs(luma(cur[x+1])-luma(cur[x-1])),
                           Math.abs(luma(next[x])-luma(prev[x])));
     // Anchor strong fabric edges to the source; keep denoising on flat areas.
     int weight=32+Math.min(136,Math.max(0,gradient-8)*3+Math.max(0,Math.abs(detail)-5)*4);
     int lift=Integer.signum(detail)*Math.min(6,Math.max(0,Math.abs(detail)-5)/3);
     int c=dst[x], original=cur[x];
     int rgb=0xff000000;
     for(int shift=0;shift<=16;shift+=8){
      int a=(c>>shift)&255, b=(original>>shift)&255;
      int channel=(a*(256-weight)+b*weight+128)>>8;
      rgb|=Math.max(0,Math.min(255,channel+lift))<<shift;
     }
     dst[x]=rgb;
    }
    out.setPixels(dst,0,w,0,y,w,1);int[] t=prev;prev=cur;cur=next;next=t;
   }
  }finally{if(ref!=src)ref.recycle();}
 }
 // Keep source geometry through face synthesis, skin cleanup and final sharpening.
 private final List<SourcePatch> patches=new ArrayList<>();
 static final class SourcePatch {
  final int x0,y0,w,h;
  final int[] source;
  final byte[] mask;
  SourcePatch(Bitmap image,float cx,float cy,float ax,float ay,float rx,float ry){
   int span=(int)Math.ceil(1.38f*(Math.abs(ax)*rx+Math.abs(ay)*ry));
   int vertical=(int)Math.ceil(1.38f*(Math.abs(ay)*rx+Math.abs(ax)*ry));
   x0=Math.max(0,(int)cx-span);y0=Math.max(0,(int)cy-vertical);
   w=Math.max(0,Math.min(image.getWidth(),(int)cx+span+1)-x0);
   h=Math.max(0,Math.min(image.getHeight(),(int)cy+vertical+1)-y0);
   source=new int[w*h];mask=new byte[w*h];
   if(w*h==0)return;
   image.getPixels(source,0,w,x0,y0,w,h);
   for(int y=0;y<h;y++)for(int x=0;x<w;x++){
    float dx=x+x0-cx,dy=y+y0-cy;
    float u=(dx*ax+dy*ay)/rx,v=(dy*ax-dx*ay)/ry;
    float t=Math.max(0,Math.min(1,(1.36f-(float)Math.sqrt(u*u+v*v))/.36f));
    mask[y*w+x]=(byte)Math.round(255*t*t*(3-2*t));
   }
  }
  int sourceDetail(int x,int y){
   int i=y*w+x;
   if(x<4||y<4||x>=w-4||y>=h-4)return source[i];
   int c=source[i],center=luma(c),lo=center,hi=center,sum=0,far=0;
   for(int dy=-2;dy<=2;dy+=2)for(int dx=-2;dx<=2;dx+=2){
    if(dx==0&&dy==0)continue;
    int near=luma(source[i+dy*w+dx]);
    lo=Math.min(lo,near);hi=Math.max(hi,near);sum+=near;
    far+=luma(source[i+2*(dy*w+dx)]);
   }
   float high=center-sum*.125f,mid=center-far*.125f;
   if(hi-lo<3)return c;
   float raw=.72f*high+.32f*mid;
   int gain=Math.round(raw*14/(14+Math.abs(raw)));
   
   int rgb=c&0xff000000;
   for(int shift=0;shift<=16;shift+=8)
    rgb|=Math.max(0,Math.min(255,((c>>shift)&255)+gain))<<shift;
   return rgb;
  }
  void apply(int y,int[] row,byte[] protection){
   if(y<y0||y>=y0+h)return;
   for(int x=0;x<w;x++){
    int i=(y-y0)*w+x,a=mask[i]&255,k=x0+x;
    if(a==0)continue;
    int prev=protection[k]&255;
    if(a<=prev)continue;
    protection[k]=(byte)a;
    int local=sourceDetail(x,y-y0);if(a==255){row[k]=local;continue;}
    int c=row[k],s=local,rgb=c&0xff000000;
    for(int shift=0;shift<=16;shift+=8){
     int old=(c>>shift)&255,orig=(s>>shift)&255;
     rgb|=Math.round(old+(orig-old)*(a-prev)/(float)(255-prev))<<shift;
    }
    row[k]=rgb;
   }
  }
 }
 private void rememberFeatures(Face f,Bitmap image,float sx,float sy){
  FaceLandmark l=f.getLandmark(FaceLandmark.LEFT_EYE),r=f.getLandmark(FaceLandmark.RIGHT_EYE);
  Rect b=f.getBoundingBox();
  float d=Math.max(4,b.width()*sx*.4f),ax=1,ay=0,cx=b.exactCenterX()*sx,cy=(b.top+.4f*b.height())*sy;
  if(l!=null&&r!=null){
   PointF a=l.getPosition(),z=r.getPosition();
   float dx=(z.x-a.x)*sx,dy=(z.y-a.y)*sy;
   if(dx<0){dx=-dx;dy=-dy;}
   float span=(float)Math.hypot(dx,dy);
   if(span>3){ax=dx/span;ay=dy/span;d=Math.max(span,d*.75f);
    cx=(a.x+z.x)*sx*.5f;cy=(a.y+z.y)*sy*.5f;}
  }
  FaceLandmark nose=f.getLandmark(FaceLandmark.NOSE_BASE);
  float nx=nose==null?cx-ay*.5f*d:nose.getPosition().x*sx;
  float ny=nose==null?cy+ax*.5f*d:nose.getPosition().y*sy;
  patches.add(new SourcePatch(image,nx+ay*.21f*d,ny-ax*.21f*d,ax,ay,.38f*d,.51f*d));
  FaceLandmark ml=f.getLandmark(FaceLandmark.MOUTH_LEFT),mr=f.getLandmark(FaceLandmark.MOUTH_RIGHT);
  float mx=cx-ay*.99f*d,my=cy+ax*.99f*d,rx=.72f*d,ry=.36f*d;
  if(ml!=null&&mr!=null){
   PointF a=ml.getPosition(),z=mr.getPosition();
   mx=(a.x+z.x)*sx*.5f;my=(a.y+z.y)*sy*.5f;
   rx=Math.max(.59f*d,.65f*(float)Math.hypot((z.x-a.x)*sx,(z.y-a.y)*sy));
  }
  FaceLandmark lip=f.getLandmark(FaceLandmark.MOUTH_BOTTOM);
  if(lip!=null){
   float gap=(lip.getPosition().y*sy-my)*ax-(lip.getPosition().x*sx-mx)*ay;
   ry=Math.max(ry,gap+.09f*d);
  }
  patches.add(new SourcePatch(image,mx,my,ax,ay,rx,ry));
 }
 void protectRow(int y,int[] pixels,byte[] protection){
  Arrays.fill(protection,(byte)0);
  for(SourcePatch patch:patches)patch.apply(y,pixels,protection);
 }
 Bitmap natural(Bitmap src)throws Exception {
  check();
  status.show("Yüzler ve cilt inceleniyor • %35");
  int w=src.getWidth(),h=src.getHeight();
  float zoom=Math.max(1f,Math.min(2f,2400f/Math.max(w,h)));
  Bitmap out=Bitmap.createBitmap(Math.round(w*zoom),Math.round(h*zoom),Bitmap.Config.ARGB_8888);
  new Canvas(out).drawBitmap(src,null,new Rect(0,0,out.getWidth(),out.getHeight()),new Paint(Paint.FILTER_BITMAP_FLAG));
  if(out==null)throw new IOException("Fotoğraf hazırlanamadı");
  try{
   try{restore(src,out);}
   catch(Exception error){
    check();
    android.util.Log.w("Revelyra","Face model fallback",error);
    correctSkinTone(src,out,true);
    status.show("Yerel yüz temizliği uygulandı");
   }
   return out;
  }
  catch(Exception|Error e){out.recycle();throw e;}
 }
 void restore(Bitmap source,Bitmap output)throws Exception {
  check();status.show("Yüzler algılanıyor • %66");
  float k=Math.min(1f,1440f/Math.max(source.getWidth(),source.getHeight()));
  Bitmap probe=scale(source,Math.round(source.getWidth()*k),Math.round(source.getHeight()*k));
  List<Face> found;
  
  int pw=probe.getWidth(),ph=probe.getHeight();
  try{
   // Contour mode may return only the most prominent face. Find all faces with landmarks first.
   found=detectFeatures(probe,false);
  }catch(java.util.concurrent.ExecutionException|java.util.concurrent.TimeoutException e){
   if(restoreFaces)throw e;
   check();
   return;
  }finally{
   if(probe!=source)probe.recycle();
  }
  List<Face> ordered=new ArrayList<>(found);
  ordered.sort((a,b)->Long.compare((long)b.getBoundingBox().width()*b.getBoundingBox().height(),(long)a.getBoundingBox().width()*a.getBoundingBox().height()));
  if(ordered.isEmpty())return;
  Rect largest=ordered.get(0).getBoundingBox();
  float largestArea=Math.max(1f,(float)largest.width()*largest.height());
  float sx=output.getWidth()/(float)pw,sy=output.getHeight()/(float)ph;
  for(Face f:ordered)rememberFeatures(f,output,sx,sy);
  Canvas destination=new Canvas(output);
  IdentityHashMap<Face,Float> backgroundDetail=new IdentityHashMap<>();
  Set<Face> enhancedMouths=Collections.newSetFromMap(new IdentityHashMap<>());
  if(restoreFaces)for(Face f:ordered){
   check();
   FaceLandmark a=f.getLandmark(FaceLandmark.LEFT_EYE),b=f.getLandmark(FaceLandmark.RIGHT_EYE);if(a==null||b==null)continue;
   PointF l=a.getPosition(),r=b.getPosition();if(l.x>r.x){PointF t=l;l=r;r=t;}
   float sourceDistance=(float)Math.hypot(
     (r.x-l.x)*source.getWidth()/pw,(r.y-l.y)*source.getHeight()/ph);
   if(sourceDistance<14f||Math.abs(f.getHeadEulerAngleY())>50f)continue;
   float[] from={l.x*sx,l.y*sy,r.x*sx,r.y*sy};
   Rect bounds=f.getBoundingBox();
   float relativeSize=(float)Math.sqrt((float)bounds.width()*bounds.height()/largestArea);
   boolean foreground=f==ordered.get(0);
   boolean groupForeground=foreground&&ordered.size()>1;
   boolean singleFaceCrop=foreground&&ordered.size()==1&&sourceDistance>=36f&&sourceDistance<88f;
   float boost=facePipelineBoost(sourceDistance,relativeSize,groupForeground);
   boolean useBsr=boost>.15f;
   float confidence=HybridPixels.clamp((sourceDistance-12f)/18f);
   float pose=HybridPixels.clamp((50f-Math.abs(f.getHeadEulerAngleY()))/22f);
   int opacity=Math.round((145f+51f*HybridPixels.clamp((115f-sourceDistance)/70f))*confidence*pose);
   if(opacity<45)continue;
   Matrix align=new Matrix();if(!align.setPolyToPoly(from,0,new float[]{192.98f,239.95f,318.90f,240.19f},0,2))continue;
   Matrix inverse=new Matrix();if(!align.invert(inverse))continue;
   if(face==null){status.show("Yüz motoru yükleniyor • %72");face=shared("face.onnx");}
   Bitmap crop=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888),fixed=null;
   try{Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);Canvas cc=new Canvas(crop);cc.drawColor(Color.GRAY);Matrix sourceAlign=new Matrix();sourceAlign.setScale(output.getWidth()/(float)source.getWidth(),output.getHeight()/(float)source.getHeight());sourceAlign.postConcat(align);cc.drawBitmap(source,sourceAlign,paint);
    boolean detailedCrop=sr!=null&&(singleFaceCrop||useBsr)
      &&enhanceAlignedFaceCrop(source,sourceAlign,cc,sourceDistance,boost,useBsr);
    status.show("GFPGAN yüz restorasyonu • "+(faceCount+1));fixed=run(face,crop,true);check();if(fixed.getWidth()!=512||fixed.getHeight()!=512)throw new IOException("GFPGAN çıktı boyutu geçersiz");
    Bitmap blended=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);
    try{
     Canvas bc=new Canvas(blended);
     bc.drawBitmap(fixed,0,0,paint);
     retainDistantTexture(crop,blended,.32f);
    paint.setShader(new RadialGradient(256,285,190+25*boost,new int[]{0xffffffff,0xffffffff,0x00ffffff},new float[]{0,.65f,1},Shader.TileMode.CLAMP));paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));bc.drawRect(0,0,512,512,paint);paint.setXfermode(null);paint.setShader(null);paint.setAlpha(singleFaceCrop&&detailedCrop?Math.min(190,opacity+20):opacity);destination.drawBitmap(blended,inverse,paint);}finally{blended.recycle();}
    if(detailedCrop&&!foreground&&retainDistantMouth(f,crop,inverse,output,destination,sx,sy,boost))
     enhancedMouths.add(f);
    backgroundDetail.put(f,singleFaceCrop&&detailedCrop?.30f:boost);
    faceCount++;
   }finally{crop.recycle();if(fixed!=null)fixed.recycle();}
  }
  status.show("Cilt ve yüz ayrıntıları dengeleniyor • %94");
  for(Face f:ordered){
   check();
   if(!backgroundDetail.containsKey(f))sharpenRestoredFace(f,output,sx,sy);
   cleanFacialSpots(f,output,sx,sy);
  }
 }
 private void sharpenRestoredFace(Face face,Bitmap image,float sx,float sy)throws IOException{
  FaceLandmark a=face.getLandmark(FaceLandmark.LEFT_EYE),b=face.getLandmark(FaceLandmark.RIGHT_EYE);
  if(a==null||b==null)return;
  PointF l=a.getPosition(),r=b.getPosition();
  float dx=(r.x-l.x)*sx,dy=(r.y-l.y)*sy;
  if(dx<0){dx=-dx;dy=-dy;}
  float d=(float)Math.hypot(dx,dy);if(d<12)return;
  Rect bounds=face.getBoundingBox();
  sharpenEllipse(image,bounds.exactCenterX()*sx,bounds.exactCenterY()*sy,
   bounds.width()*sx*.48f,bounds.height()*sy*.48f,dx/d,dy/d,
   Math.max(1,Math.min(3,Math.round(d/100f))),.48f,true);
 }
 private void correctSkinTone(Bitmap source,Bitmap output,boolean quick)throws Exception{
  status.show(quick?"Cilt temizleniyor • %60":"Cilt temizleniyor • %96");
  float k=Math.min(1f,1024f/Math.max(source.getWidth(),source.getHeight()));
  Bitmap probe=scale(source,Math.round(source.getWidth()*k),Math.round(source.getHeight()*k));
  try{
   float sx=output.getWidth()/(float)probe.getWidth(),sy=output.getHeight()/(float)probe.getHeight();
   List<Face> detected=detectFeatures(probe,false,quick);
   if(quick&&patches.isEmpty())for(Face item:detected)rememberFeatures(item,output,sx,sy);
   for(Face f:detected){check();if(quick)sharpenRestoredFace(f,output,sx,sy);cleanFacialSpots(f,output,sx,sy);}
  }catch(java.util.concurrent.ExecutionException|java.util.concurrent.TimeoutException e){check();}
  finally{if(probe!=source)probe.recycle();}
 }
 private void cleanFacialSpots(Face face,Bitmap image,float sx,float sy)throws IOException{
  FaceLandmark ea=face.getLandmark(FaceLandmark.LEFT_EYE),eb=face.getLandmark(FaceLandmark.RIGHT_EYE);
  if(ea==null||eb==null)return;
  PointF a=ea.getPosition(),b=eb.getPosition();
  float cx=(a.x+b.x)*sx*.5f,cy=(a.y+b.y)*sy*.5f;
  float dx=(b.x-a.x)*sx,dy=(b.y-a.y)*sy;
  if(dx<0){dx=-dx;dy=-dy;}
  float d=(float)Math.hypot(dx,dy);if(d<16)return;
  float ax=dx/d,ay=dy/d;
  Rect bounds=face.getBoundingBox();
  int left=Math.max(0,(int)(bounds.left*sx)),top=Math.max(0,(int)(bounds.top*sy));
  int right=Math.min(image.getWidth(),(int)(bounds.right*sx)),bottom=Math.min(image.getHeight(),(int)(bounds.bottom*sy));
  int w=right-left,h=bottom-top;
  if(w<8||h<8)return;
  int[] src=new int[w*h];image.getPixels(src,0,w,left,top,w,h);
  int[] row=new int[w];
  int radius=Math.max(2,Math.min(18,Math.round(d*.025f)));
  int[] offsets={-2,-1,0,1,2};
  for(int y=2*radius;y<h-2*radius;y++){
   check();System.arraycopy(src,y*w,row,0,w);
   for(int x=2*radius;x<w-2*radius;x++){
    float px=left+x-cx,py=top+y-cy,u=(px*ax+py*ay)/d,v=(-px*ay+py*ax)/d;
    float cu=(Math.abs(u)-.52f)/.40f,cv=(v-.46f)/.37f;
    float cheek=HybridPixels.clamp((1-cu*cu-cv*cv)*3);
    float forehead=HybridPixels.clamp((1-u*u/.48f-(v+.52f)*(v+.52f)/.16f)*3);
    float chin=HybridPixels.clamp((1-u*u/.17f-(v-1.08f)*(v-1.08f)/.028f)*3);
    float mask=Math.max(chin,Math.max(cheek,forehead));
    if((v>-.30f&&v<.17f)||(v>.59f&&v<.94f&&Math.abs(u)<.50f))continue;if(mask<=0)continue;
    int c=src[y*w+x];float cr=HybridPixels.ch(c,16),cg=HybridPixels.ch(c,8),cb=HybridPixels.ch(c,0),cl=HybridPixels.lum(c);
    if(cr-cb<1||cr-cg< -5||cl<29)continue;
    float rr=0,gg=0,bb=0,n=0;
    for(int j:offsets)for(int k:offsets){
     if(Math.max(Math.abs(j),Math.abs(k))!=2)continue;
     int q=src[(y+j*radius)*w+x+k*radius];
     float r=HybridPixels.ch(q,16),g=HybridPixels.ch(q,8),bl=HybridPixels.ch(q,0);
     if(r-bl<1||r-g< -5||Math.abs(HybridPixels.lum(q)-cl)>52)continue;
     rr+=r;gg+=g;bb+=bl;n++;
    }
    if(n<5)continue;
    rr/=n;gg/=n;bb/=n;
    float delta=.299f*(rr-cr)+.587f*(gg-cg)+.114f*(bb-cb);
    float redness=(cr-cg)-(rr-gg);
    // Require an isolated anomaly surrounded by consistent skin on opposite sides.
    int votes=0;
    for(int j=-1;j<=1;j++)for(int k=-1;k<=1;k++){
     if(j<0||(j==0&&k<=0))continue;
     int q1=src[(y+j*radius*2)*w+x+k*radius*2],q2=src[(y-j*radius*2)*w+x-k*radius*2];
     float l1=HybridPixels.lum(q1),l2=HybridPixels.lum(q2);
     float c1=HybridPixels.ch(q1,16)-HybridPixels.ch(q1,8),c2=HybridPixels.ch(q2,16)-HybridPixels.ch(q2,8);
     if(Math.abs(l1-l2)<19&&Math.abs(c1-c2)<12&&((Math.min(l1,l2)-cl>4)||((cr-cg)-Math.max(c1,c2)>3)))votes++;
    }
    float spot=votes>=2?HybridPixels.clamp(Math.max((delta-2)/10,(redness-1)/8))*.95f:0;
    float smooth=.38f*HybridPixels.clamp((n-8)/6f)*HybridPixels.clamp(1-Math.abs(delta)/18f);
    float strength=mask*Math.max(spot,smooth);
    if(strength<=0)continue;
    row[x]=0xff000000|(Math.max(0,Math.min(255,Math.round(cr+(rr-cr)*strength)))<<16)|(Math.max(0,Math.min(255,Math.round(cg+(gg-cg)*strength)))<<8)|Math.max(0,Math.min(255,Math.round(cb+(bb-cb)*strength)));
   }
   image.setPixels(row,0,w,left,top+y,w,1);
  }
 }

 private boolean enhanceAlignedFaceCrop(Bitmap source,Matrix sourceAlign,Canvas destination,
                                        float eyeDistance,float boost,boolean useBsr)throws Exception{
  int edge=useBsr?Math.max(48,Math.min(192,Math.round(eyeDistance*4.1f)))
    :Math.max(112,Math.min(160,Math.round(eyeDistance*3f)));
  Bitmap input=Bitmap.createBitmap(edge,edge,Bitmap.Config.ARGB_8888);
  Bitmap refined=null;
  try {
   Canvas crop=new Canvas(input);
   crop.drawColor(Color.GRAY);
   Matrix align=new Matrix(sourceAlign);
   align.postScale(edge/512f,edge/512f);
   Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
   crop.drawBitmap(source,align,paint);
   status.show("Yüz ayrıntıları işleniyor");
   if(useBsr)sr=shared("bsrgan.onnx");
   refined=run(sr,input,false);
   paint.setAlpha(useBsr?Math.round(180+70*boost)
     :Math.round(178-56*HybridPixels.clamp((eyeDistance-70)/65)));
   destination.drawBitmap(refined,null,new Rect(0,0,512,512),paint);
   return true;
  } catch(OrtException|IOException error){
   check();
   android.util.Log.w("Revelyra","Local face upscale unavailable",error);
   return false;
  } finally {
   input.recycle();
   if(refined!=null)refined.recycle();
  }
 }

 private void retainDistantTexture(Bitmap detail,Bitmap face,float boost)throws IOException{
  // Recover fine edges from the dedicated upscale after the face model has smoothed them.
  int w=face.getWidth(),h=face.getHeight();
  int[] src=new int[w*h],restored=new int[w*h];
  detail.getPixels(src,0,w,0,0,w,h);
  face.getPixels(restored,0,w,0,0,w,h);
  int[] row=new int[w];
  int radius=3,vertical=radius*w;
  for(int y=radius;y<h-radius;y++){
   check();
   int start=y*w;
   System.arraycopy(restored,start,row,0,w);
   float v=(y-273)/160f;
   for(int x=radius;x<w-radius;x++){
    float u=(x-256)/168f;
    float weight=boost*HybridPixels.clamp((1-u*u-v*v)*2.3f);
    if(weight==0)continue;
    int i=start+x;
    float observed=HybridPixels.detailSignal(src[i],src[i-radius],src[i+radius],src[i-vertical],src[i+vertical]);
    float rendered=HybridPixels.detailSignal(restored[i],restored[i-radius],restored[i+radius],restored[i-vertical],restored[i+vertical]);
    row[x]=HybridPixels.retainDetail(restored[i],src[i],observed,rendered,weight);
   }
   face.setPixels(row,0,w,0,y,w,1);
  }
 }

 private static List<Face> detectFeatures(Bitmap probe,boolean contours)throws Exception{
  return detectFeatures(probe,contours,false);
 }
 private static List<Face> detectFeatures(Bitmap probe,boolean contours,boolean quick)throws Exception{
  FaceDetector detector=FaceDetection.getClient(new FaceDetectorOptions.Builder()
    .setPerformanceMode(quick?FaceDetectorOptions.PERFORMANCE_MODE_FAST:FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
    .setContourMode(contours?FaceDetectorOptions.CONTOUR_MODE_ALL:FaceDetectorOptions.CONTOUR_MODE_NONE)
    .setMinFaceSize(.04f).build());
  try{
   return Tasks.await(detector.process(InputImage.fromBitmap(probe,0)),30,TimeUnit.SECONDS);
  }finally{
   detector.close();
  }
 }

 private static boolean sameFace(Face landmarks,Face contours){
  if(contours==null)return false;
  Rect a=landmarks.getBoundingBox(),b=contours.getBoundingBox();
  return a.contains(b.centerX(),b.centerY())&&b.contains(a.centerX(),a.centerY());
 }

 static float facePipelineBoost(float sourceEyeDistance,float relativeSize,boolean groupForeground){
  float backgroundWeight=groupForeground?.84f:HybridPixels.clamp((.81f-relativeSize)/.43f);
  float detailConfidence=HybridPixels.clamp((sourceEyeDistance-MIN_SOURCE_EYE_DISTANCE)/15f);
  return backgroundWeight*detailConfidence;
 }

 static int faceOpacity(float sourceEyeDistance,float boost){
  float base=45+125*HybridPixels.clamp((90-sourceEyeDistance)/75);
  return Math.round(Math.min(195,Math.max(88,base+75*boost)));
 }

 private boolean retainDistantMouth(Face face,Bitmap crop,Matrix inverse,
                                     Bitmap image,Canvas output,float sx,float sy,float boost)throws IOException{
  FaceLandmark left=face.getLandmark(FaceLandmark.MOUTH_LEFT);
  FaceLandmark right=face.getLandmark(FaceLandmark.MOUTH_RIGHT);
  if(left==null||right==null)return false;
  PointF l=left.getPosition(),r=right.getPosition();
  if(l.x>r.x){PointF swap=l;l=r;r=swap;}
  float dx=(r.x-l.x)*sx,dy=(r.y-l.y)*sy;
  float width=(float)Math.hypot(dx,dy);
  if(width<8)return false;
  float axisX=dx/width,axisY=dy/width;
  float cx=(l.x+r.x)*sx*.5f,cy=(l.y+r.y)*sy*.5f;
  FaceLandmark bottom=face.getLandmark(FaceLandmark.MOUTH_BOTTOM);
  float depth=width*.13f;
  if(bottom!=null){
   PointF b=bottom.getPosition();
   depth=Math.max(0,(b.x*sx-cx)*-axisY+(b.y*sy-cy)*axisX);
  }
  cx-=axisY*depth*.20f;
  cy+=axisX*depth*.20f;
  float angle=(float)Math.toDegrees(Math.atan2(dy,dx));
  blendAlignedFeature(crop,inverse,output,cx,cy,width*.70f,Math.max(width*.26f,depth*1.55f),angle,
    new int[]{0xffffffff,0xf2ffffff,0x00ffffff},new float[]{0,.59f,1});
  int radius=Math.max(1,Math.min(3,Math.round(width/26f)));
  sharpenEllipse(image,cx,cy,width*.54f,Math.max(width*.18f,depth*1.10f),axisX,axisY,radius,.52f+.42f*boost,true);
  regularizeDistantSmile(image,output,cx,cy,width,depth,axisX,axisY,boost);
  return true;
 }

 private void regularizeDistantSmile(Bitmap image,Canvas output,float cx,float cy,float mouthWidth,
                                      float depth,float axisX,float axisY,float boost)throws IOException{
  check();
  int w=Math.round(mouthWidth*1.08f),h=Math.round(Math.max(mouthWidth*.49f,depth*2.20f));
  cx-=axisY*mouthWidth*.04f;
  cy+=axisX*mouthWidth*.04f;
  if(w<19||h<7)return;
  int sample=mouthWidth<80?2:1;
  w*=sample;
  h*=sample;
  Matrix toMouth=new Matrix();
  toMouth.setValues(new float[]{
    sample*axisX,sample*axisY,w*.5f-sample*(axisX*cx+axisY*cy),
    -sample*axisY,sample*axisX,h*.50f-sample*(-axisY*cx+axisX*cy),0,0,1
  });
  Matrix toImage=new Matrix();
  if(!toMouth.invert(toImage))return;
  Bitmap oral=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888),patch=null;
  try {
   Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
   new Canvas(oral).drawBitmap(image,toMouth,paint);
   int[] pixels=new int[w*h],changed=new int[w*h];
   oral.getPixels(pixels,0,w,0,0,w,h);
   if(!HybridPixels.regularizeUpperTeeth(pixels,changed,w,h,.67f+.27f*boost))return;
   patch=Bitmap.createBitmap(changed,w,h,Bitmap.Config.ARGB_8888);
   output.drawBitmap(patch,toImage,paint);
  }finally{
   oral.recycle();
   if(patch!=null)patch.recycle();
  }
 }

 // Copy the original mouth directly into output space, bypassing the 512 px face crop.
 void preserveMouth(Face face,Face contours,Bitmap source,Bitmap enhanced,Canvas output,float sx,float sy)throws IOException{
  FaceLandmark left=face.getLandmark(FaceLandmark.MOUTH_LEFT);
  FaceLandmark right=face.getLandmark(FaceLandmark.MOUTH_RIGHT);
  FaceLandmark bottom=face.getLandmark(FaceLandmark.MOUTH_BOTTOM);
  List<PointF> inner=contours==null?Collections.emptyList():Retouch.points(contours,FaceContour.LOWER_LIP_TOP,sx,sy);
  List<PointF> outer=contours==null?Collections.emptyList():Retouch.points(contours,FaceContour.LOWER_LIP_BOTTOM,sx,sy);
  if(left==null||right==null||bottom==null){
   softenLipContour(enhanced,inner,outer);
   return;
  }

  PointF l=left.getPosition(),r=right.getPosition(),b=bottom.getPosition();
  float dx=(r.x-l.x)*sx,dy=(r.y-l.y)*sy;
  float width=(float)Math.hypot(dx,dy);
  if(width<4)return;
  float nx=-dy/width,ny=dx/width;
  float cx=(l.x+r.x)*sx*.5f,cy=(l.y+r.y)*sy*.5f;
  float depth=(b.x*sx-cx)*nx+(b.y*sy-cy)*ny;
  cx+=nx*depth*.25f;
  cy+=ny*depth*.25f;
  float rx=width*.74f,ry=Math.max(width*.30f,Math.abs(depth)*1.65f);
  float angle=(float)Math.toDegrees(Math.atan2(dy,dx));
  blendOriginalFeature(source,output,cx,cy,rx,ry,angle,
   new int[]{0xffffffff,0xffffffff,0x00ffffff},new float[]{0,.80f,1});
  if(!softenLipContour(enhanced,inner,outer)){
   softenLowerLip(enhanced,b.x*sx,b.y*sy,dx/width,dy/width,width,depth);
  }
 }

 // Use the two lip edges so a tilted or asymmetric smile does not shift the repair area.
 boolean softenLipContour(Bitmap image,List<PointF> inner,List<PointF> outer)throws IOException{
  if(inner.size()<3||outer.size()<3)return false;
  inner.sort(Comparator.comparingDouble(point->point.x));
  outer.sort(Comparator.comparingDouble(point->point.x));
  float start=Math.max(inner.get(0).x,outer.get(0).x);
  float end=Math.min(inner.get(inner.size()-1).x,outer.get(outer.size()-1).x);
  if(end-start<24)return false;
  float minY=Float.POSITIVE_INFINITY,maxY=Float.NEGATIVE_INFINITY;
  for(PointF point:inner)minY=Math.min(minY,point.y);
  for(PointF point:outer)maxY=Math.max(maxY,point.y);
  int left=Math.max(0,(int)Math.ceil(start)),right=Math.min(image.getWidth(),(int)Math.floor(end));
  int top=Math.max(0,(int)Math.floor(minY)),bottom=Math.min(image.getHeight(),(int)Math.ceil(maxY));
  if(right-left<8||bottom-top<5)return false;
  int width=right-left,height=bottom-top;
  float[] upper=new float[width],lower=new float[width];
  for(int x=0;x<width;x++){
   upper[x]=contourY(inner,left+x+.5f)-top;
   lower[x]=contourY(outer,left+x+.5f)-top;
  }
  int[] pixels=new int[width*height],row=new int[width];
  image.getPixels(pixels,0,width,left,top,width,height);
  int radius=Math.max(2,Math.round((end-start)*.047f));
  for(int y=0;y<height;y++){
   check();
   System.arraycopy(pixels,y*width,row,0,width);
   for(int x=radius;x<width-radius;x++){
    float edge=Math.min(y+.5f-upper[x],lower[x]-y-.5f);
    int original=pixels[y*width+x];
    if(edge<1||!lipColor(original))continue;
    int tone=luma(original),red=0,green=0,blue=0,count=0,brighter=0,darker=0;
    for(int slope=-1;slope<=1;slope++){
     int offset=slope*(radius/2);
     int near=y-offset,far=y+offset;
     int aColumn=x-radius,bColumn=x+radius;
     if(near<0||near>=height||far<0||far>=height||
      near<upper[aColumn]+1||near>lower[aColumn]-1||far<upper[bColumn]+1||far>lower[bColumn]-1)continue;
     int a=pixels[near*width+aColumn],b=pixels[far*width+bColumn];
     if(!lipColor(a)||!lipColor(b))continue;
     int aDelta=luma(a)-tone,bDelta=luma(b)-tone;
     if(Math.abs(aDelta-bDelta)>46)continue;
     if(Math.min(aDelta,bDelta)>=5)brighter++;
     if(Math.max(aDelta,bDelta)<=-5)darker++;
     red+=((a>>16)&255)+((b>>16)&255);
     green+=((a>>8)&255)+((b>>8)&255);
     blue+=(a&255)+(b&255);
     count++;
    }
    if(Math.max(brighter,darker)<2||Math.min(brighter,darker)>0)continue;
    int rr=red/(2*count),gg=green/(2*count),bb=blue/(2*count);
    int estimate=0xff000000|(rr<<16)|(gg<<8)|bb;
    float weight=.96f*Math.min(1f,edge/Math.max(2,(lower[x]-upper[x])*.12f))
     *Math.min(1f,Math.abs(luma(estimate)-tone)/14f);
    row[x]=(original&0xff000000)|(mix((original>>16)&255,rr,weight)<<16)
     |(mix((original>>8)&255,gg,weight)<<8)|mix(original&255,bb,weight);
   }
   image.setPixels(row,0,width,left,top+y,width,1);
  }
  return true;
 }

 static float contourY(List<PointF> edge,float x){
  for(int i=1;i<edge.size();i++){
   PointF a=edge.get(i-1),b=edge.get(i);
   if(x<=b.x&&b.x>a.x)return a.y+(b.y-a.y)*(x-a.x)/(b.x-a.x);
  }
  return edge.get(edge.size()-1).y;
 }

 // Fade small tonal outliers inside the lower lip using matching pixels on both sides.
 void softenLowerLip(Bitmap image,float x,float y,float axisX,float axisY,float mouthWidth,float depth)throws IOException{
  if(mouthWidth<32||Math.abs(depth)<mouthWidth*.045f)return;
  float downX=-axisY*Math.signum(depth),downY=axisX*Math.signum(depth);
  float lipDepth=Math.abs(depth);
  float cx=x-downX*lipDepth*.36f,cy=y-downY*lipDepth*.36f;
  float rx=mouthWidth*.37f,ry=lipDepth*.43f;
  int radius=Math.max(1,Math.min(Math.round(mouthWidth*.043f),Math.round(lipDepth*.22f)));
  int extent=(int)Math.ceil(Math.hypot(rx,ry))+radius+1;
  int left=Math.max(0,(int)cx-extent),top=Math.max(0,(int)cy-extent);
  int right=Math.min(image.getWidth(),(int)cx+extent+1),bottom=Math.min(image.getHeight(),(int)cy+extent+1);
  if(right-left<=2*radius||bottom-top<=2*radius)return;
  int width=right-left,height=bottom-top;
  int[] pixels=new int[width*height],row=new int[width];
  image.getPixels(pixels,0,width,left,top,width,height);
  int[] offsets={radius,radius*width,radius*(width-1),radius*(width+1)};
  for(int py=radius;py<height-radius;py++){
   check();
   System.arraycopy(pixels,py*width,row,0,width);
   for(int px=radius;px<width-radius;px++){
    float dx=left+px+.5f-cx,dy=top+py+.5f-cy;
    float along=(dx*axisX+dy*axisY)/rx,across=(dx*downX+dy*downY)/ry;
    float distance=along*along+across*across;
    if(distance>=1)continue;
    int index=py*width+px,original=pixels[index],tone=luma(original);
    if(!lipColor(original))continue;
    int red=0,green=0,blue=0,count=0,brightPairs=0,darkPairs=0;
    for(int offset:offsets){
     int a=pixels[index-offset],b=pixels[index+offset];
     // Reject teeth, skin and the dark mouth opening as replacement samples.
     if(!lipColor(a)||!lipColor(b)||Math.abs(luma(a)-luma(b))>28)continue;
     int delta=(luma(a)+luma(b))/2-tone;
     if(delta>=5)brightPairs++;
     if(delta<=-5)darkPairs++;
     red+=((a>>16)&255)+((b>>16)&255);
     green+=((a>>8)&255)+((b>>8)&255);
     blue+=(a&255)+(b&255);
     count++;
    }
    if(Math.max(brightPairs,darkPairs)<2||Math.min(brightPairs,darkPairs)>0)continue;
    int estimate=0xff000000|((red/(2*count))<<16)|((green/(2*count))<<8)|(blue/(2*count));
    float contrast=Math.abs(luma(estimate)-tone);
    float weight=.92f*Math.min(1f,(1-distance)*3)*Math.min(1f,contrast/16f);
    row[px]=(original&0xff000000)|(mix((original>>16)&255,red/(2*count),weight)<<16)
     |(mix((original>>8)&255,green/(2*count),weight)<<8)|mix(original&255,blue/(2*count),weight);
   }
   image.setPixels(row,0,width,left,top+py,width,1);
  }
 }

 static boolean lipColor(int pixel){
  int red=(pixel>>16)&255,green=(pixel>>8)&255,blue=pixel&255;
  int tone=luma(pixel);
  return tone>=55&&tone<=215&&red-green>=32&&red-blue>=28;
 }

 void preserveEyes(Face face,Face contours,Bitmap source,Bitmap enhanced,Canvas output,float sx,float sy,float detailBoost,boolean singlePortrait)throws IOException{
  FaceLandmark left=face.getLandmark(FaceLandmark.LEFT_EYE);
  FaceLandmark right=face.getLandmark(FaceLandmark.RIGHT_EYE);
  if(left==null||right==null)return;

  PointF l=left.getPosition(),r=right.getPosition();
  float dx=(r.x-l.x)*sx,dy=(r.y-l.y)*sy;
  float distance=(float)Math.hypot(dx,dy);
  if(distance<8)return;
  float unitX=dx/distance,unitY=dy/distance;
  float sourceDistance=(float)Math.hypot(dx*source.getWidth()/enhanced.getWidth(),
    dy*source.getHeight()/enhanced.getHeight());
  if(singlePortrait&&sourceDistance>=66f){
   preserveCloseEye(source,enhanced,output,contours,FaceContour.LEFT_EYE,l.x*sx,l.y*sy,distance,unitX,unitY,sx,sy);
   preserveCloseEye(source,enhanced,output,contours,FaceContour.RIGHT_EYE,r.x*sx,r.y*sy,distance,unitX,unitY,sx,sy);
   return;
  }
  float angle=(float)Math.toDegrees(Math.atan2(dy,dx));
  // Keep the iris close to the source and gradually blend the eyelids into the restored face.
  float rx=distance*.25f,ry=distance*.15f;
  float direction=dx<0?-1f:1f;
  float axisX=dx/distance*direction,axisY=dy/distance*direction;
  restoreEyelidShadows(source,enhanced,output,l.x*sx,l.y*sy,distance,axisX,axisY,1-.75f*detailBoost);
  restoreEyelidShadows(source,enhanced,output,r.x*sx,r.y*sy,distance,axisX,axisY,1-.75f*detailBoost);
  int[] colors={0xf5ffffff,0xeaffffff,0x8cffffff,0x31ffffff,0x0cffffff,0x00ffffff};
  for(int i=0;i<colors.length;i++){
   int alpha=Math.round((colors[i]>>>24)*(1-.73f*detailBoost));
   colors[i]=(colors[i]&0x00ffffff)|(alpha<<24);
  }
  float[] stops={0,.23f,.44f,.64f,.84f,1};
  blendOriginalFeature(source,output,l.x*sx,l.y*sy,rx,ry,angle,colors,stops);
  blendOriginalFeature(source,output,r.x*sx,r.y*sy,rx,ry,angle,colors,stops);
  if(detailBoost>.05f)
   sharpenDistantEyes(enhanced,(l.x+r.x)*sx*.5f,(l.y+r.y)*sy*.5f,distance,axisX,axisY,detailBoost);
 }

 private void preserveCloseEye(Bitmap source,Bitmap enhanced,Canvas output,Face contours,int type,float cx,float cy,
                               float distance,float axisX,float axisY,float sx,float sy)throws IOException{
  float rx=distance*.34f,ry=distance*.22f;
  float upperEdge=-distance*.047f,lowerEdge=distance*.052f;
  List<PointF> eye=contours==null?Collections.emptyList():Retouch.points(contours,type,sx,sy);
  if(eye.size()>=6){
   float lowX=0,highX=0,lowY=0,highY=0;
   for(PointF point:eye){
    float dx=point.x-cx,dy=point.y-cy;
    float x=dx*axisX+dy*axisY,y=-dx*axisY+dy*axisX;
    lowX=Math.min(lowX,x);highX=Math.max(highX,x);
    lowY=Math.min(lowY,y);highY=Math.max(highY,y);
   }
   if(highX-lowX>=distance*.20f&&highX-lowX<=distance*.64f){
    float offsetX=(lowX+highX)*.5f,offsetY=(lowY+highY)*.5f-distance*.016f;
    cx+=axisX*offsetX-axisY*offsetY;
    cy+=axisY*offsetX+axisX*offsetY;
    upperEdge=lowY-offsetY;
    lowerEdge=highY-offsetY;
    rx=Math.min(distance*.40f,(highX-lowX)*.5f+distance*.095f);
    ry=Math.min(distance*.29f,Math.max(ry,(highY-lowY)*.5f+distance*.145f));
   }
  }
  float angle=(float)Math.toDegrees(Math.atan2(axisY,axisX));
  blendOriginalFeature(source,output,cx,cy,rx,ry,angle,
    new int[]{0xffffffff,0xffffffff,0xe8ffffff,0x00ffffff},new float[]{0,.58f,.77f,1});
  harmonizeEyeSkin(enhanced,cx,cy,distance,axisX,axisY,rx,upperEdge,lowerEdge,eye);
 }

 private static float[][] eyelidProfile(List<PointF> eye,float cx,float cy,float rx,
                                        float axisX,float axisY,float top,float bottom){
  int steps=33;
  float[][] edges={new float[steps],new float[steps]};
  Arrays.fill(edges[0],top);
  Arrays.fill(edges[1],bottom);
  if(eye.size()<6)return edges;
  float[] px=new float[eye.size()],py=new float[eye.size()];
  for(int i=0;i<eye.size();i++){
   float dx=eye.get(i).x-cx,dy=eye.get(i).y-cy;
   px[i]=dx*axisX+dy*axisY;
   py[i]=-dx*axisY+dy*axisX;
  }
  int first=steps,last=-1;
  for(int bin=0;bin<steps;bin++){
   float x=(2f*bin/(steps-1)-1)*rx;
   float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;
   for(int i=0,j=eye.size()-1;i<eye.size();j=i++){
    if((px[i]>x)==(px[j]>x))continue;
    float y=py[i]+(py[j]-py[i])*(x-px[i])/(px[j]-px[i]);
    lo=Math.min(lo,y);
    hi=Math.max(hi,y);
   }
   if(lo<hi){
    edges[0][bin]=lo;
    edges[1][bin]=hi;
    first=Math.min(first,bin);
    last=bin;
   }
  }
  if(last<0)return edges;
  for(int bin=0;bin<steps;bin++){
   int nearest=Math.max(first,Math.min(last,bin));
   if(nearest==bin)continue;
   float edgeWeight=HybridPixels.clamp(1-Math.abs(nearest-bin)/5f);
   edges[0][bin]=top+(edges[0][nearest]-top)*edgeWeight;
   edges[1][bin]=bottom+(edges[1][nearest]-bottom)*edgeWeight;
  }
  return edges;
 }

 private void harmonizeEyeSkin(Bitmap image,float cx,float cy,float distance,float axisX,float axisY,
                               float rx,float upperEdge,float lowerEdge,List<PointF> eye)throws IOException{
  float sampleTop=Math.max(distance*.28f,lowerEdge+distance*.17f);
  float sampleBottom=sampleTop+distance*.14f;
  float extent=(float)Math.hypot(rx,sampleBottom)+2;
  int left=Math.max(0,(int)Math.floor(cx-extent)),top=Math.max(0,(int)Math.floor(cy-extent));
  int right=Math.min(image.getWidth(),(int)Math.ceil(cx+extent));
  int bottom=Math.min(image.getHeight(),(int)Math.ceil(cy+extent));
  int w=right-left,h=bottom-top;
  if(w<=0||h<=0)return;
  int[] pixels=new int[w*h];
  image.getPixels(pixels,0,w,left,top,w,h);
  float[][] cheek=new float[3][4];
  for(int y=0;y<h;y+=2){
   for(int x=0;x<w;x+=2){
    float dx=left+x+.5f-cx,dy=top+y+.5f-cy;
    float u=(dx*axisX+dy*axisY)/rx,v=-dx*axisY+dy*axisX;
    if(Math.abs(u)>.91f||v<sampleTop||v>sampleBottom)continue;
    int c=pixels[y*w+x];
    float rg=HybridPixels.ch(c,16)-HybridPixels.ch(c,8);
    float bg=HybridPixels.ch(c,0)-HybridPixels.ch(c,8);
    float light=HybridPixels.lum(c);
    if(rg<5||rg>85||light<55||light>245||bg>12)continue;
    int slice=u<-.30f?0:u>.30f?2:1;
    float[] reference=cheek[slice];
    reference[0]+=rg;
    reference[1]+=bg;
    reference[2]+=light;
    reference[3]++;
   }
  }
  float count=cheek[0][3]+cheek[1][3]+cheek[2][3];
  if(count<12)return;
  for(int channel=0;channel<3;channel++){
   float fallback=(cheek[0][channel]+cheek[1][channel]+cheek[2][channel])/count;
   for(float[] reference:cheek)reference[channel]=reference[3]>=12?reference[channel]/reference[3]:fallback;
  }

  float[][] profile=eyelidProfile(eye,cx,cy,rx,axisX,axisY,upperEdge,lowerEdge);
  int radius=Math.max(1,Math.min(8,Math.round(distance*.030f)));
  int[] result=pixels.clone();
  for(int y=radius;y<h-radius;y++){
   check();
   for(int x=radius;x<w-radius;x++){
    float dx=left+x+.5f-cx,dy=top+y+.5f-cy;
    float u=(dx*axisX+dy*axisY)/rx,v=-dx*axisY+dy*axisX;
    if(Math.abs(u)>=1)continue;
    float lateral=HybridPixels.clamp((1-u*u)*3.25f);
    float position=(u+1)*(profile[0].length-1)*.5f;
    int bin=Math.min(profile[0].length-2,(int)position);
    float part=position-bin;
    float upper=profile[0][bin]+(profile[0][bin+1]-profile[0][bin])*part;
    float lower=profile[1][bin]+(profile[1][bin+1]-profile[1][bin])*part;
    float upperStart=Math.max(distance*.019f,-upper+distance*.007f);
    float lowerStart=Math.max(distance*.022f,lower+distance*.007f);
    float weight=lateral*HybridPixels.eyeSkinBand(v,distance,upperStart,lowerStart);
    if(weight<=0)continue;
    float slice=2*HybridPixels.clamp((u+.60f)/1.20f);
    int first=Math.min(1,(int)slice);
    float fraction=slice-first;
    float[] a=cheek[first],b=cheek[first+1];
    float referenceRed=a[0]+(b[0]-a[0])*fraction;
    float referenceBlue=a[1]+(b[1]-a[1])*fraction;
    float referenceLight=a[2]+(b[2]-a[2])*fraction;
    int i=y*w+x,vertical=radius*w;
    float localLight=(2*HybridPixels.lum(pixels[i])+HybridPixels.lum(pixels[i-radius])
      +HybridPixels.lum(pixels[i+radius])+HybridPixels.lum(pixels[i-vertical])
      +HybridPixels.lum(pixels[i+vertical]))/6f;
    result[i]=HybridPixels.matchEyeSkin(pixels[i],referenceRed,referenceBlue,referenceLight,localLight,weight,v>=0);
   }
  }
  image.setPixels(result,0,w,left,top,w,h);
 }

 private void sharpenDistantEyes(Bitmap image,float cx,float cy,float distance,float axisX,float axisY,float boost)throws IOException{
  float rx=distance*.79f,ry=distance*.29f;
  cx+=axisY*distance*.08f;
  cy-=axisX*distance*.08f;
  int radius=Math.max(1,Math.min(4,Math.round(distance/30f)));
  sharpenEllipse(image,cx,cy,rx,ry,axisX,axisY,radius,HybridPixels.clamp(.43f+.65f*boost),false);
 }

 private void sharpenEllipse(Bitmap image,float cx,float cy,float rx,float ry,float axisX,float axisY,
                             int radius,float strength,boolean protectTeeth)throws IOException{
  float extent=(float)Math.hypot(rx,ry)+radius;
  int left=Math.max(0,(int)Math.floor(cx-extent)),top=Math.max(0,(int)Math.floor(cy-extent));
  int right=Math.min(image.getWidth(),(int)Math.ceil(cx+extent));
  int bottom=Math.min(image.getHeight(),(int)Math.ceil(cy+extent));
  int width=right-left,height=bottom-top;
  if(width<=2*radius||height<=2*radius)return;
  int[] pixels=new int[width*height];
  image.getPixels(pixels,0,width,left,top,width,height);
  int[] result=pixels.clone();
  int vertical=radius*width;
  for(int y=radius;y<height-radius;y++){
   check();
   for(int x=radius;x<width-radius;x++){
    float dx=left+x+.5f-cx,dy=top+y+.5f-cy;
    float u=(dx*axisX+dy*axisY)/rx,v=(-dx*axisY+dy*axisX)/ry;
    float feather=HybridPixels.clamp((1-u*u-v*v)*2.2f);
    if(feather==0)continue;
    int i=y*width+x;
    int center=pixels[i],a=pixels[i-radius],b=pixels[i+radius],c=pixels[i-vertical],d=pixels[i+vertical];
    float weight=feather*strength;
    result[i]=protectTeeth?HybridPixels.sharpenMouthFeature(center,a,b,c,d,weight)
      :HybridPixels.sharpenFeature(center,a,b,c,d,weight);
   }
  }
  image.setPixels(result,0,width,left,top,width,height);
 }
 // Correct new dark spill around the upper lid without softening unchanged skin.
 void restoreEyelidShadows(Bitmap source,Bitmap enhanced,Canvas output,float cx,float cy,float distance,float axisX,float axisY,float strength)throws IOException{
  float lidOffset=distance*.075f;
  cx+=axisY*lidOffset;
  cy-=axisX*lidOffset;
  float rx=distance*.30f,ry=distance*.18f;
  float extent=(float)Math.hypot(rx,ry)+1;
  int left=Math.max(0,(int)Math.floor(cx-extent)),top=Math.max(0,(int)Math.floor(cy-extent));
  int right=Math.min(enhanced.getWidth(),(int)Math.ceil(cx+extent)),bottom=Math.min(enhanced.getHeight(),(int)Math.ceil(cy+extent));
  if(left>=right||top>=bottom)return;
  int width=right-left,height=bottom-top;
  Bitmap region=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
  try{
   Canvas original=new Canvas(region);
   original.translate(-left,-top);
   Paint sampling=new Paint(Paint.FILTER_BITMAP_FLAG);
   original.drawBitmap(source,null,new Rect(0,0,enhanced.getWidth(),enhanced.getHeight()),sampling);
   int[] originalRow=new int[width],enhancedRow=new int[width];
   for(int row=0;row<height;row++){
    check();
    region.getPixels(originalRow,0,width,0,row,width,1);
    enhanced.getPixels(enhancedRow,0,width,left,top+row,width,1);
    float dy=top+row+.5f-cy;
    for(int col=0;col<width;col++){
     float dx=left+col+.5f-cx;
     float u=(dx*axisX+dy*axisY)/rx,v=(-dx*axisY+dy*axisX)/ry;
     float edge=HybridPixels.clamp((1f-u*u-v*v)/.40f);
     int pixel=originalRow[col];
     float darkness=HybridPixels.lum(pixel)-HybridPixels.lum(enhancedRow[col]);
     float spill=HybridPixels.clamp((darkness-4f)/15f);
     int alpha=Math.round(((pixel>>>24)&255)*edge*spill*strength);
     originalRow[col]=(pixel&0x00ffffff)|(alpha<<24);
    }
    region.setPixels(originalRow,0,width,0,row,width,1);
   }
   output.drawBitmap(region,left,top,null);
  }finally{region.recycle();}
 }
 void blendOriginalFeature(Bitmap source,Canvas output,float cx,float cy,float rx,float ry,float angle,int[] colors,float[] stops){
  blendAlignedFeature(source,null,output,cx,cy,rx,ry,angle,colors,stops);
 }

 private void blendAlignedFeature(Bitmap source,Matrix transform,Canvas output,float cx,float cy,
                                  float rx,float ry,float angle,int[] colors,float[] stops){
  float extent=(float)Math.hypot(rx,ry)+1;
  RectF bounds=new RectF(cx-extent,cy-extent,cx+extent,cy+extent);
  int width=output.getWidth(),height=output.getHeight();
  if(!bounds.intersect(0,0,width,height))return;

  Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  int layer=output.saveLayer(bounds,null);
  try{
   output.clipRect(bounds);
   if(transform==null)output.drawBitmap(source,null,new Rect(0,0,width,height),paint);
   else output.drawBitmap(source,transform,paint);
   RadialGradient mask=new RadialGradient(0,0,1,colors,stops,Shader.TileMode.CLAMP);
   Matrix shape=new Matrix();
   shape.setScale(rx,ry);
   shape.postRotate(angle);
   shape.postTranslate(cx,cy);
   mask.setLocalMatrix(shape);
   paint.setShader(mask);
   paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
   output.drawRect(bounds,paint);
  }finally{
   output.restoreToCount(layer);
  }
 }
 void preserveTexture(Bitmap src,Bitmap out)throws IOException{
 int w=out.getWidth(),h=out.getHeight();Bitmap ref=scale(src,w,h);
 int[] a=new int[w],b=new int[w];try{for(int y=0;y<h;y++){check();ref.getPixels(a,0,w,0,y,w,1);out.getPixels(b,0,w,0,y,w,1);
 for(int x=0;x<w;x++){int c=a[x];float dark=Math.max(0,Math.min(1,(105-luma(c))/75f));float t=.65f*dark;b[x]=0xff000000|(mix((b[x]>>16)&255,(c>>16)&255,t)<<16)|(mix((b[x]>>8)&255,(c>>8)&255,t)<<8)|mix(b[x]&255,c&255,t);}
 out.setPixels(b,0,w,0,y,w,1);}}finally{if(ref!=src)ref.recycle();}}
 static float detailScore(Bitmap src){int w=src.getWidth(),h=src.getHeight(),step=Math.max(1,Math.min(w,h)/128);long sum=0,n=0;for(int y=step;y<h;y+=step)for(int x=step;x<w;x+=step){int v=luma(src.getPixel(x,y));sum+=Math.abs(v-luma(src.getPixel(x-step,y)))+Math.abs(v-luma(src.getPixel(x,y-step)));n+=2;}return n==0?0:sum/(float)n;}
static int luma(int c){return (77*((c>>16)&255)+150*((c>>8)&255)+29*(c&255))>>8;}
 static int mix(int a,int b,float weight){return Math.round(a+(b-a)*weight);}
 public void close(){face=null;sr=null;}
}
