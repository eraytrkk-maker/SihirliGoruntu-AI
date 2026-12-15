package com.sihirli.offline;
final class HybridPixels {
 static float clamp(float x){return Math.max(0,Math.min(1,x));}
 static int ch(int c,int s){return (c>>s)&255;}
 static float lum(int c){return .299f*ch(c,16)+.587f*ch(c,8)+.114f*ch(c,0);}
 static int rgb(float r,float g,float b){return 0xff000000|(Math.round(255*clamp(r/255))<<16)|(Math.round(255*clamp(g/255))<<8)|Math.round(255*clamp(b/255));}
 static int mix(int a,int b,float t){return rgb(ch(a,16)+(ch(b,16)-ch(a,16))*t,ch(a,8)+(ch(b,8)-ch(a,8))*t,ch(a,0)+(ch(b,0)-ch(a,0))*t);}
 static boolean useHeavy(int w,int h,float edge){return Math.max(w,h)<=480 && edge<9f;}
 static boolean needsFace(int eyeDistance,float edge){return eyeDistance<100 || edge<5f;}
 static float faceWeight(float x,float y,int original){float dx=(x-256)/127f,dy=(y-266)/86f;float oval=clamp((1-dx*dx-dy*dy)*2.5f);float r=ch(original,16),g=ch(original,8),b=ch(original,0);float skin=clamp((r-b+7)/23)*clamp((r-g+8)/16)*clamp((lum(original)-45)/45);return .65f*oval*skin;}
 private static float enamelWeight(int color){
  float light=lum(color),red=ch(color,16)-ch(color,8),warm=ch(color,8)-ch(color,0);
  return clamp((light-93)/34)*clamp((37-red)/17)
    *clamp((2.5f*warm+20-red)/12)*clamp((warm+9)/10);
 }

 static boolean whitenRegion(int[] pixels,int[] mask,int[] output,int width,int height,int percent,int upperReach){
  float strength=clamp(percent/100f);
  if(strength==0)return false;
  float[] enamel=new float[pixels.length];
  // Extend into contiguous pale enamel immediately above the detected lip edge.
  // Leave the lower lip and dark gaps outside the mask.
  for(int x=0;x<width;x++){
   int distance=upperReach+1;
   for(int y=height-1;y>=0;y--){
    int i=y*width+x;
    int pixel=pixels[i],rgba=mask[i];
    float tone=enamelWeight(pixel);
    float coverage=(rgba>>>24)/255f*ch(rgba,16)/255f;
    float search=(rgba>>>24)/255f*(1-ch(rgba,16)/255f);
    float light=lum(pixel),red=ch(pixel,16)-ch(pixel,8);
    float extra=search*clamp((light-124)/43)*clamp((30-red)/12)*clamp((tone-.62f)/.25f);
    if(coverage>.58f&&tone>.55f)distance=0;
    else if(tone<.65f)distance=upperReach+1;
    else distance=Math.min(upperReach+1,distance+1);
    float spill=.66f*clamp((upperReach+1-distance)/(float)(upperReach+1));
    enamel[i]=tone*Math.max(coverage,Math.max(spill,extra*.92f));
   }
  }
  int radius=Math.max(1,Math.min(2,width/95));
  boolean changed=false;
  for(int y=0;y<height;y++){
   for(int x=0;x<width;x++){
    int i=y*width+x,c=pixels[i];
    if(enamel[i]<=0)continue;
    float nearby=0;
    for(int dy=-radius;dy<=radius;dy+=radius){
     for(int dx=-radius;dx<=radius;dx+=radius){
      if((dx!=0||dy!=0)&&x+dx>=0&&x+dx<width&&y+dy>=0&&y+dy<height)
       nearby+=enamel[(y+dy)*width+x+dx];
     }
    }
    float amount=strength*enamel[i]*clamp((nearby-.65f)/2.75f);
    if(amount<=0)continue;
    float light=lum(c),max=Math.max(ch(c,16),Math.max(ch(c,8),ch(c,0)));
    float lift=Math.min(24,Math.max(0,241-light)*.34f)*amount;
    // Move all three channels toward the same tone so whitening cannot increase yellow chroma.
    float neutral=Math.min(255,light+Math.min(lift,Math.max(0,255-max)*.7f));
    int white=mix(c,rgb(neutral,neutral,neutral),.89f*amount);
    output[i]=white;
    changed|=white!=c;
   }
  }
  return changed;
 }

