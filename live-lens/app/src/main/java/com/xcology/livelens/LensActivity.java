package com.xcology.livelens;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.*;
import android.provider.Settings;
import android.util.Size;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.facemesh.*;
import java.io.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class LensActivity extends ComponentActivity {
    private static final int BG=0xff0e1818, PANEL=0xff192625, INK=0xffe6f6ed, DIM=0xffaec4bc, MINT=0xff7ce4bd;
    private final ExecutorService analysis=Executors.newSingleThreadExecutor(), files=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicInteger session=new AtomicInteger(), referenceVersion=new AtomicInteger();
    private GLSurfaceView preview;
    private LensRenderer renderer;
    private ProcessCameraProvider provider;
    private CameraFrames analyzer;
    private TextView status, reference, cameraButton,record, compareButton, photoButton;
    private boolean foreground, bound, recording, recordPending;
    private volatile boolean finished;
    private boolean front=true;
    private ActivityResultLauncher<String[]> picker;
    private ActivityResultLauncher<String> permission;
    private long lastStatusTime;
    private String lastStatus="";
    private String portraitUri="";
    private static final String REFERENCE="portrait";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        picker=registerForActivityResult(new ActivityResultContracts.OpenDocument(),uri->{
            if(uri!=null) loadReference(uri,false);
        });
        permission=registerForActivityResult(new ActivityResultContracts.RequestPermission(),granted->{
            if(granted) bind(); else status.setText("Camera permission needed");
        });
        buildScreen();
        portraitUri=getPreferences(MODE_PRIVATE).getString(REFERENCE,"");
        if(!portraitUri.isEmpty()) loadReference(Uri.parse(portraitUri),true);
        var camera=ProcessCameraProvider.getInstance(this);
        camera.addListener(()->{
            if(finished) return;
            try { provider=camera.get(); bind(); }
            catch(Exception e) { status.setText("Camera service unavailable"); }
        },ContextCompat.getMainExecutor(this));
        if(state==null && !hasCameraPermission()) permission.launch(Manifest.permission.CAMERA);
    }

    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private GradientDrawable rounded(int color,int radius) {
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private TextView text(String s,int sp,int color) {
        TextView v=new TextView(this); v.setText(s); v.setTextSize(sp); v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL); return v;
    }
    private Button action(String title,boolean primary) {
        Button b=new Button(this); b.setAllCaps(false); b.setText(title); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0); b.setTextSize(14); b.setPadding(dp(6),0,dp(6),0);
        b.setTextColor(primary?BG:INK); b.setBackground(rounded(primary?MINT:0xff273b37,12)); return b;
    }
    private LinearLayout row(LinearLayout parent,int height) {
        LinearLayout r=new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r,-1,dp(height)); return r;
    }
    private void buttonSlot(LinearLayout row,View b) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(44),1); p.setMargins(dp(2),0,dp(2),0); row.addView(b,p);
    }
    private interface Adjust { void set(float f); }
    private void slider(LinearLayout owner,String label,int start,Adjust update) {
        LinearLayout r=row(owner,40); TextView name=text(label,14,INK);
        r.addView(name,dp(106),-1); SeekBar s=new SeekBar(this);
        int initial=getPreferences(MODE_PRIVATE).getInt(label,start);
        s.setMax(100); s.setProgress(initial); s.setContentDescription(label);
        s.setProgressTintList(ColorStateList.valueOf(MINT)); s.setThumbTintList(ColorStateList.valueOf(MINT));
        r.addView(s,new LinearLayout.LayoutParams(0,-1,1));
        TextView n=text(initial+"%",12,DIM); n.setGravity(Gravity.END|Gravity.CENTER_VERTICAL); r.addView(n,dp(45),-1);
        update.set(initial/100f);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar,int v,boolean user) { update.set(v/100f); n.setText(v+"%"); preview.requestRender(); }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) { getPreferences(MODE_PRIVATE).edit().putInt(label,bar.getProgress()).apply(); }
        });
    }

    private void buildScreen() {
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom()); return insets;
        });
        if(Build.VERSION.SDK_INT<35) root.setOnApplyWindowInsetsListener(null);
        setContentView(root);
        LinearLayout header=row(root,52); header.setPadding(dp(16),0,dp(16),0);
        TextView title=text("Live Lens · Head & Neck",18,INK); title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        header.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        Button flip=action("Flip camera",false); flip.setOnClickListener(v->cameraAction()); cameraButton=flip; header.addView(flip,dp(110),dp(38));
        FrameLayout finder=new FrameLayout(this); root.addView(finder,new LinearLayout.LayoutParams(-1,0,1));
        preview=new GLSurfaceView(this); preview.setEGLContextClientVersion(2); preview.setEGLConfigChooser(LensRenderer.configChooser());
        preview.setPreserveEGLContextOnPause(true);
        renderer=new LensRenderer(getApplicationContext(),(active,message)->main.post(()->{
            if(finished) return;
            recording=active; recordPending=false;
            record.setText(active?"Stop clip":"Record clip");
            if(active) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if(foreground || !active) note(message);
        }));
        preview.setRenderer(renderer); preview.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        finder.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        status=text("Starting camera…",12,INK); status.setBackground(rounded(0xcc172823,16));
        status.setPadding(dp(12),dp(6),dp(12),dp(6));
        FrameLayout.LayoutParams hud=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);
        hud.setMargins(dp(12),dp(10),dp(12),0); finder.addView(status,hud);
        ScrollView options=new ScrollView(this); options.setFillViewport(false);
        int available=Math.round(getResources().getDisplayMetrics().heightPixels/getResources().getDisplayMetrics().density);
        root.addView(options,-1,dp(Math.min(300,Math.max(135,available*36/100))));
        LinearLayout panel=new LinearLayout(this); panel.setPadding(dp(12),dp(5),dp(12),dp(8));
        panel.setOrientation(LinearLayout.VERTICAL); panel.setBackgroundColor(PANEL); options.addView(panel);
        LinearLayout portraitRow=row(panel,50);
        reference=text("Choose a head-and-neck photo",13,DIM); portraitRow.addView(reference,new LinearLayout.LayoutParams(0,-1,1));
        Button pick=action("Choose portrait",true); portraitRow.addView(pick,dp(132),dp(40));
        pick.setOnClickListener(v->picker.launch(new String[]{"image/*"}));
        slider(panel,"Strength",100,v->renderer.strength=v);
        slider(panel,"Face shape",65,v->renderer.shape=v);
        slider(panel,"Soft edges",36,v->renderer.feather=.012f+v*.12f);
        slider(panel,"Match light",25,v->renderer.illumination=v);
        slider(panel,"Head & neck",100,v->renderer.headAmount=v);
        slider(panel,"Teeth",82,v->renderer.teeth=v);
        LinearLayout buttons=row(root,54);
        Button compare=action("Compare",false); compareButton=compare; buttonSlot(buttons,compare);
        compare.setOnClickListener(v->{
            renderer.compare=!renderer.compare; compare.setText(renderer.compare?"Show effect":"Compare");
            compare.setSelected(renderer.compare); preview.requestRender();
        });
        Button photo=action("Save photo",false); photoButton=photo; buttonSlot(buttons,photo); photo.setOnClickListener(v->savePhoto());
        Button take=action("Record clip",true); record=take; buttonSlot(buttons,take); take.setOnClickListener(v->toggleClip());
    }

    private void note(String message) { Toast.makeText(this,message,Toast.LENGTH_SHORT).show(); }
    private boolean hasCameraPermission() { return checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED; }
    private void cameraAction() {
        if(!hasCameraPermission()) {
            if(shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) permission.launch(Manifest.permission.CAMERA);
            else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
            return;
        }
        if(recording || recordPending) { note("Stop the clip before switching cameras."); return; }
        if(provider==null) return;
        try {
            if(!provider.hasCamera(front?CameraSelector.DEFAULT_BACK_CAMERA:CameraSelector.DEFAULT_FRONT_CAMERA)) { note("Other camera unavailable"); return; }
            releaseCamera(); front=!front; bind();
        } catch(CameraInfoUnavailableException e) { note("Unable to switch cameras"); }
    }

    private void bind() {
        if(finished || !foreground || bound || provider==null) return;
        if(!hasCameraPermission()) { status.setText("Enable camera to begin"); cameraButton.setText("Enable camera"); return; }
        int id=session.incrementAndGet();
        try {
            CameraSelector lens=front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA;
            if(!provider.hasCamera(lens)) {
                front=!front; lens=front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA;
            }
            renderer.mirror=front; lastStatus=""; cameraButton.setText("Flip camera");
            ImageAnalysis stream=new ImageAnalysis.Builder().setTargetResolution(new Size(720,960))
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setOutputImageRotationEnabled(true)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
            stream.setTargetRotation(preview.getDisplay()!=null?preview.getDisplay().getRotation():Surface.ROTATION_0);
            analyzer=new CameraFrames(()->renderer.portrait!=null && renderer.headAmount>0,(f,s)->{
                if(finished || session.get()!=id) return;
                renderer.frame=f; preview.requestRender();
                long now=SystemClock.elapsedRealtime();
                if(!s.equals(lastStatus) && now-lastStatusTime>350) {
                    lastStatus=s; lastStatusTime=now;
                    main.post(()->{ if(session.get()==id && !finished) status.setText(s); });
                }
            });
            stream.setAnalyzer(analysis,analyzer); provider.bindToLifecycle(this,lens,stream); bound=true;
            status.setText("Starting camera…");
        } catch(Exception e) { releaseCamera(); status.setText("Could not open camera"); }
    }
    private void releaseCamera() {
        session.incrementAndGet(); bound=false;
        if(provider!=null) provider.unbindAll();
        CameraFrames old=analyzer; analyzer=null;
        if(old!=null) analysis.execute(old::close);
        renderer.frame=null; preview.requestRender();
    }

    private void loadReference(Uri uri,boolean restoring) {
        int ticket=referenceVersion.incrementAndGet(); reference.setText("Reading portrait…");
        files.execute(()->{
            try {
                ImageDecoder.Source source=ImageDecoder.createSource(getContentResolver(),uri);
                Bitmap image=ImageDecoder.decodeBitmap(source,(decoder,info,src)->{
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                    float scale=Math.min(1f,1400f/Math.max(w,h));
                    decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
                });
                FaceMeshDetector model=FaceMeshDetection.getClient(new FaceMeshDetectorOptions.Builder().setUseCase(FaceMeshDetectorOptions.FACE_MESH).build());
                List<FaceMesh> found;
                try { found=Tasks.await(model.process(InputImage.fromBitmap(image,0))); }
                finally { model.close(); }
                if(found.size()!=1) throw new IOException(found.isEmpty()?"Choose a sharper, front-facing portrait.":"Choose a portrait with one face.");
                if(found.get(0).getBoundingBox().width()<100) throw new IOException("Crop closer to the face and try again.");
                LensData.Portrait result=new LensData.Portrait(getApplicationContext(),image,found.get(0));
                main.post(()->{
                    if(finished || ticket!=referenceVersion.get()) return;
                    renderer.portrait=result; renderer.compare=false; compareButton.setText("Compare");
                    reference.setText("Portrait ready"); preview.requestRender();
                    if(!restoring) remember(uri);
                });
            } catch(Exception e) {
                String detail=(e instanceof IOException && e.getMessage()!=null &&
                    (e.getMessage().startsWith("Choose") || e.getMessage().startsWith("Crop")))?e.getMessage():"Could not read that portrait.";
                main.post(()->{
                    if(finished || ticket!=referenceVersion.get()) return;
                    if(restoring) forget();
                    reference.setText(renderer.portrait==null?"Choose a portrait":"Previous portrait active"); note(detail);
                });
            }
        });
    }
    private void forget() {
        if(!portraitUri.isEmpty()) {
            try { getContentResolver().releasePersistableUriPermission(Uri.parse(portraitUri),Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch(SecurityException ignored) {}
        }
        portraitUri=""; getPreferences(MODE_PRIVATE).edit().remove(REFERENCE).apply();
    }
    private void remember(Uri uri) {
        if(uri.toString().equals(portraitUri)) return;
        forget();
        try {
            getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            portraitUri=uri.toString(); getPreferences(MODE_PRIVATE).edit().putString(REFERENCE,portraitUri).apply();
        } catch(SecurityException ignored) { /* Some providers allow access for the current session only. */ }
    }

    private void toggleClip() {
        if(recordPending || !foreground) return;
        if(renderer.frame==null) { note("Wait for the camera preview."); return; }
        recordPending=true;
        if(recording) preview.queueEvent(renderer::stopClip);
        else { preview.queueEvent(renderer::startClip); preview.requestRender(); }
    }
    private void savePhoto() {
        LensData.Frame f=renderer.frame;
        if(f==null || preview.getWidth()<1 || preview.getHeight()<1) { note("Wait for the camera preview."); return; }
        int w=preview.getWidth(),h=preview.getHeight();
        float fit=Math.min((float)w/f.bitmap.getWidth(),(float)h/f.bitmap.getHeight());
        int fw=Math.max(1,Math.min(w,Math.round(f.bitmap.getWidth()*fit)));
        int fh=Math.max(1,Math.min(h,Math.round(f.bitmap.getHeight()*fit)));
        int x=(w-fw)/2,y=(h-fh)/2;
        Bitmap photo=Bitmap.createBitmap(fw,fh,Bitmap.Config.ARGB_8888); photoButton.setEnabled(false);
        try {
            PixelCopy.request(preview,new Rect(x,y,x+fw,y+fh),photo,result->{
                if(finished) { photo.recycle(); return; }
                if(result!=PixelCopy.SUCCESS) { photo.recycle(); photoButton.setEnabled(true); note("Preview unavailable. Try again."); return; }
                files.execute(()->{
                    Uri item=null; boolean saved=false;
                    try {
                        item=MediaOutput.create(getContentResolver(),false);
                        try(OutputStream out=getContentResolver().openOutputStream(item)) {
                            if(out==null || !photo.compress(Bitmap.CompressFormat.JPEG,94,out)) throw new IOException();
                        }
                        MediaOutput.publish(getContentResolver(),item); saved=true;
                    } catch(Exception ignored) {} finally {
                        photo.recycle();
                        if(!saved && item!=null) { try { getContentResolver().delete(item,null,null); } catch(RuntimeException ignored) {} }
                    }
                    String message=saved?"Photo saved to Pictures/Xcology":"Unable to save photo";
                    main.post(()->{ if(!finished) { photoButton.setEnabled(true); note(message); } });
                });
            },main);
        } catch(RuntimeException e) { photo.recycle(); photoButton.setEnabled(true); note("Preview unavailable. Try again."); }
    }
    @Override public void onResume() {
        super.onResume(); foreground=true; preview.onResume(); bind();
    }
    @Override public void onPause() {
        foreground=false;
        preview.queueEvent(renderer::stopClip); releaseCamera(); preview.onPause(); super.onPause();
    }
    @Override public void onDestroy() {
        finished=true; referenceVersion.incrementAndGet(); analysis.shutdown(); files.shutdown(); super.onDestroy();
    }
}
