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
