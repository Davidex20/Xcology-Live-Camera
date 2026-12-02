package com.xcology.livelens;

import android.graphics.Bitmap;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.*;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;

final class ShoulderTracker implements AutoCloseable {
    private final PoseDetector detector;
    ShoulderTracker(boolean stream) {
        detector=PoseDetection.getClient(new PoseDetectorOptions.Builder().setDetectorMode(
            stream?PoseDetectorOptions.STREAM_MODE:PoseDetectorOptions.SINGLE_IMAGE_MODE).build());
    }
    float[] read(Bitmap bitmap) {
        try {
            var pose=Tasks.await(detector.process(InputImage.fromBitmap(bitmap,0)));
            var a=pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER);
            var b=pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER);
            if(a==null || b==null || Math.min(a.getInFrameLikelihood(),b.getInFrameLikelihood())<.65f) return null;
            if(a.getPosition().x>b.getPosition().x) { var tmp=a; a=b; b=tmp; }
            float w=bitmap.getWidth(),h=bitmap.getHeight();
            return new float[]{a.getPosition().x/w,a.getPosition().y/h,b.getPosition().x/w,b.getPosition().y/h};
        } catch(Exception e) {
            if(e instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        }
    }
    @Override public void close() { detector.close(); }
}
