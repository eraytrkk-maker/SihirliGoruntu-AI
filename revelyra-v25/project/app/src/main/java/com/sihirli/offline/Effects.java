package com.sihirli.offline;
import android.content.Context;
import android.graphics.*;
final class Effects {
 static final float[][] MATRICES={
 {1,0,0,0,0,0,1,0,0,0,0,0,1,0,0,0,0,0,1,0},
 {1.20f,-.10f,-.10f,0,4,-.06f,1.16f,-.10f,0,4,-.06f,-.10f,1.16f,0,4,0,0,0,1,0},
 {1.12f,0,0,0,-9,0,1.04f,0,0,-2,0,0,.91f,0,10,0,0,0,1,0},
 {1.08f,0,0,0,7,0,1.02f,0,0,2,0,0,.90f,0,-3,0,0,0,1,0},
 {.94f,0,0,0,-2,0,1.01f,0,0,2,0,0,1.12f,0,7,0,0,0,1,0},
 {.299f,.587f,.114f,0,0,.299f,.587f,.114f,0,0,.299f,.587f,.114f,0,0,0,0,0,1,0},
 {.65f,.30f,.10f,0,12,.20f,.65f,.08f,0,8,.15f,.30f,.45f,0,4,0,0,0,1,0}};
 static Bitmap apply(Bitmap src,int effect,int amount){float t=amount/100f;float[] m=new float[20];for(int i=0;i<20;i++)m[i]=MATRICES[0][i]+t*(MATRICES[effect][i]-MATRICES[0][i]);Bitmap out=Bitmap.createBitmap(src.getWidth(),src.getHeight(),Bitmap.Config.ARGB_8888);Paint p=new Paint(Paint.FILTER_BITMAP_FLAG);p.setColorFilter(new ColorMatrixColorFilter(m));new Canvas(out).drawBitmap(src,0,0,p);return out;}
 // Blend at output resolution; do not rerun the neural network.
 static Bitmap blend(Bitmap original,Bitmap developed,int strength){
  int w=developed.getWidth(),h=developed.getHeight();Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);Paint p=new Paint(Paint.FILTER_BITMAP_FLAG);Rect dst=new Rect(0,0,w,h);c.drawBitmap(original,null,dst,p);p.setAlpha(Math.round(Math.max(0,Math.min(100,strength))*255f/100f));c.drawBitmap(developed,null,dst,p);return out;
 }
 static double lightValue(int i,int strength){return NaturalPixels.light(i,strength);}
 static String lightTable(int strength){StringBuilder b=new StringBuilder();for(int i=0;i<256;i++)b.append(lightValue(i,strength)).append(' ');return b.toString();}
 static void naturalLight(Bitmap bitmap,int strength){if(strength<=0)return;int[] lut=new int[256];for(int i=0;i<256;i++)lut[i]=(int)Math.round(255*lightValue(i,strength));int w=bitmap.getWidth();int[] row=new int[w];for(int y=0;y<bitmap.getHeight();y++){bitmap.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++){int c=row[x];row[x]=(c&0xff000000)|(lut[(c>>>16)&255]<<16)|(lut[(c>>>8)&255]<<8)|lut[c&255];}bitmap.setPixels(row,0,w,0,y,w,1);}}
 static void mark(Context ctx,Bitmap out){
  android.graphics.drawable.Drawable brand=ctx.getDrawable(R.drawable.revelyra_export_mark);
  int edge=Math.min(out.getWidth(),out.getHeight());
  int height=Math.max(1,Math.round(edge*.085f));
  int width=Math.max(1,Math.round(height*brand.getIntrinsicWidth()/(float)brand.getIntrinsicHeight()));
  Canvas canvas=new Canvas(out);
  Paint text=new Paint(Paint.ANTI_ALIAS_FLAG);
  text.setTypeface(Typeface.create("serif",Typeface.BOLD));
  text.setTextSize(height*.63f);
  String suffix="evelyra";
  float gap=height*.02f;
  int margin=Math.round(edge*.025f),right=out.getWidth()-margin,bottom=out.getHeight()-margin;
  int iconRight=right-(int)Math.ceil(text.measureText(suffix)+gap);
  brand.setBounds(iconRight-width,bottom-height,iconRight,bottom);
  brand.draw(canvas);

  float baseline=bottom-height*3f/72;
  text.setShadowLayer(height*.025f,0,height*.01f,0x991D1019);
  text.setShader(new LinearGradient(0,baseline-height*.42f,0,baseline,
   0xE6FFE9BC,0xE6C38560,Shader.TileMode.CLAMP));
  canvas.drawText(suffix,iconRight+gap,baseline,text);
 }
}
