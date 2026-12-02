package com.xcology.livelens;

import android.content.ContentResolver;
import android.media.MediaRecorder;
import android.net.Uri;
import android.opengl.*;
import android.os.ParcelFileDescriptor;
import android.view.Surface;
import java.io.IOException;

// The encoder uses the preview's current GL context, on its render thread.
final class ClipWriter {
    interface Draw { void at(int width,int height); }
    private final ContentResolver resolver;
    private EGLDisplay display;
    private EGLSurface surface=EGL14.EGL_NO_SURFACE;
    private Surface input;
    private MediaRecorder recorder;
    private ParcelFileDescriptor file;
    private Uri item;
    private boolean started;
    private int width,height,frames;

    ClipWriter(ContentResolver resolver) { this.resolver=resolver; }
    void start(int w,int h) throws Exception {
        width=w; height=h;
        try {
            item=MediaOutput.create(resolver,true);
            file=resolver.openFileDescriptor(item,"rw");
            if(file==null) throw new IOException("Cannot open video");
            recorder=new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setVideoSize(width,height);
            recorder.setVideoFrameRate(30);
            recorder.setVideoEncodingBitRate(4_000_000);
            recorder.setOutputFile(file.getFileDescriptor());
            recorder.prepare(); input=recorder.getSurface();
            display=EGL14.eglGetCurrentDisplay();
            int[] id=new int[1],count=new int[1];
            if(!EGL14.eglQueryContext(display,EGL14.eglGetCurrentContext(),EGL14.EGL_CONFIG_ID,id,0))
                throw new IOException("Cannot query graphics context");
            EGLConfig[] config=new EGLConfig[1];
            if(!EGL14.eglChooseConfig(display,new int[]{EGL14.EGL_CONFIG_ID,id[0],EGL14.EGL_NONE},0,config,0,1,count,0) || count[0]!=1)
                throw new IOException("No encoder graphics configuration");
            surface=EGL14.eglCreateWindowSurface(display,config[0],input,new int[]{EGL14.EGL_NONE},0);
            if(surface==null || surface==EGL14.EGL_NO_SURFACE) throw new IOException("Cannot create encoder surface");
            recorder.start(); started=true;
        } catch(Exception e) { close(false); throw e; }
    }

    void write(Draw draw,long timeNs) throws IOException {
        EGLContext context=EGL14.eglGetCurrentContext();
        EGLSurface oldDraw=EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
        EGLSurface oldRead=EGL14.eglGetCurrentSurface(EGL14.EGL_READ);
        if(!EGL14.eglMakeCurrent(display,surface,surface,context)) throw new IOException("Encoder surface unavailable");
        try {
            draw.at(width,height);
            if(!EGLExt.eglPresentationTimeANDROID(display,surface,timeNs) || !EGL14.eglSwapBuffers(display,surface))
                throw new IOException("Video frame could not be encoded");
            frames++;
        } finally {
            if(!EGL14.eglMakeCurrent(display,oldDraw,oldRead,context)) throw new IOException("Lost preview surface");
        }
    }

    boolean close(boolean keep) {
        boolean valid=keep && frames>0;
        if(surface!=null && surface!=EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(display,surface); surface=EGL14.EGL_NO_SURFACE;
        }
        if(recorder!=null) {
            if(started) try { recorder.stop(); } catch(RuntimeException e) { valid=false; }
            recorder.release(); recorder=null; started=false;
        }
        if(input!=null) { input.release(); input=null; }
        if(file!=null) { try { file.close(); } catch(IOException ignored) { valid=false; } file=null; }
        if(item!=null) {
            try {
                if(valid) MediaOutput.publish(resolver,item); else resolver.delete(item,null,null);
            } catch(Exception e) {
                valid=false; try { resolver.delete(item,null,null); } catch(RuntimeException ignored) { }
            }
            item=null;
        }
        return valid;
    }
}
