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
  return clamp((y-75)/55)*clamp((36-(r-g))/18)*clamp((95-(r-b))/40)*clamp((g-b+22)/22);
 }
 static int whiten(int c,int percent,float mask){
  float amount=clamp(percent/100f)*clamp(mask)*toothConfidence(c);
  if(amount<=0)return c;
  float r=ch(c,16),g=ch(c,8),b=ch(c,0),y=lum(c);
  float yellow=Math.max(0,(r+g)*.5f-b);
  float correction=Math.min(39,yellow*.82f)*amount;
  float lift=Math.min(13,Math.max(0,236-y)*.14f)*amount;
  return rgb(r-correction*.114f+lift,g-correction*.114f+lift,b+correction*.886f+lift);
 }
}
