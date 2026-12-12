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
 static float toothConfidence(int c){
  float r=ch(c,16),g=ch(c,8),b=ch(c,0),y=lum(c);
  return clamp((y-60)/55)*clamp((40-(r-g))/20)*clamp((105-(r-b))/42)*clamp((g-b+22)/22);
 }
 static int whiten(int c,int percent,float mask){
  float slider=clamp(percent/100f);
  // Give low presets more effect without applying a hard minimum.
  float strength=slider*(2-slider);
  float amount=strength*clamp(mask)*toothConfidence(c);
  if(amount<=0)return c;
  float r=ch(c,16),g=ch(c,8),b=ch(c,0),y=lum(c);
  float yellow=Math.max(0,(r+g)*.5f-b);
  float yellowCorrection=Math.min(65,yellow)*amount;
  float redCorrection=Math.min(18,Math.max(0,r-g))*.65f*amount;
  float lift=Math.min(40,Math.max(0,246-y)*.65f)*amount;
  return rgb(r-yellowCorrection*.114f-redCorrection*.701f+lift,
   g-yellowCorrection*.114f+redCorrection*.299f+lift,
   b+yellowCorrection*.886f+redCorrection*.299f+lift);
 }

 // Measure the first visible enamel band in each column of the mouth opening.
 // Two separate bands can occur when both rows of teeth are visible.
 private static boolean enamel(int pixel,int mask){
  float red=ch(pixel,16)-ch(pixel,8),warmth=ch(pixel,8)-ch(pixel,0);
  return (mask>>>24)>=192&&lum(pixel)>=108&&red<30&&red<2.4f*warmth+21
    &&toothConfidence(pixel)>.62f;
 }

 static boolean restoreTeeth(int[] pixels,int[] mask,int[] output,int width,int height){
  if(width<16||height<5)return false;
  int[] tops=new int[width],edges=new int[width],limits=new int[width];
  for(int x=0;x<width;x++){
   int y=0,run=0;
   for(;y<height;y++){
    int i=y*width+x;
    if(enamel(pixels[i],mask[i]))run++;
    else if(run>=2)break;
    else run=0;
   }
   if(run<2||y==height||y-run>=height*.58f)continue;
   // Room below the edge must belong to the opening, even for a long tooth.
   if((mask[y*width+x]>>>24)<192)continue;
   tops[x]=y-run;
   edges[x]=y;
   int limit=y+1;
   while(limit<height&&(mask[limit*width+x]>>>24)>=192&&!enamel(pixels[limit*width+x],mask[limit*width+x]))limit++;
   limits[x]=limit;
  }
  int radius=Math.max(4,Math.round(width*.23f));
  boolean changed=false;
  for(int x=0;x<width;x++){
   int edge=edges[x];
   if(edge==0)continue;
   float target=alignedEdge(edges,x,radius);
   int top=tops[x],limit=limits[x];
   float limitUp=(edge-top)*.48f,limitDown=Math.max(0,(limit-edge-1)*.65f);
   float shift=Math.max(-limitUp,Math.min(limitDown,(target-edge)*.88f));
   if(Math.abs(shift)<.45f)continue;
   for(int y=top+1;y<limit-1;y++){
    int i=y*width+x;
    float sourceY=y-shift*Math.min((y-top)/(float)(edge-top),(limit-1-y)/(float)Math.max(1,limit-1-edge));
    int lo=(int)Math.floor(sourceY),hi=(int)Math.ceil(sourceY);
    if(lo<top||hi>=limit)continue;
    int a=lo*width+x,b=hi*width+x;
    if((mask[a]>>>24)<192||(mask[b]>>>24)<192)continue;
    int adjusted=mix(pixels[a],pixels[b],sourceY-lo);
    output[i]=adjusted;
    changed|=adjusted!=pixels[i];
   }
  }
  return changed;
 }

 // Use equally distant neighbors to retain the slope and curvature of a tilted smile.
 private static float alignedEdge(int[] edges,int x,int radius){
  float total=0;
  int count=0;
  for(int d=Math.max(2,radius/3);d<=radius&&x-d>=0&&x+d<edges.length;d++){
   int a=edges[x-d],b=edges[x+d];
   if(a==0||b==0)continue;
   total+=(a+b)*.5f;
   count++;
  }
  return count>=2?total/count:edges[x];
 }

 // Walk upward from enamel. Only carry support across continuous tooth-like colors.
 static void whitenRow(int[] pixels,int[] mask,int[] below,int[] next,int[] outside,
                       int reach,int margin,int percent){
  for(int x=0;x<pixels.length;x++){
   int c=pixels[x];
   float coverage=(mask[x]>>>24)/255f;
   int v=whiten(c,percent,coverage);
   float y=lum(c),red=ch(c,16)-ch(c,8),yellow=ch(c,8)-ch(c,0);
   outside[x]=coverage>.5f?0:outside[x]+1;
   int depth=below[x];
   if(x>0)depth=Math.min(depth,below[x-1]+2);
   if(x+1<pixels.length)depth=Math.min(depth,below[x+1]+2);
   boolean tissue=y<78||red>=42||yellow< -9||red>2.4f*yellow+17;
   if(tissue)depth=reach+1;
   if(depth<=reach&&outside[x]<=margin){
    float support=clamp((reach+1-depth)/(.32f*reach))
       *clamp((margin+1-outside[x])/(.35f*margin));
    float enamel=clamp((y-78)/32)*clamp((42-red)/8)
       *clamp((yellow+1)/9)*clamp((yellow*2.4f+17-red)/12);
    // Match nearby enamel's brightness lift, retaining the local luminance gradient.
    float target=Math.max(lum(v),y+Math.min(42,Math.max(0,239-y)*.55f));
    v=mix(v,rgb(target+1,target,target-1),support*enamel*clamp(percent/100f));
   }
   boolean seed=coverage>.75f&&y>125&&red<26&&toothConfidence(c)>.55f;
   next[x]=seed?1:Math.min(reach+1,depth+1);
   pixels[x]=v;
  }
 }
}