 private static boolean visibleEnamel(int pixel){
  int red=ch(pixel,16)-ch(pixel,8);
  return lum(pixel)>=121&&red<33&&enamelWeight(pixel)>.69f;
 }

 private static boolean mouthShadow(int pixel){
  return (pixel>>>24)!=0&&lum(pixel)<119&&ch(pixel,16)-ch(pixel,8)<31;
 }

 private static void findShadedEnamel(int[] pixels,int w,int h,int x,int[] starts,int[] edges,int[] floors){
  int peakStart=Math.max(2,Math.round(h*.31f)),peakEnd=Math.min(h-3,Math.round(h*.86f));
  int peak=peakStart;
  float highlight=0;
  for(int y=peakStart;y<=peakEnd;y++){
   float light=lum(pixels[y*w+x]);
   if(light>highlight){highlight=light;peak=y;}
  }
  int pixel=pixels[peak*w+x],red=ch(pixel,16)-ch(pixel,8);
  if(highlight<142||red>=51)return;
  float above=highlight,below=highlight;
  for(int y=Math.max(0,peak-h/2);y<peak-2;y++)above=Math.min(above,lum(pixels[y*w+x]));
  for(int y=peak+2;y<h;y++)below=Math.min(below,lum(pixels[y*w+x]));
  float contrast=Math.min(highlight-above,highlight-below);
  if(highlight-above<24||contrast<17)return;
  float boundary=highlight-Math.max(12,contrast*.60f);
  int top=peak,edge=peak+1;
  while(top>0&&lum(pixels[(top-1)*w+x])>=boundary)top--;
  while(edge<h&&lum(pixels[edge*w+x])>=boundary)edge++;
  if(edge-top<3||edge>=h-1||top<2)return;
  int floor=edge+1;
  while(floor<h&&lum(pixels[floor*w+x])<boundary)floor++;
  starts[x]=top;
  edges[x]=edge;
  floors[x]=floor;
 }

 static boolean regularizeUpperTeeth(int[] pixels,int[] patch,int w,int h,float strength){
  int[] starts=new int[w],edges=new int[w],floors=new int[w];
  int maxStart=(int)(h*.58f);
  for(int x=0;x<w;x++){
   int y=Math.max(1,Math.round(h*.11f));
   while(y<maxStart&&!visibleEnamel(pixels[y*w+x]))y++;
   int top=y;
   while(y<h&&visibleEnamel(pixels[y*w+x]))y++;
   if(top>=maxStart||y-top<3||y>=h||!mouthShadow(pixels[y*w+x])){
    findShadedEnamel(pixels,w,h,x,starts,edges,floors);
    continue;
   }
   starts[x]=top;
   edges[x]=y;
   while(y<h&&mouthShadow(pixels[y*w+x]))y++;
   floors[x]=y;
  }

  float[] shifts=new float[w];
  int reach=Math.max(4,Math.min(20,Math.round(w*.13f)));
  for(int x=reach;x<w-reach;x++){
   int edge=edges[x];
   if(edge==0)continue;
   int depth=edge-starts[x];
   float sum=0,min=Float.MAX_VALUE,max=-Float.MAX_VALUE;
   int n=0;
   for(int dx=Math.max(2,reach/3);dx<=reach;dx++){
    int l=edges[x-dx],r=edges[x+dx];
    if(l==0||r==0||Math.abs(l-r)>depth*.85f)continue;
    float midpoint=(l+r)*.5f;
    sum+=midpoint;
    min=Math.min(min,midpoint);
    max=Math.max(max,midpoint);
    n++;
   }
   if(n<2||max-min>Math.max(2.5f,depth*.30f))continue;
   float target=sum/n-edge;
   if(Math.abs(target)>depth*.55f)continue;
   float cap=Math.min(5.5f,depth*.25f);
   shifts[x]=Math.max(-cap,Math.min(Math.min(cap,floors[x]-edge-.5f),target*strength));
  }

  boolean changed=false;
  for(int x=1;x<w-1;x++){
   int edge=edges[x];
   if(edge==0||shifts[x]==0||shifts[x-1]==0&&shifts[x+1]==0)continue;
   float shift=(shifts[x-1]+2*shifts[x]+shifts[x+1])*.25f;
   if(Math.abs(shift)<.42f)continue;
   int top=starts[x],floor=floors[x];
   int band=Math.min(9,Math.max(3,(edge-top)*2/3));
   int begin=Math.max(top+1,edge-band);
   for(int y=begin;y<Math.min(floor-1,edge+band);y++){
    float weight=clamp(1-Math.abs(y-(edge-.5f))/band);
    float sourceY=y-shift*weight;
    int lo=(int)Math.floor(sourceY),hi=(int)Math.ceil(sourceY);
    if(lo<top||hi>=floor)continue;
    int i=y*w+x;
    int adjusted=mix(pixels[lo*w+x],pixels[hi*w+x],sourceY-lo);
    if(adjusted==pixels[i])continue;
    patch[i]=adjusted;
    changed=true;
   }
  }
  return changed;
 }

