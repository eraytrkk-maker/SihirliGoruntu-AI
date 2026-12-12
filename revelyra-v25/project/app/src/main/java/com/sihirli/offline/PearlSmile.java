package com.sihirli.offline;

import java.util.ArrayList;
import java.util.List;

import static com.sihirli.offline.HybridPixels.*;

final class PearlSmile {
 private record Crown(int top,int edge,int floor,float light) {
  int depth(){return edge-top;}
 }

 static boolean apply(int[] pixels,int[] mask,int[] output,int width,int height){
  if(width<12||height<4)return false;
  Crown[] crowns=new Crown[width];
  int visible=0,totalDepth=0;
  float light=0;
  for(int x=0;x<width;x++){
   Crown crown=findCrown(pixels,mask,width,height,x);
   if(crown==null)continue;
   crowns[x]=crown;
   visible++;
   totalDepth+=crown.depth();
   light+=crown.light;
  }
  if(visible<Math.max(4,width/9))return false;
  float mean=light/visible;
  float pearl=Math.min(240,Math.max(214,mean+(243-mean)*.7f));
  float depthScale=Math.max(4,.34f*totalDepth/visible);
  List<Integer> seams=findSeams(crowns);
  boolean changed=false;
  int seam=0;
  for(int x=1;x<width-1;x++){
   Crown crown=crowns[x];
   if(crown==null||crowns[x-1]==null&&crowns[x+1]==null)continue;
   while(seam+1<seams.size()-1&&x>seams.get(seam+1))seam++;
   int left=seams.get(seam),right=seams.get(seam+1);
   float side=Math.abs(2f*(x-left)/Math.max(1,right-left)-1f);
   float curve=side*side;
   float seamShade=side>.88f&&(left>0||right<width-1)?(side-.88f)*35:0;
   float edge=balancedEdge(crowns,x,crown);
   float sizeConfidence=clamp((crown.depth()-.6f)/depthScale);
   int last=Math.min(crown.floor-1,Math.max(crown.edge,(int)Math.ceil(edge+1)));
   for(int y=crown.top;y<last;y++){
    int i=y*width+x;
    float coverage=clamp(((mask[i]>>>24)-146)/109f);
    if(coverage<=0)continue;
    int source=pixels[i];
    if(y>=crown.edge&&!shadow(source,crown.light))continue;
    float topFeather=clamp((y-crown.top+.75f)/Math.max(1.8f,crown.depth()*.22f));
    float tipFeather=.44f+.56f*clamp((edge-y+.3f)/Math.max(2.2f,crown.depth()*.14f));
    float feather=topFeather*tipFeather*rowSupport(crowns,x,y)*sizeConfidence;
    float enamel=clamp(edge-y+.35f);
    float v=clamp((y-crown.top)/(edge-crown.top));
    float surface=pearl+(crown.light-mean)*.60f+(lum(source)-crown.light)*.33f
      +9*(float)Math.sin(Math.PI*v)-14*(1-v)*(1-v)-curve*13-seamShade;
    if(y<crown.edge){
     float liftLimit=41+15*clamp((crown.light-128)/65);
     surface=Math.min(surface,lum(source)+liftLimit);
    }
    int glaze=rgb(surface+2,surface+1,surface-2);
    if(edge<crown.edge-.35f&&y>=edge-1&&crown.floor>crown.edge){
     // Use the photo's own mouth shadow for the part of an uneven tip we trim.
     int background=pixels[crown.edge*width+x];
     glaze=mix(background,glaze,enamel);
    }else if(y>=crown.edge){
     glaze=mix(source,glaze,enamel);
    }
    output[i]=mix(source,glaze,coverage*feather*.91f);
    changed|=output[i]!=source;
   }
  }
  return changed;
 }

 private static float rowSupport(Crown[] crowns,int x,int y){
  int support=0;
  for(int i=Math.max(0,x-2);i<=Math.min(crowns.length-1,x+2);i++){
   Crown neighbor=crowns[i];
   if(neighbor!=null&&y>=neighbor.top&&y<neighbor.edge+1)support++;
  }
  return clamp((support-.5f)/3.7f);
 }

 private static Crown findCrown(int[] pixels,int[] mask,int width,int height,int x){
  int opening=0,end=height;
  while(opening<end&&(mask[opening*width+x]>>>24)<180)opening++;
  while(end>opening&&(mask[(end-1)*width+x]>>>24)<180)end--;
  int depth=end-opening;
  if(depth<3)return null;
  int runLength=depth<10?2:3;
  int limit=opening+Math.max(2,Math.round(depth*.58f));
  int top=opening,edge=opening;
  float light=0;
  for(int y=opening;y<end;y++){
   int i=y*width+x;
   if(enamel(pixels[i],mask[i])){
    if(edge==top&&y>limit)break;
    edge=y+1;
    light+=lum(pixels[i]);
   }else if(edge-top>=runLength){
    break;
   }else{
    top=y+1;
    edge=top;
    light=0;
   }
  }
  if(edge-top<Math.max(runLength,Math.round(depth*.17f))||top>limit)return null;
  light/=edge-top;
  int floor=edge;
  while(floor<end&&(mask[floor*width+x]>>>24)>=205&&shadow(pixels[floor*width+x],light))floor++;
  return new Crown(top,edge,floor,light);
 }

 private static boolean enamel(int c,int mask){
  float red=ch(c,16)-ch(c,8),warm=ch(c,8)-ch(c,0);
  return (mask>>>24)>=158&&lum(c)>=102&&red<=30&&red<2.4f*warm+20&&toothConfidence(c)>.53f;
 }

 private static boolean shadow(int c,float light){
  return lum(c)<Math.min(110,light-31)&&ch(c,16)-ch(c,8)<27;
 }

 private static float balancedEdge(Crown[] crowns,int x,Crown crown){
  if(crown.floor<=crown.edge)return crown.edge;
  int radius=Math.max(2,Math.min(10,crown.depth()/3));
  float total=0;
  int count=0;
  for(int d=2;d<=radius&&x-d>=0&&x+d<crowns.length;d++){
   Crown left=crowns[x-d],right=crowns[x+d];
   if(left==null||right==null||Math.abs(left.edge-right.edge)>crown.depth()*.65f)continue;
   total+=(left.edge+right.edge)*.5f;
   count++;
  }
  if(count<2)return crown.edge;
  float delta=(total/count-crown.edge)*.65f;
  float cap=Math.min(4f,crown.depth()*.18f);
  return crown.edge+Math.max(-cap,Math.min(Math.min(cap,crown.floor-crown.edge-.4f),delta));
 }

 private static List<Integer> findSeams(Crown[] crowns){
  int width=crowns.length;
  int sample=Math.max(2,Math.round(width*.035f));
  int spacing=Math.max(4,Math.round(width*.075f));
  List<Integer> seams=new ArrayList<>();
  seams.add(0);
  int peak=0;
  float peakScore=0;
  for(int x=sample;x<width-sample;x++){
   Crown left=crowns[x-sample],right=crowns[x+sample],center=crowns[x];
   if(left!=null&&right!=null){
    float score=center==null?18:(left.light+right.light)*.5f-center.light
       +.65f*((left.depth()+right.depth())*.5f-center.depth());
    if(score>=9&&score>peakScore&&x-seams.get(seams.size()-1)>=spacing){
     peak=x;
     peakScore=score;
    }
   }
   if(peakScore>0&&(x-peak>=spacing/2||x==width-sample-1)){
    if(width-1-peak>=spacing)seams.add(peak);
    peakScore=0;
   }
  }
  seams.add(width-1);
  return seams;
 }
}
