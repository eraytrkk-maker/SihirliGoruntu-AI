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

 // Measure an upper tooth only where an enamel band ends against open-mouth shadow.
 static boolean restoreTeeth(int[] pixels,int[] mask,int[] output,int width,int height){
  if(width<24||height<7)return false;
  int[] edges=new int[width],depths=new int[width];
  for(int x=0;x<width;x++){
   int opening=0;
   while(opening<height&&!inside(mask[opening*width+x]))opening++;
   int top=opening;
   int searchEnd=Math.min(height-4,opening+Math.max(1,Math.round(height*.18f)));
   while(top<=searchEnd&&!enamel(pixels[top*width+x],mask[top*width+x]))top++;
   if(top>searchEnd)continue;
   int edge=top+1;
   while(edge<height&&enamel(pixels[edge*width+x],mask[edge*width+x]))edge++;
   int depth=edge-top;
   if(depth<4||edge+1>=height)continue;
   int last=pixels[(edge-1)*width+x];
   int shadow=edge*width+x;
   if(!mouthShadow(pixels[shadow],mask[shadow],lum(last))
      ||!mouthShadow(pixels[shadow+width],mask[shadow+width],lum(last)))continue;
   edges[x]=edge;
   depths[x]=depth;
  }

  float[] shifts=new float[width];
  int reach=Math.max(4,Math.round(width*.16f));
  for(int x=reach;x<width-reach;x++){
   int depth=depths[x];
   if(depth==0)continue;
   float overshoot=edges[x]-nearbyEdge(edges,x,reach,depth);
   if(overshoot>=1.25f&&overshoot<=Math.max(2,depth*.45f))
    shifts[x]=Math.min(2.5f,Math.min(depth*.2f,overshoot*.55f));
  }

  boolean changed=false;
  for(int x=1;x<width-1;x++){
   if(shifts[x]==0||shifts[x-1]==0&&shifts[x+1]==0)continue;
   float shift=(shifts[x-1]+2*shifts[x]+shifts[x+1])*.25f;
   int edge=edges[x];
   // Compress the last few pixels of enamel. The tooth root, gaps and lower row stay in place.
   int band=Math.min(5,Math.max(2,depths[x]/3));
   for(int y=edge-band+1;y<edge;y++){
    float source=y+shift*(y-(edge-band))/(band-1f);
    int lo=(int)source,hi=(int)Math.ceil(source);
    if(hi>edge+1)continue;
    int a=lo*width+x,b=hi*width+x,i=y*width+x;
    if(!inside(mask[a])||!inside(mask[b]))continue;
    output[i]=mix(pixels[a],pixels[b],source-lo);
    changed|=output[i]!=pixels[i];
   }
  }
  return changed;
 }

 private static boolean inside(int mask){return (mask>>>24)>=224;}

 private static boolean enamel(int pixel,int mask){
  float red=ch(pixel,16)-ch(pixel,8),warmth=ch(pixel,8)-ch(pixel,0);
  return inside(mask)&&lum(pixel)>=108&&red<28&&red<2.4f*warmth+19
     &&toothConfidence(pixel)>.65f;
 }

 private static boolean mouthShadow(int pixel,int mask,float enamelLight){
  int red=ch(pixel,16)-ch(pixel,8);
  return inside(mask)&&lum(pixel)<Math.min(99,enamelLight-36)&&red<24;
 }

 private static float nearbyEdge(int[] edges,int x,int reach,int depth){
  // Symmetric measurements retain the slope of a tilted smile. Require agreement across distances.
  float sum=0,min=Float.MAX_VALUE,max=-Float.MAX_VALUE;
  int count=0;
  for(int d=Math.max(3,reach/2);d<=reach;d++){
   int left=edges[x-d],right=edges[x+d];
   if(left==0||right==0||Math.abs(left-right)>depth*.8f)continue;
   float middle=(left+right)*.5f;
   sum+=middle;
   min=Math.min(min,middle);
   max=Math.max(max,middle);
   count++;
  }
  return count>=3&&max-min<=Math.max(1.5f,depth*.18f)?sum/count:edges[x];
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