 static float eyeSkinBand(float dy,float distance,float upperStart,float lowerStart){
  float start=dy>=0?lowerStart:upperStart;
  float width=distance*(dy>=0?.286f:.136f);
  float position=(Math.abs(dy)-start)/width;
  return clamp(position*8)*clamp((1-position)*3.05f);
 }

 static int matchEyeSkin(int color,float referenceRed,float referenceBlue,float referenceLight,
                         float localLight,float weight,boolean lowerLid){
  float r=ch(color,16),g=ch(color,8),b=ch(color,0),light=lum(color);
  float rg=r-g,bg=b-g;
  float skin=clamp((rg+3)/12)*clamp((light-40)/35)
    *clamp((249-light)/22)*clamp((r-b+14)/22);
  if(skin<=0||weight<=0)return color;
  float amount=weight*skin;
  float blueExcess=Math.max(0,Math.min(65,bg-referenceBlue));
  float db=-blueExcess*amount*.96f;
  float dr=Math.max(-15,Math.min(15,referenceRed-rg))*(lowerLid?.87f:.56f)*amount;
  // Correct the broad shadow using local brightness so fine texture and creases remain visible.
  float difference=referenceLight-localLight-(lowerLid?1.0f:10f);
  float shadow=Math.max(0,lowerLid?Math.min(62,difference*.98f):Math.min(14,difference*.32f));
  float dg=shadow*amount-.299f*dr-.114f*db;
  return rgb(r+dr+dg,g+dg,b+db+dg);
 }

 static float detailSignal(int center,int left,int right,int top,int bottom){
  return lum(center)-(lum(left)+lum(right)+lum(top)+lum(bottom))*.25f;
 }

 static int retainDetail(int restored,int observed,float sourceDetail,float faceDetail,float weight){
  if(weight<=0||Math.abs(sourceDetail)<=Math.abs(faceDetail)||sourceDetail*faceDetail<-8)return restored;
  float agreement=clamp((40-Math.abs(lum(observed)-lum(restored)))/28);
  float delta=Math.copySign(Math.min(22,Math.abs(sourceDetail)-Math.abs(faceDetail)),sourceDetail)*weight*agreement;
  if(Math.abs(delta)<.5f)return restored;
  return rgb(ch(restored,16)+delta,ch(restored,8)+delta,ch(restored,0)+delta);
 }

 static int sharpenMouthFeature(int center,int left,int right,int top,int bottom,float weight){
  // Adding contrast on both sides of an enamel boundary creates a bright rim and a dark gap.
  float adjacent=Math.max(Math.max(enamelWeight(left),enamelWeight(right)),
    Math.max(enamelWeight(top),enamelWeight(bottom)));
  float enamel=Math.max(enamelWeight(center),adjacent*.92f);
  return sharpenFeature(center,left,right,top,bottom,weight*(1-.90f*enamel));
 }

 static int sharpenFeature(int center,int left,int right,int top,int bottom,float weight){
  float detail=detailSignal(center,left,right,top,bottom);
  float magnitude=Math.abs(detail);
  float delta=Math.copySign(Math.min(17,Math.max(0,magnitude-1.75f)*.95f),detail)*weight;
  if(Math.abs(delta)<.5f)return center;
  return rgb(ch(center,16)+delta,ch(center,8)+delta,ch(center,0)+delta);
 }
}
