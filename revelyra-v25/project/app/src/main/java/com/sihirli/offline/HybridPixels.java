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
 private static float enamelWeight(int color,int mask){
  float light=lum(color),red=ch(color,16)-ch(color,8),warm=ch(color,8)-ch(color,0);
  float coverage=clamp(((mask>>>24)-30)/225f);
  return coverage*clamp((light-92)/44)*clamp((35-red)/16)
    *clamp((2.45f*warm+19-red)/10)*clamp((warm+9)/10);
 }

 static boolean whitenRegion(int[] pixels,int[] mask,int[] output,int width,int height,int percent){
  float strength=clamp(percent/100f);
  if(strength==0)return false;
  float[] enamel=new float[pixels.length];
  for(int i=0;i<pixels.length;i++)enamel[i]=enamelWeight(pixels[i],mask[i]);
  int radius=Math.max(1,Math.min(3,width/88));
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
    // Diffuse the transition between nearby enamel pixels without touching skin or the gaps.
    float amount=strength*enamel[i]*clamp((nearby-.8f)/3.4f);
    if(amount<=0)continue;
    float r=ch(c,16),g=ch(c,8),b=ch(c,0),light=lum(c);
    float yellow=.80f*Math.max(0,Math.min(56,(r+g)*.5f-b-3))*amount;
    float pink=.38f*Math.max(0,Math.min(18,r-g-2))*amount;
    float lift=Math.min(11,Math.max(0,228-light)*.14f)*amount;
    int white=rgb(r-yellow*.114f-pink*.701f+lift,
      g-yellow*.114f+pink*.299f+lift,
      b+yellow*.886f+pink*.299f+lift);
    output[i]=white;
    changed|=white!=c;
   }
  }
  return changed;
 }
}
