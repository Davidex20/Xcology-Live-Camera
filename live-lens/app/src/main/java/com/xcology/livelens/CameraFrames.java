package com.xcology.livelens;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.os.SystemClock;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.facemesh.*;
import java.util.List;
import java.util.function.BooleanSupplier;

final class CameraFrames implements ImageAnalysis.Analyzer,AutoCloseable {
    interface Sink { void show(LensData.Frame frame,String state); }
    private final FaceMeshDetector detector=FaceMeshDetection.getClient(new FaceMeshDetectorOptions.Builder().setUseCase(FaceMeshDetectorOptions.FACE_MESH).build());
    private final MeshMath.Smoother smooth=new MeshMath.Smoother();
    private final Sink sink;
    private float lastLight=Float.NaN;
    private final BooleanSupplier needsNeck;
    private ShoulderTracker pose;
    private float[] shoulders;
    private long poseTime;
    CameraFrames(BooleanSupplier needsNeck,Sink sink) { this.needsNeck=needsNeck; this.sink=sink; }

    private void updateShoulders(Bitmap small,long now) {
        if(!needsNeck.getAsBoolean()) { shoulders=null; poseTime=0; return; }
        if(now-poseTime<110) return;
        if(pose==null) pose=new ShoulderTracker(true);
        float[] next=pose.read(small);
        if(next!=null && shoulders!=null && now-poseTime<350) {
            for(int i=0;i<4;i++) next[i]=.68f*next[i]+.32f*shoulders[i];
        }
        shoulders=next; poseTime=now;
    }

    @Override public void analyze(ImageProxy proxy) {
        Bitmap image;
        long time=proxy.getImageInfo().getTimestamp();
        try {
            image=proxy.toBitmap();
            int rotation=proxy.getImageInfo().getRotationDegrees();
            if(rotation!=0) {
                Matrix matrix=new Matrix(); matrix.postRotate(rotation);
                Bitmap rotated=Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),matrix,true);
                if(image!=rotated) image.recycle();
                image=rotated;
            }
        } catch(RuntimeException e) { sink.show(null,"Camera frame unavailable"); return; }
        finally { proxy.close(); }

        Bitmap small=image;
        int longest=Math.max(image.getWidth(),image.getHeight());
        if(longest>640) {
            float ratio=640f/longest;
            small=Bitmap.createScaledBitmap(image,Math.max(1,Math.round(image.getWidth()*ratio)),
                Math.max(1,Math.round(image.getHeight()*ratio)),true);
        }
        float[] uv=null; String state;
        try {
            List<FaceMesh> faces=Tasks.await(detector.process(InputImage.fromBitmap(small,0)));
            if(faces.size()==1) {
                uv=LensData.coordinates(faces.get(0),small.getWidth(),small.getHeight());
                float light=LensData.cheekLuma(small,uv);
                lastLight=Float.isNaN(lastLight)?light:lastLight+.26f*(light-lastLight);
                smooth.update(uv,SystemClock.elapsedRealtime(),(float)small.getHeight()/small.getWidth());
                updateShoulders(small,SystemClock.elapsedRealtime());
                state="Face tracked";
            } else {
                reset(); state=faces.isEmpty()?"Move your face into view":"Keep one face in view";
            }
        } catch(Exception e) {
            if(e instanceof InterruptedException) Thread.currentThread().interrupt();
            reset(); state="Face tracking unavailable";
        } finally { if(small!=image) small.recycle(); }
        sink.show(new LensData.Frame(image,uv,Float.isNaN(lastLight)?.5f:lastLight,time,shoulders),state);
    }
    private void reset() { smooth.clear(); lastLight=Float.NaN; shoulders=null; poseTime=0; }
    @Override public void close() { detector.close(); if(pose!=null) pose.close(); }
}
