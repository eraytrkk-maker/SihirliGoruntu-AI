package com.sihirli.offline;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.database.Cursor;
import android.webkit.*;
import android.widget.*;
import android.view.*;
import android.media.MediaMetadataRetriever;
import com.google.android.gms.ads.*;
import com.google.android.gms.ads.rewarded.*;
import com.google.android.gms.ads.interstitial.*;
import java.io.*;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import org.json.JSONObject;

public class MainActivity extends Activity {
 static final int CAPTURE_PHOTO = 3;
 File pendingCapture, selectedCapture;
 static final String BANNER_ID="ca-app-pub-7919307743757931/9391393874", INTER_ID="ca-app-pub-7919307743757931/5260577174", REWARD_ID="ca-app-pub-7919307743757931/3072738398";
 AdView banner; LinearLayout root; InterstitialAd inter; boolean interLoading,homeVisible=true,adsPaused=false; int exits=0; File lastExitResult; long lastInter=0;
 PlaySubscription subscription;
 boolean playPremium;
 String playPrice="",playOfferStatus="";
 WebView web; Uri selected,saved; boolean video,adBusy,adsReady; volatile Engine active; volatile Thread worker; File result,retouched;
 volatile int whitePercent=100;
 private Bitmap readWhite(File plain,File max,int percent)throws IOException {
  if(plain.equals(max)||percent<=0)return BitmapFactory.decodeFile(plain.getAbsolutePath());
  if(percent>=100)return BitmapFactory.decodeFile(max.getAbsolutePath());
  BitmapFactory.Options opts=new BitmapFactory.Options();
  opts.inMutable=true;
  Bitmap base=BitmapFactory.decodeFile(plain.getAbsolutePath(),opts);
  if(base==null)throw new IOException("Fotoğraf okunamadı");
  Bitmap top=null;
  try{
   top=BitmapFactory.decodeFile(max.getAbsolutePath());
   if(top==null)throw new IOException("Beyazlatma görüntüsü okunamadı");
   android.graphics.Paint paint=new android.graphics.Paint();
   paint.setAlpha(Math.round(percent*2.55f));
   new android.graphics.Canvas(base).drawBitmap(top,0f,0f,paint);
   return base;
  }finally{if(top!=null)top.recycle();else base.recycle();}
 }
  String before="",after=""; long started; SharedPreferences prefs; boolean paidSave,paidClean,counted; int exportEffect=0,exportAmount=100,exportStrength=100,exportLight=0; boolean exportJpg=false,exportHd=false;
 @Override public void onCreate(Bundle state){super.onCreate(state);if(state!=null&&state.getString("pendingCapture")!=null)pendingCapture=new File(state.getString("pendingCapture"));getWindow().setStatusBarColor(0xff4a192c);getWindow().setNavigationBarColor(0xff30101e);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);prefs=getSharedPreferences("daily",MODE_PRIVATE);prefs.edit().remove("vosr_running").apply();web=new WebView(this);web.setBackgroundColor(0xff4a192c);web.getSettings().setJavaScriptEnabled(true);web.getSettings().setDomStorageEnabled(true);web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);web.addJavascriptInterface(new Bridge(),"Revelyra");web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;} @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){Uri u=r.getUrl();if(!"https".equals(u.getScheme())||!"revelyra.local".equals(u.getHost()))return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));String p=u.getPath();try{if("/preview-before.jpg".equals(p)||"/preview-after.png".equals(p)||"/preview-white.png".equals(p)){File f=new File(getCacheDir(),p.substring(1));if(f.isFile())return new WebResourceResponse(p.endsWith(".png")?"image/png":"image/jpeg",null,new FileInputStream(f));}if("/revelyra_progress.png".equals(p))return new WebResourceResponse("image/png",null,getAssets().open("revelyra_progress.png"));if("/v25-language.js".equals(p))return new WebResourceResponse("application/javascript","UTF-8",getAssets().open("v25-language.js"));if("/index.html".equals(p))return new WebResourceResponse("text/html","UTF-8",getAssets().open("index.html"));if("/logo.webp".equals(p)||"/demo-before.webp".equals(p)||"/intro_old.webp".equals(p)||"/intro_new.webp".equals(p))return new WebResourceResponse("image/webp",null,getAssets().open(p.substring(1)));}catch(Exception ignored){}return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));} @Override public void onPageFinished(WebView v,String url){quota();js("onAppVersion",BuildConfig.VERSION_NAME);publishOffer();}});root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
 if(Build.VERSION.SDK_INT>=35){
  root.setOnApplyWindowInsetsListener((view,insets)->{
   Insets padding=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
   view.setPadding(padding.left,padding.top,padding.right,padding.bottom);
   return insets;
  });
 }

 subscription=new PlaySubscription(this,new PlaySubscription.View(){
  @Override public void entitlement(boolean active){if(playPremium==active)return;playPremium=active;syncPremium();}
  @Override public void offer(String price,String status){playPrice=price;playOfferStatus=status;publishOffer();}
  @Override public void message(String message){js("onBillingMessage",message);}
 });
 web.loadUrl("https://revelyra.local/index.html");new Thread(()->{deleteModelCache(new File(getFilesDir(),"vosr_models"));}).start();new Thread(()->MobileAds.initialize(this,s->runOnUiThread(()->{if(isDestroyed())return;adsReady=true;initBanner();loadInter();}))).start();}
 static void deleteModelCache(File f){if(f.isDirectory()){File[] children=f.listFiles();if(children!=null)for(File child:children)deleteModelCache(child);}f.delete();}
 void js(String f,Object... args){StringBuilder b=new StringBuilder("window.").append(f).append('(');for(int i=0;i<args.length;i++){if(i>0)b.append(',');Object a=args[i];b.append(a instanceof Boolean||a instanceof Number?a.toString():JSONObject.quote(String.valueOf(a)));}b.append(')');runOnUiThread(()->{if(!isDestroyed())web.evaluateJavascript(b.toString(),null);});}
 private final Handler photoAdHandler=new Handler(Looper.getMainLooper());
 private PhotoReward photoReward;

 private final class PhotoReward {
  final String quality,mode;
  final boolean faces;
  RewardedAd ad;
  boolean presenting,earned,dismissed,lostFocus;
  final Runnable loadTimeout=()->{
   if(!presenting)complete("Reklam zamanında yüklenmedi. Tekrar dene.");
  };
  final Runnable showTimeout=()->complete("Reklam kapanışı doğrulanamadı. Tekrar dene.");
  final Runnable dismissedTimeout=()->complete("Reklam tamamlanmadı.");
  final Runnable returned=()->{
   if(presenting&&lostFocus&&hasWindowFocus())dismiss();
  };

  PhotoReward(String quality,String mode,boolean faces){
   this.quality=quality;
   this.mode=mode;
   this.faces=faces;
  }

  boolean current(){return photoReward==this&&!isDestroyed()&&!isFinishing();}

  void showWhenFocused(){
   if(!current()||ad==null||presenting||!hasWindowFocus()||adsPaused)return;
   presenting=true;
   photoAdHandler.removeCallbacks(loadTimeout);
   photoAdHandler.postDelayed(showTimeout,120000);
   js("onPhotoAdStage","Reklam oynatılıyor");
   ad.setFullScreenContentCallback(new FullScreenContentCallback(){
    @Override public void onAdDismissedFullScreenContent(){dismiss();}
    @Override public void onAdFailedToShowFullScreenContent(AdError error){
     complete(adError("Reklam açılamadı",error));
    }
   });
   try{
    ad.show(MainActivity.this,reward->{
     if(!current()||earned)return;
     earned=true;
     prefs.edit().putInt("photo_credit",1).apply();
     if(dismissed)complete(null);
    });
   }catch(RuntimeException error){
    complete("Reklam açılamadı. Tekrar dene.");
   }
  }

  void dismiss(){
   if(!current()||dismissed)return;
   dismissed=true;
   if(earned)complete(null);
   else photoAdHandler.postDelayed(dismissedTimeout,1500);
  }

  void complete(String error){
   if(!current())return;
   photoReward=null;
   adBusy=false;
   photoAdHandler.removeCallbacks(loadTimeout);
   photoAdHandler.removeCallbacks(showTimeout);
   photoAdHandler.removeCallbacks(dismissedTimeout);
   photoAdHandler.removeCallbacks(returned);
   if(error==null)startProcessing(quality,mode,faces);
   else js("onError",error);
  }
 }

 @Override public void onWindowFocusChanged(boolean focused){
  super.onWindowFocusChanged(focused);
  PhotoReward attempt=photoReward;
  if(attempt==null)return;
  if(!focused){
   if(attempt.presenting)attempt.lostFocus=true;
   photoAdHandler.removeCallbacks(attempt.returned);
  }else if(attempt.presenting&&attempt.lostFocus){
   photoAdHandler.postDelayed(attempt.returned,1200);
  }else{
   attempt.showWhenFocused();
  }
 }

 void cancelOperation(){
  if(photoReward!=null){
   photoReward.complete("İşlem iptal edildi.");
   return;
  }
  if(active!=null)active.cancelled=true;
  if(worker!=null)worker.interrupt();
 }
 boolean testPremium(){return BuildConfig.DEBUG&&prefs.getBoolean("premium_test",false);}
 boolean premiumActive(){return playPremium||testPremium();}
 void setPremiumTest(boolean enabled){
  if(!BuildConfig.DEBUG||worker!=null||adBusy)return;
  prefs.edit().putBoolean("premium_test",enabled).apply();
  syncPremium();
 }
 void syncPremium(){
  if(premiumActive()){
   if(banner!=null){root.removeView(banner);banner.destroy();banner=null;}
   inter=null;
  }else if(adsReady){initBanner();loadInter();}
  quota();
 }
 void publishOffer(){js("onBillingOffer",playPrice,playOfferStatus);}

 String day(){return LocalDate.now().toString();}
 int remaining(boolean v){if(v)return day().equals(prefs.getString("v3day",""))?Math.max(0,1-prefs.getInt("v3video",0)):1;return premiumActive()?Integer.MAX_VALUE:Math.max(0,prefs.getInt("photo_credit",0));}
 void roll(){if(!day().equals(prefs.getString("v3day","")))prefs.edit().putString("v3day",day()).putInt("v3video",0).apply();}
 void consume(boolean v){roll();if(v)prefs.edit().putInt("v3video",prefs.getInt("v3video",0)+1).apply();else if(!premiumActive())prefs.edit().putInt("photo_credit",Math.max(0,prefs.getInt("photo_credit",0)-1)).apply();}
 void quota(){roll();js("onQuota",remaining(false),remaining(true),premiumActive(),BuildConfig.DEBUG,testPremium(),playPremium);}
 void requestSave(boolean clean,int effect,int amount,boolean jpg,int strength,int light){
  requestSave(clean,effect,amount,jpg,strength,light,false);
 }
 void requestSave(boolean clean,int effect,int amount,boolean jpg,int strength,int light,boolean hd){
  if(hd&&(video||!premiumActive())){quota();if(!video)js("premium");return;}
  if(result==null||worker!=null||adBusy)return;roll();if(!counted&&remaining(video)<=0){js("onLimit");return;}exportHd=hd;exportEffect=Math.max(0,Math.min(6,effect));exportAmount=Math.max(0,Math.min(100,amount));exportJpg=jpg;exportStrength=Math.max(0,Math.min(100,strength));exportLight=0;if(premiumActive()||paidSave&&(!clean||paidClean)){saveResult(clean);return;}reward(clean);}
 void reward(boolean clean){if(premiumActive()){saveResult(clean);return;}if(worker!=null||adBusy)return;if(!adsReady){js("onAdMessage","Reklam hazırlanıyor. Tekrar dene.");return;}adBusy=true;js("onAdBusy",true);RewardedAd.load(this,REWARD_ID,new AdRequest.Builder().build(),new RewardedAdLoadCallback(){@Override public void onAdFailedToLoad(LoadAdError e){adEnd(adError("Ödüllü reklam yüklenemedi",e));}@Override public void onAdLoaded(RewardedAd ad){if(isFinishing()||isDestroyed()){adBusy=false;return;}final boolean[] earned={false};ad.setFullScreenContentCallback(new FullScreenContentCallback(){@Override public void onAdDismissedFullScreenContent(){adEnd(earned[0]?"Reklam tamamlandı.":"Reklam tamamlanmadı. Önceki ödül korunuyor.");if(earned[0]){if(clean&&!paidClean)reward(true);else saveResult(clean);}}@Override public void onAdFailedToShowFullScreenContent(AdError e){adEnd(adError("Ödüllü reklam açılamadı",e));}});ad.show(MainActivity.this,reward->{if(earned[0])return;earned[0]=true;if(!paidSave)paidSave=true;else if(clean)paidClean=true;});}});}

 String adError(String label,AdError e){return label+" ["+e.getDomain()+":"+e.getCode()+"] "+e.getMessage();}
 void initBanner(){if(premiumActive()||banner!=null||isDestroyed())return;banner=new AdView(this);banner.setAdUnitId(BANNER_ID);banner.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this,Math.max(1,(int)(getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density))));banner.setVisibility(View.GONE);banner.setAdListener(new AdListener(){@Override public void onAdLoaded(){if(banner!=null&&homeVisible&&!adsPaused)banner.setVisibility(View.VISIBLE);js("onAdMessage","Banner yüklendi.");}@Override public void onAdFailedToLoad(LoadAdError e){if(banner!=null)banner.setVisibility(View.GONE);js("onAdMessage",adError("Banner",e));}});root.addView(banner,new LinearLayout.LayoutParams(-1,-2));banner.loadAd(new AdRequest.Builder().build());}
 void adPage(boolean home){homeVisible=home;if(banner!=null)banner.setVisibility(home&&!adsPaused&&banner.getResponseInfo()!=null?View.VISIBLE:View.GONE);}
 void loadInter(){if(premiumActive()||!adsReady||interLoading||inter!=null||isDestroyed())return;interLoading=true;InterstitialAd.load(this,INTER_ID,new AdRequest.Builder().build(),new InterstitialAdLoadCallback(){@Override public void onAdLoaded(InterstitialAd ad){interLoading=false;if(!isDestroyed()&&!premiumActive())inter=ad;}@Override public void onAdFailedToLoad(LoadAdError e){interLoading=false;js("onAdMessage",adError("Geçiş reklamı",e));}});}
 void exitResult(){if(premiumActive()||!video)return;if(worker!=null||adBusy||result==null||result.equals(lastExitResult))return;lastExitResult=result;exits++;if(exits%2!=0||SystemClock.elapsedRealtime()-lastInter<60000&&lastInter!=0){loadInter();return;}if(inter==null){loadInter();js("onAdMessage","Geçiş reklamı hazır değil.");return;}InterstitialAd ad=inter;inter=null;adBusy=true;js("onAdBusy",true);ad.setFullScreenContentCallback(new FullScreenContentCallback(){@Override public void onAdDismissedFullScreenContent(){adEnd("Geçiş reklamı kapatıldı.");loadInter();}@Override public void onAdFailedToShowFullScreenContent(AdError e){adEnd(adError("Geçiş reklamı açılamadı",e));loadInter();}});lastInter=SystemClock.elapsedRealtime();ad.show(this);}
 void bonus(boolean openPicker){if(premiumActive()){if(openPicker)js("onFreeReward");return;}if(worker!=null||adBusy)return;if(!adsReady){js("onAdMessage","Reklam henüz hazır değil.");return;}adBusy=true;js("onAdBusy",true);RewardedAd.load(this,REWARD_ID,new AdRequest.Builder().build(),new RewardedAdLoadCallback(){@Override public void onAdFailedToLoad(LoadAdError e){adEnd(adError("Ödüllü reklam",e));}@Override public void onAdLoaded(RewardedAd ad){if(isDestroyed()||isFinishing()){adBusy=false;return;}final boolean[] earned={false};ad.setFullScreenContentCallback(new FullScreenContentCallback(){@Override public void onAdDismissedFullScreenContent(){adEnd(earned[0]?"1 fotoğraf geliştirme hakkı eklendi.":"Ödül kazanılmadı.");if(earned[0]&&openPicker)js("onFreeReward");}@Override public void onAdFailedToShowFullScreenContent(AdError e){adEnd(adError("Ödüllü reklam",e));}});ad.show(MainActivity.this,r->{if(earned[0])return;earned[0]=true;roll();prefs.edit().putInt("photo_credit",Math.min(Integer.MAX_VALUE-1,prefs.getInt("photo_credit",0))+1).commit();quota();});}});}
 @Override protected void onPause(){super.onPause();adsPaused=true;if(banner!=null){banner.pause();banner.setVisibility(View.GONE);}}
 @Override protected void onResume(){super.onResume();if(subscription!=null)subscription.refresh(false);adsPaused=false;if(banner!=null){banner.resume();adPage(homeVisible);}if(photoReward!=null)photoReward.showWhenFocused();}
 void adEnd(String msg){adBusy=false;js("onAdBusy",false);quota();js("onAdMessage",msg);}
 class Bridge {
  @JavascriptInterface public void buySubscription(){runOnUiThread(()->{if(worker==null&&!adBusy)subscription.buy();});}
  @JavascriptInterface public void restoreSubscription(){runOnUiThread(()->subscription.refresh(true));}
  @JavascriptInterface public void manageSubscriptions(){runOnUiThread(()->{
   Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/account/subscriptions"));
   try{startActivity(intent);}catch(ActivityNotFoundException e){js("onBillingMessage","Google Play abonelik sayfası açılamadı.");}
  });}
  @JavascriptInterface public void loadSubscription(){runOnUiThread(()->subscription.refresh(false));}
 @JavascriptInterface public void premiumTest(boolean enabled){runOnUiThread(()->setPremiumTest(enabled));} @JavascriptInterface public void adPage(boolean home){runOnUiThread(()->MainActivity.this.adPage(home));} @JavascriptInterface public void exitResult(){runOnUiThread(()->MainActivity.this.exitResult());} @JavascriptInterface public void bonus(boolean openPicker){runOnUiThread(()->MainActivity.this.bonus(false));} @JavascriptInterface public void bonusAndPick(){runOnUiThread(()->MainActivity.this.bonus(true));} @JavascriptInterface public void analyze(int id){runOnUiThread(()->analyzePhoto(id));} @JavascriptInterface public void camera(){runOnUiThread(()->capturePhoto());} @JavascriptInterface public void pick(boolean v){runOnUiThread(()->pickMedia(v));} @JavascriptInterface public void clear(){runOnUiThread(()->{if(worker==null&&!adBusy){selected=null;releaseCapturedPhoto();clearResult();}});} @JavascriptInterface public void develop(String q,String mode,boolean faces){runOnUiThread(()->begin(q,mode,faces));} @JavascriptInterface public void cancel(){runOnUiThread(()->cancelOperation());} @JavascriptInterface public void whiteLevel(int n){whitePercent=Math.max(0,Math.min(100,n));} @JavascriptInterface public void saveHd(int effect,int amount,boolean jpg,int strength){
  runOnUiThread(()->requestSave(true,effect,amount,jpg,strength,0,true));
 } @JavascriptInterface public void save(boolean clean,int effect,int amount,boolean jpg,int strength,int light){runOnUiThread(()->requestSave(clean,effect,amount,jpg,strength,light));} @JavascriptInterface public void shareOriginal(){runOnUiThread(()->shareSavedOriginal());} @JavascriptInterface public void open(){runOnUiThread(()->openSaved());} @JavascriptInterface public void fullscreen(int effect,int amount,int strength,int light){runOnUiThread(()->full(effect,amount,strength,light));} @JavascriptInterface public void retouch(int teeth,boolean reset){
  runOnUiThread(()->applyRetouch(teeth,reset));
 } @JavascriptInterface public void refresh(){runOnUiThread(()->quota());} }
 void analyzePhoto(int id){final Uri input=selected;if(input==null||video){js("onAnalysis",id,"Fotoğraf seçilemedi.",true);return;}new Thread(()->{Bitmap b=null,small=null;com.google.mlkit.vision.face.FaceDetector detector=null;try{b=decode(input,800);small=Engine.scale(b,Math.max(1,Math.round(b.getWidth()*Math.min(1f,256f/Math.max(b.getWidth(),b.getHeight())))),Math.max(1,Math.round(b.getHeight()*Math.min(1f,256f/Math.max(b.getWidth(),b.getHeight())))));int w=small.getWidth(),h=small.getHeight();double sum=0,ls=0,lss=0;int n=0;for(int y=1;y<h-1;y++)for(int x=1;x<w-1;x++){float c=Retouch.lum(small.getPixel(x,y));double lap=4*c-Retouch.lum(small.getPixel(x-1,y))-Retouch.lum(small.getPixel(x+1,y))-Retouch.lum(small.getPixel(x,y-1))-Retouch.lum(small.getPixel(x,y+1));sum+=c;ls+=lap;lss+=lap*lap;n++;}StringBuilder msg=new StringBuilder();boolean warn=false;double mean=sum/Math.max(1,n),variance=lss/Math.max(1,n)-Math.pow(ls/Math.max(1,n),2);if(mean<48||mean>220){msg.append("• Işık koşulları zor; ayrıntılar sınırlı olabilir.\n");warn=true;}if(variance<35){msg.append("• Netlik düşük olabilir; kayıp ayrıntılar geri gelmeyebilir.\n");warn=true;}if(Math.min(b.getWidth(),b.getHeight())<160){msg.append("• Görüntü küçük; detaylar sınırlı olabilir.\n");warn=true;}detector=com.google.mlkit.vision.face.FaceDetection.getClient(new com.google.mlkit.vision.face.FaceDetectorOptions.Builder().setPerformanceMode(com.google.mlkit.vision.face.FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(.08f).build());java.util.List<com.google.mlkit.vision.face.Face> faces=com.google.android.gms.tasks.Tasks.await(detector.process(com.google.mlkit.vision.common.InputImage.fromBitmap(b,0)),8,java.util.concurrent.TimeUnit.SECONDS);if(faces.isEmpty()){msg.append("• Yüz algılanmadı. Genel HD geliştirme kullanılabilir; yüz restorasyonu uygulanmayabilir.");warn=true;}else{boolean angle=false;for(com.google.mlkit.vision.face.Face f:faces)if(Math.abs(f.getHeadEulerAngleY())>35||Math.abs(f.getHeadEulerAngleZ())>35)angle=true;msg.append("• ").append(faces.size()).append(" yüz algılandı.");if(angle){msg.append("\n• Yüz açısı restorasyonu sınırlayabilir.");warn=true;}}if(!warn)msg.append("\n• Ön analizde belirgin uyum sorunu bulunmadı.");js("onAnalysis",id,msg.toString(),warn);}catch(Exception e){js("onAnalysis",id,"Ön analiz tamamlanamadı. Genel geliştirmeyi deneyebilirsiniz.",true);}finally{if(detector!=null)detector.close();if(small!=null&&small!=b)small.recycle();if(b!=null)b.recycle();}}).start();}
 void pickMedia(boolean v){if(worker!=null||adBusy)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(v?"video/*":"image/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,v?2:1);}
 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);
  if(pendingCapture!=null)state.putString("pendingCapture",pendingCapture.getAbsolutePath());
 }
 void capturePhoto(){
  if(worker!=null||adBusy||pendingCapture!=null)return;
  try{
   File directory=new File(getCacheDir(),"camera");
   if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Kamera klasörü açılamadı");
   pendingCapture=File.createTempFile("revelyra_",".jpg",directory);
   Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".camera",pendingCapture);
   Intent intent=new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
    .putExtra(MediaStore.EXTRA_OUTPUT,uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
   intent.setClipData(ClipData.newRawUri("Revelyra",uri));
   startActivityForResult(intent,CAPTURE_PHOTO);
  }catch(IOException|RuntimeException e){
   if(pendingCapture!=null)pendingCapture.delete();
   pendingCapture=null;
   js("onCameraError");
  }
 }
 void releaseCapturedPhoto(){
  if(selectedCapture!=null)selectedCapture.delete();
  selectedCapture=null;
 }
 void clearResult(){if(retouched!=null)retouched.delete();retouched=null;if(result!=null)result.delete();result=null;saved=null;before="";after="";paidSave=false;paidClean=false;counted=false;}
 String name(Uri uri){try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())return c.getString(0);}catch(Exception ignored){}return "Seçilen dosya";}
 Bitmap decode(Uri uri,int limit)throws Exception{return ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),uri),(d,i,s)->{d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);int w=i.getSize().getWidth(),h=i.getSize().getHeight();double k=Math.min(1.,limit/(double)Math.max(w,h));d.setTargetSize(Math.max(1,(int)Math.round(w*k)),Math.max(1,(int)Math.round(h*k)));});}
 String imageData(Bitmap bitmap,int cap){double k=Math.min(1.,cap/(double)Math.max(bitmap.getWidth(),bitmap.getHeight()));Bitmap b=Engine.scale(bitmap,(int)Math.round(bitmap.getWidth()*k),(int)Math.round(bitmap.getHeight()*k));ByteArrayOutputStream stream=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.JPEG,88,stream);if(b!=bitmap)b.recycle();return "data:image/jpeg;base64,"+android.util.Base64.encodeToString(stream.toByteArray(),android.util.Base64.NO_WRAP);}
 String previewFile(Bitmap bitmap,String name)throws IOException {double k=Math.min(1.,1280.0/Math.max(bitmap.getWidth(),bitmap.getHeight()));Bitmap b=Engine.scale(bitmap,(int)Math.round(bitmap.getWidth()*k),(int)Math.round(bitmap.getHeight()*k));try(OutputStream os=new FileOutputStream(new File(getCacheDir(),name))){if(!b.compress(name.endsWith(".png")?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,92,os))throw new IOException("Önizleme yazılamadı");}finally{if(b!=bitmap)b.recycle();}return "https://revelyra.local/"+name+"?v="+System.nanoTime();}
 @Override protected void onActivityResult(int req,int code,Intent data){super.onActivityResult(req,code,data);File capture=req==CAPTURE_PHOTO?pendingCapture:null;
 if(req==CAPTURE_PHOTO)pendingCapture=null;
 if(code!=RESULT_OK){if(capture!=null)capture.delete();return;}
 if(req!=1&&req!=2&&req!=CAPTURE_PHOTO)return;
 Uri u=capture!=null?androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".camera",capture):data==null?null:data.getData();
 if(u==null)return;
 boolean v=req==2;String thumb="";try{if(v){try(MediaMetadataRetriever r=new MediaMetadataRetriever()){r.setDataSource(this,u);long duration=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));if(duration>30000||duration<=0){js("onError","Bu test sürümünde 30 saniyeye kadar video seçebilirsin.");return;}Bitmap frame=r.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);if(frame!=null){thumb=imageData(frame,600);frame.recycle();}}}else{Bitmap b=decode(u,800);thumb=imageData(b,800);b.recycle();}clearResult();releaseCapturedPhoto();selectedCapture=capture;selected=u;video=v;js("onPicked",name(u),v?"video":"photo",thumb,capture!=null);quota();}catch(Exception e){if(capture!=null)capture.delete();js("onError","Dosya açılamadı: "+reason(e));}}
 static int[] dimensions(int w,int h,int q,boolean even){double f=Math.min(q/(double)Math.min(w,h),(q*16.0/9)/Math.max(w,h));int ow=Math.max(2,(int)Math.round(w*f)),oh=Math.max(2,(int)Math.round(h*f));if(even){ow-=ow%2;oh-=oh%2;}return new int[]{ow,oh};}
 void report(String s){android.util.Log.d("Revelyra",s);js("onEngineProgress",s,(SystemClock.elapsedRealtime()-started)/1000);}
 void begin(String q,String mode,boolean faces){
  if(worker!=null||adBusy){js("onError","Başka bir işlem devam ediyor.");return;}
  if(selected==null){js("onError","Önce dosya seç.");return;}
  if(video||premiumActive()||remaining(false)>0){startProcessing(q,mode,faces);return;}
  if(!adsReady){js("onError","Reklam hazırlanıyor. Tekrar dene.");return;}
  PhotoReward attempt=new PhotoReward(q,mode,faces);
  photoReward=attempt;
  adBusy=true;
  js("onPhotoAdStage","Reklam hazırlanıyor");
  photoAdHandler.postDelayed(attempt.loadTimeout,20000);
  RewardedAd.load(this,REWARD_ID,new AdRequest.Builder().build(),new RewardedAdLoadCallback(){
   @Override public void onAdFailedToLoad(LoadAdError error){
    attempt.complete(adError("Reklam yüklenemedi",error));
   }
   @Override public void onAdLoaded(RewardedAd ad){
    if(!attempt.current())return;
    attempt.ad=ad;
    attempt.showWhenFocused();
   }
  });
 }
 void startProcessing(String q,String mode,boolean faces){
  if(worker!=null||adBusy){js("onError","Başka bir işlem devam ediyor.");return;}if(selected==null){js("onError","Önce dosya seç.");return;}roll();if(remaining(video)<=0){js("onLimit");return;}
  final Uri input=selected;final boolean v=video;final boolean detail=!v&&"pro".equals(mode);final boolean natural=false;clearResult();started=SystemClock.elapsedRealtime();
  worker=new Thread(()->{File tmp=null;try{report("Görüntü hazırlanıyor");tmp=File.createTempFile("revelyra_",v?".mp4":".png",getCacheDir());String b="",a="",desc;
   try(Engine e=new Engine(this,detail,!v&&faces,this::report,natural)){active=e;e.photoInputCap=detail?320:768;e.originalWeight=detail?.15f:0f;
    if(v){Video.process(this,input,tmp,e,720);desc="Video hazır · Deneysel HD";}
    else{Bitmap src=decode(input,3072);Bitmap out=null;try{int longEdge=Math.max(src.getWidth(),src.getHeight());int target=natural?longEdge:Math.max(longEdge,Math.min(detail?2048:3072,longEdge*4));double f=target/(double)longEdge;int w=Math.max(2,(int)Math.round(src.getWidth()*f)),h=Math.max(2,(int)Math.round(src.getHeight()*f));out=natural?e.natural(src):e.enhance(src,w,h,false);
     if(out==src){
      out=src.copy(Bitmap.Config.ARGB_8888,true);
      if(out==null)throw new IOException("Fotoğraf hazırlanamadı");
     }
     Bitmap corrected=balancePhoto(out);
     if(corrected!=out)out.recycle();
     out=corrected;
     double delta=comparePixels(src,out);if(!natural&&delta<0.05)throw new IOException("Motor çıktısı orijinalden yeterince farklı değil (Δ "+String.format(java.util.Locale.US,"%.2f",delta)+")");report("Sonuç hazırlanıyor • %97");final Bitmap finishedPhoto=out;
     final File photoPath=tmp;
     java.util.concurrent.CompletableFuture<Void> writePhoto=java.util.concurrent.CompletableFuture.runAsync(()->{
      try(OutputStream os=new java.io.BufferedOutputStream(new FileOutputStream(photoPath),65536)){
       if(!finishedPhoto.compress(Bitmap.CompressFormat.PNG,100,os))throw new IOException("Fotoğraf yazılamadı");
      }catch(IOException ex){throw new java.util.concurrent.CompletionException(ex);}
     });
     try{b=previewFile(src,"preview-before.jpg");a=previewFile(out,"preview-after.png");}
     finally{writePhoto.join();}
     desc="BSRGAN: "+e.srMillis/1000+" sn · GFPGAN: "+e.faceMillis/1000+" sn · "+src.getWidth()+"×"+src.getHeight()+" → "+w+"×"+h+" · "+(natural?"Doğal doku (yerel filtre)":detail?"BSRGAN x4":"RealESRGAN general x4v3")+" · "+(faces?"GFPGAN: "+e.faceCount+" yüz":"Yüz restorasyonu kapalı")+" · Δ "+String.format(java.util.Locale.US,"%.2f",delta);}finally{src.recycle();if(out!=null)out.recycle();}}
    e.check();}
   if(Thread.currentThread().isInterrupted())throw new IOException("İptal edildi");final File finished=tmp;final String beforeData=b,afterData=a,message=desc;android.util.Log.i("Revelyra",message);tmp=null;runOnUiThread(()->{worker=null;active=null;if(isDestroyed()){finished.delete();return;}consume(v);counted=true;result=finished;before=beforeData;after=afterData;quota();js("onResult",before,after,"0",v);});
  }catch(Throwable e){runOnUiThread(()->{worker=null;active=null;js("onError",e instanceof OutOfMemoryError?"Telefon belleği yetersiz. Standart modu dene.":"İşlem tamamlanamadı: "+reason(e));});}finally{if(tmp!=null)tmp.delete();}});worker.start();
 }
 static int luminance(int p){
  return (54*((p>>16)&255)+183*((p>>8)&255)+19*(p&255)+128)>>8;
 }
 static int clipChannel(int v){return Math.max(0,Math.min(255,v));}
 static Bitmap balancePhoto(Bitmap input) throws IOException {
  int w=input.getWidth(), h=input.getHeight();
  int[] row=new int[w];
  long sum=0, squares=0, count=0;
  for(int y=0;y<h;y+=Math.max(1,h/128)){
   input.getPixels(row,0,w,0,y,w,1);
   for(int x=0;x<w;x+=Math.max(1,w/128)){
    if((row[x]>>>24)<128)continue;
    int l=luminance(row[x]);
    sum+=l; squares+=l*l; count++;
   }
  }
  if(count==0)return input;
  double mean=sum/(double)count;
  double spread=Math.sqrt(Math.max(0,squares/(double)count-mean*mean));
  double dark=Math.max(0,Math.min(1,(120-mean)/75));
  double bright=Math.max(0,Math.min(1,(mean-140)/70));
  double contrast=.11+.27*Math.max(0,1-spread/65);
  int[] lut=new int[256];
  for(int i=0;i<256;i++){
   double t=i/255.0;
   double v=i+i*(1-t)*((1.45*.40)*dark*(1-t)-.88*bright*t);
   double u=v/255;
   lut[i]=clipChannel((int)Math.round(v+contrast*4*u*(1-u)*(v-128)));
  }
  Bitmap dst=input.isMutable()?input:input.copy(Bitmap.Config.ARGB_8888,true);
  if(dst==null)throw new IOException("Fotoğraf hazırlanamadı");
  int[] prev=new int[w], next=new int[w], resultRow=new int[w];
  input.getPixels(row,0,w,0,0,w,1);
  System.arraycopy(row,0,prev,0,w);
  for(int y=0;y<h;y++){
   if(Thread.currentThread().isInterrupted()){
    if(dst!=input)dst.recycle();
    throw new IOException("İptal edildi");
   }
   input.getPixels(next,0,w,0,Math.min(h-1,y+1),w,1);
   for(int x=0;x<w;x++){
    int p=row[x], l=luminance(p);
    int avg=(luminance(prev[x])+luminance(next[x])+luminance(row[Math.max(0,x-1)])+luminance(row[Math.min(w-1,x+1)])+2)/4;
    int edge=l-avg;
    int detail=Math.min(12,Math.max(0,Math.abs(edge)-(dark>.5?6:3))/2)*Integer.signum(edge);
    int r=lut[(p>>16)&255], g=lut[(p>>8)&255], b=lut[p&255], mid=lut[l];
    resultRow[x]=(p&0xff000000)|(clipChannel(r+detail+(r-mid)/12)<<16)
      |(clipChannel(g+detail+(g-mid)/12)<<8)|clipChannel(b+detail+(b-mid)/12);
   }
   dst.setPixels(resultRow,0,w,0,y,w,1);
   int[] swap=prev;prev=row;row=next;next=swap;
  }
  return dst;
 }
 static double comparePixels(Bitmap src,Bitmap out){
  // Compare against ordinary bilinear resizing at matching output coordinates.
  Bitmap baseline=Engine.scale(src,out.getWidth(),out.getHeight());
  try{int w=out.getWidth(),h=out.getHeight(),step=Math.max(1,Math.max(w,h)/512);long sum=0,count=0;int[] a=new int[w],b=new int[w];for(int y=0;y<h;y+=step){baseline.getPixels(a,0,w,0,y,w,1);out.getPixels(b,0,w,0,y,w,1);for(int x=0;x<w;x+=step){for(int shift=0;shift<=16;shift+=8){sum+=Math.abs(((a[x]>>shift)&255)-((b[x]>>shift)&255));count++;}}}return sum/(double)Math.max(1,count);}finally{if(baseline!=src&&baseline!=out)baseline.recycle();}
 }
 static String reason(Throwable e){String m=e.getMessage();return m==null||m.trim().isEmpty()?e.getClass().getSimpleName():m.substring(0,Math.min(240,m.length()));}
 void saveResult(boolean clean){if(result==null||worker!=null)return;final File plain=result,src=retouched!=null?retouched:result;final int white=whitePercent;final boolean v=video,jpg=exportJpg,hd=exportHd;final int effect=exportEffect,amount=exportAmount,strength=exportStrength,light=exportLight;final Uri input=selected;js("onExportBusy",true);worker=new Thread(()->{File tmp=null;Uri uri=null;try{File export=src;if(v&&!clean){tmp=File.createTempFile("watermark_",".mp4",getCacheDir());Video.watermarked(this,Uri.fromFile(src),tmp,s->android.util.Log.d("Revelyra",s));export=tmp;}else if(!v){tmp=File.createTempFile("export_",jpg?".jpg":".png",getCacheDir());Bitmap b=readWhite(plain,src,white);if(b==null)throw new IOException("Görüntü okunamadı");Bitmap original=null,mixed=null,out=null;try{Bitmap base=b;if(strength<100){original=decode(input,3072);mixed=Effects.blend(original,b,strength);base=mixed;}out=Effects.apply(base,effect,amount);
 if(hd){
  int w=out.getWidth(),h=out.getHeight();
  double factor=Math.max(1.,Math.min(1.5,4096./Math.max(w,h)));
  if(original!=null&&original!=out){original.recycle();original=null;}
  if(mixed!=null&&mixed!=out){mixed.recycle();mixed=null;}
  if(b!=out)b.recycle();
  Bitmap scaled=Bitmap.createScaledBitmap(out,(int)Math.round(w*factor),(int)Math.round(h*factor),true);
  if(scaled!=out){out.recycle();out=scaled;}
 }
 if(!clean){
 if(!out.isMutable()){Bitmap marked=out.copy(Bitmap.Config.ARGB_8888,true);if(marked==null)throw new IOException("Filigran tamponu oluşturulamadı");out.recycle();out=marked;}
 Effects.mark(this,out);
}try(OutputStream os=new FileOutputStream(tmp)){if(!out.compress(jpg?Bitmap.CompressFormat.JPEG:Bitmap.CompressFormat.PNG,100,os))throw new IOException("Dosya yazılamadı");}}finally{if(original!=null)original.recycle();if(mixed!=null)mixed.recycle();if(out!=null)out.recycle();b.recycle();}export=tmp;}ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.DISPLAY_NAME,"REVELYRA_"+System.currentTimeMillis()+(v?".mp4":jpg?".jpg":".png"));values.put(MediaStore.MediaColumns.MIME_TYPE,v?"video/mp4":jpg?"image/jpeg":"image/png");values.put(MediaStore.MediaColumns.RELATIVE_PATH,v?"Movies/REVELYRA":"Pictures/REVELYRA");values.put(MediaStore.MediaColumns.IS_PENDING,1);uri=getContentResolver().insert(v?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);if(uri==null)throw new IOException("Galeri açılamadı");try(InputStream in=new FileInputStream(export);OutputStream out=getContentResolver().openOutputStream(uri)){if(out==null)throw new IOException("Galeri dosyası açılamadı");byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(uri,values,null,null);final Uri finished=uri;uri=null;runOnUiThread(()->{worker=null;roll();if(!counted){consume(v);counted=true;}saved=finished;quota();js("onExportBusy",false);js("onSaved",true,"REVELYRA albümüne kaydedildi.");});}catch(Throwable e){if(uri!=null)getContentResolver().delete(uri,null,null);runOnUiThread(()->{worker=null;js("onExportBusy",false);js("onSaved",false,"Kaydedilemedi: "+reason(e)+". Reklam ödülün korunuyor.");});}finally{if(tmp!=null)tmp.delete();}});worker.start();}
 void shareSavedOriginal(){if(saved==null)return;try{Intent send=new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM,saved).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);send.setClipData(android.content.ClipData.newRawUri("Revelyra original",saved));startActivity(Intent.createChooser(send,"Orijinal kalitede paylaş (belge)"));}catch(Exception e){js("onSaved",true,"Dosyayı WhatsApp üzerinden belge olarak seçebilirsin.");}}
 void openSaved(){if(saved==null)return;try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(saved,video?"video/mp4":"image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){js("onSaved",true,"REVELYRA albümünden açabilirsin.");}}
 void applyRetouch(int teeth,boolean reset) {
  if(result==null||video||worker!=null||adBusy) {
   js("onRetouchError","Rötuş şu anda kullanılamıyor.");
   return;
  }
  int intensity=Math.max(0,Math.min(100,teeth));
  int automatic=reset||intensity==0?0:100;
  final File base=result;
  js("onRetouchBusy",true);
  worker=new Thread(()->{
   File tmp=null;
   Bitmap original=null,edited=null;
   try {
    original=BitmapFactory.decodeFile(base.getAbsolutePath());
    if(original==null)throw new IOException("Fotoğraf okunamadı");
    Retouch.Output out=Retouch.apply(original,automatic);
    edited=out.bitmap;
    if(automatic>0&&!out.teeth) {
     runOnUiThread(()->{
      worker=null;
      js("onFaceMissing","Görünür diş bulunamadı. Dişlerin net göründüğü bir fotoğraf dene.");
     });
     return;
    }
    if(Thread.currentThread().isInterrupted())throw new IOException("Rötuş iptal edildi");
    boolean changed=automatic>0&&out.teeth;
    if(changed) {
     tmp=File.createTempFile("retouched_",".png",getCacheDir());
     try(OutputStream os=new FileOutputStream(tmp)) {
      if(!edited.compress(Bitmap.CompressFormat.PNG,100,os))throw new IOException("Rötuş yazılamadı");
     }
    }
    String preview=changed?previewFile(edited,"preview-white.png"):"";
    final File finished=tmp;
    tmp=null;
    String message=reset?"Rötuşlar sıfırlandı.":!changed?"Görüntüde değişiklik oluşmadı.":"Diş beyazlatma uygulandı.";
    runOnUiThread(()->{
     worker=null;
     if(isDestroyed()||!base.equals(result)) {
      if(finished!=null)finished.delete();
      return;
     }
     if(retouched!=null)retouched.delete();
     retouched=finished;
     whitePercent=intensity;js("onRetouched",preview,message,changed,intensity);
    });
   } catch(Throwable error) {
    runOnUiThread(()->{
     worker=null;
     js("onRetouchError","Rötuş uygulanamadı: "+reason(error));
    });
   } finally {
    if(original!=null)original.recycle();
    if(edited!=null)edited.recycle();
    if(tmp!=null)tmp.delete();
   }
  });
  worker.start();
 }
 void full(int effect,int amount,int strength,int light){if(result==null||worker!=null)return;final File plain=result,shown=retouched!=null?retouched:result;final int white=whitePercent;final Uri original=selected;Dialog d=new Dialog(this,android.R.style.Theme_Material_NoActionBar);LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);layout.setBackgroundColor(0xff07080e);Button close=new Button(this);close.setText("✕");close.setContentDescription("Kapat");close.setTextColor(0xfff7d7a5);close.setTextSize(20);android.graphics.drawable.GradientDrawable closeBg=new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,new int[]{0xff765135,0xff21160f});closeBg.setCornerRadius(80);closeBg.setStroke(2,0xffdbad72);close.setBackground(closeBg);close.setOnClickListener(v->d.dismiss());int dp=(int)(48*getResources().getDisplayMetrics().density);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp,dp);cp.gravity=android.view.Gravity.RIGHT;cp.setMargins(8,8,12,8);layout.addView(close,cp);if(video){VideoView vv=new VideoView(this);layout.addView(vv,new LinearLayout.LayoutParams(-1,0,1));MediaController ctl=new MediaController(this);ctl.setAnchorView(vv);vv.setMediaController(ctl);vv.setVideoPath(result.getAbsolutePath());d.setOnDismissListener(x->vv.stopPlayback());d.setContentView(layout);d.show();vv.start();}else{WebView w=new WebView(this);w.setBackgroundColor(0xff07080e);w.getSettings().setJavaScriptEnabled(true);w.getSettings().setBuiltInZoomControls(false);w.getSettings().setDisplayZoomControls(false);w.getSettings().setUseWideViewPort(true);w.getSettings().setLoadWithOverviewMode(true);w.getSettings().setAllowFileAccess(false);w.getSettings().setAllowContentAccess(false);w.setWebViewClient(new WebViewClient(){@Override public WebResourceResponse shouldInterceptRequest(WebView x,WebResourceRequest r){try{if("https://revelyra.local/full.png".equals(r.getUrl().toString())){
 if(plain.equals(shown)||white>=100)return new WebResourceResponse("image/png",null,new FileInputStream(shown));
 Bitmap adjusted=readWhite(plain,shown,white);
 if(adjusted==null)throw new IOException("Önizleme açılamadı");
 try{ByteArrayOutputStream data=new ByteArrayOutputStream();adjusted.compress(Bitmap.CompressFormat.PNG,100,data);
 return new WebResourceResponse("image/png",null,new ByteArrayInputStream(data.toByteArray()));}finally{adjusted.recycle();}
}if("https://revelyra.local/original".equals(r.getUrl().toString())&&original!=null){Bitmap src=decode(original,3072);try{ByteArrayOutputStream bytes=new ByteArrayOutputStream();if(!src.compress(Bitmap.CompressFormat.PNG,100,bytes))throw new IOException("Original preview failed");return new WebResourceResponse("image/png",null,new ByteArrayInputStream(bytes.toByteArray()));}finally{src.recycle();}}}catch(Exception ignored){}return null;}});layout.addView(w,new LinearLayout.LayoutParams(-1,0,1));int ef=Math.max(0,Math.min(6,effect));float fraction=Math.max(0,Math.min(100,amount))/100f;StringBuilder matrix=new StringBuilder();for(int j=0;j<20;j++){float val=Effects.MATRICES[0][j]+fraction*(Effects.MATRICES[ef][j]-Effects.MATRICES[0][j]);matrix.append(j%5==4?val/255f:val).append(' ');}String lightTable=Effects.lightTable(light);w.loadDataWithBaseURL("https://revelyra.local/","<meta name=viewport content='width=device-width,initial-scale=1'><style>body{margin:0;background:#07080e;color:white;font:14px system-ui}#c{position:fixed;inset:0;--p:50%;touch-action:none}img{position:absolute;width:100%;height:100%;object-fit:contain}#old{clip-path:inset(0 calc(100% - var(--p)) 0 0)}#line{position:absolute;left:var(--p);top:0;bottom:0;width:2px;background:#efc58c;pointer-events:none}#line:after{content:'‹ ›';position:absolute;top:50%;left:50%;transform:translate(-50%,-50%);border-radius:50%;background:#efc58c;color:#362417;width:40px;height:40px;display:grid;place-items:center}input{position:absolute;inset:0;width:100%;height:100%;margin:0;opacity:0}span{position:absolute;top:12px;background:#0009;padding:8px;border-radius:8px;pointer-events:none}</style><svg width='0' height='0' style='position:absolute'><filter id='fx' color-interpolation-filters='sRGB'><feColorMatrix type='matrix' values='"+matrix+"'/><feComponentTransfer><feFuncR type='table' tableValues='"+lightTable+"'/><feFuncG type='table' tableValues='"+lightTable+"'/><feFuncB type='table' tableValues='"+lightTable+"'/></feComponentTransfer></filter></svg><div id='c'><div style='position:absolute;inset:0;filter:url(#fx)'><img src='original'><img style='opacity:"+Math.max(0,Math.min(100,strength))/100f+"' src='full.png'></div><img id='old' src='original'><div id='line'></div><span style='left:12px'>ÖNCE</span><span style='right:12px'>SONRA</span><input id='r' type='range' min='0' max='100' value='50' aria-label='Karşılaştırma çizgisi' oninput='c.style.setProperty(\"--p\",this.value+\"%\")'></div><script>const c=document.getElementById('c'),r=document.getElementById('r'),old=document.getElementById('old'),layer=c.firstElementChild;const mask=document.createElement('div');mask.style.cssText='position:absolute;inset:0;overflow:hidden;pointer-events:none';c.insertBefore(mask,old);mask.appendChild(old);old.style.clipPath='none';r.style.display='none';let z=1,tx=0,ty=0,p=50,points=new Map(),kind='',last=null,pinch=null,tap=0,moved=false;function paint(){let bx=(z-1)*c.clientWidth/2,by=(z-1)*c.clientHeight/2;tx=Math.max(-bx,Math.min(bx,tx));ty=Math.max(-by,Math.min(by,ty));let tr='translate('+tx+'px,'+ty+'px) scale('+z+')';layer.style.transform=tr;old.style.transform=tr;mask.style.clipPath='inset(0 '+(100-p)+'% 0 0)';c.style.setProperty('--p',p+'%');}function xy(e){let b=c.getBoundingClientRect();return {x:e.clientX-b.left,y:e.clientY-b.top}}function pair(){let [a,b]=Array.from(points.values());return {x:(a.x+b.x)/2-c.clientWidth/2,y:(a.y+b.y)/2-c.clientHeight/2,d:Math.hypot(a.x-b.x,a.y-b.y)}}c.addEventListener('pointerdown',e=>{e.preventDefault();let a=xy(e);points.set(e.pointerId,a);c.setPointerCapture(e.pointerId);if(points.size===1){last=a;moved=false;kind=Math.abs(a.x-p*c.clientWidth/100)<30?'line':z>1?'pan':'line';}else if(points.size===2){pinch={...pair(),z,tx,ty};kind='pinch';moved=true;}});c.addEventListener('pointermove',e=>{if(!points.has(e.pointerId))return;e.preventDefault();let a=xy(e);points.set(e.pointerId,a);if(points.size===2&&pinch){let b=pair(),next=Math.max(1,Math.min(6,pinch.z*b.d/Math.max(1,pinch.d))),k=next/pinch.z;tx=b.x-(pinch.x-pinch.tx)*k;ty=b.y-(pinch.y-pinch.ty)*k;z=next;}else if(points.size===1&&last){if(Math.hypot(a.x-last.x,a.y-last.y)>2)moved=true;if(kind==='pan'){tx+=a.x-last.x;ty+=a.y-last.y;}else if(kind==='line'&&moved)p=Math.max(0,Math.min(100,a.x/c.clientWidth*100));last=a;}paint();});function up(e){points.delete(e.pointerId);if(points.size===1){last=Array.from(points.values())[0];kind=z>1?'pan':'line';pinch=null;moved=true;}else if(!points.size){if(!moved&&e.type==='pointerup'){let now=Date.now();if(now-tap<300){z=z>1?1:2.5;tx=ty=0;paint();tap=0;}else tap=now;}kind='';last=null;pinch=null;}}c.addEventListener('pointerup',up);c.addEventListener('pointercancel',up);paint();</script>","text/html","UTF-8",null);d.setOnDismissListener(x->w.destroy());d.setContentView(layout);d.show();}}
 @Override public void onBackPressed(){if(worker!=null||adBusy)return;js("goHome");}
 @Override protected void onDestroy(){photoAdHandler.removeCallbacksAndMessages(null);photoReward=null;if(subscription!=null)subscription.close();if(active!=null)active.cancelled=true;if(worker!=null)worker.interrupt();clearResult();if(banner!=null){banner.destroy();banner=null;}inter=null;web.destroy();super.onDestroy();}
}
