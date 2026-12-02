package com.xcology.livelens;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.facemesh.FaceMeshDetection;
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class AndroidPipelineTest {
    @Test public void realModelAndRendererChangePortraitButPreserveBackground() throws Exception {
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        Context app=instrumentation.getTargetContext();
        Bitmap portrait;
        try(InputStream in=instrumentation.getContext().getAssets().open("portrait.jpg")) {
            portrait=BitmapFactory.decodeStream(in);
        }
        var detector=FaceMeshDetection.getClient(new FaceMeshDetectorOptions.Builder().setUseCase(FaceMeshDetectorOptions.FACE_MESH).build());
        LensData.Portrait reference;
        try {
            var meshes=Tasks.await(detector.process(InputImage.fromBitmap(portrait,0)),30,TimeUnit.SECONDS);
            assertEquals(1,meshes.size());
            reference=new LensData.Portrait(app,portrait,meshes.get(0));
            assertEquals(936,reference.uv.length);
            assertTrue(reference.triangles.length>1000);
            var blank=Bitmap.createBitmap(640,480,Bitmap.Config.ARGB_8888);
            blank.eraseColor(Color.GRAY);
            assertTrue(Tasks.await(detector.process(InputImage.fromBitmap(blank,0)),30,TimeUnit.SECONDS).isEmpty());
        } finally { detector.close(); }

        Bitmap tinted=portrait.copy(Bitmap.Config.ARGB_8888,true);
        Paint overlay=new Paint(); overlay.setColor(0xb02858cb);
        new Canvas(tinted).drawRect(0,0,tinted.getWidth(),tinted.getHeight(),overlay);
        EGLDisplay display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] value=new int[1];
        assertTrue(EGL14.eglInitialize(display,value,0,new int[1],0));
        int[] attrs={EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_NONE};
        EGLConfig[] configs=new EGLConfig[1];
        assertTrue(EGL14.eglChooseConfig(display,attrs,0,configs,0,1,value,0)); assertEquals(1,value[0]);
        EGLContext context=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,
            new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
        int w=portrait.getWidth(),h=portrait.getHeight();
        EGLSurface surface=EGL14.eglCreatePbufferSurface(display,configs[0],
            new int[]{EGL14.EGL_WIDTH,w,EGL14.EGL_HEIGHT,h,EGL14.EGL_NONE},0);
        try {
            assertTrue(EGL14.eglMakeCurrent(display,surface,surface,context));
            LensRenderer renderer=new LensRenderer(app,(active,message)->{});
            renderer.onSurfaceCreated(null,null); renderer.onSurfaceChanged(null,w,h);
            renderer.portrait=reference; renderer.mirror=false; renderer.illumination=0; renderer.shape=0;
            renderer.frame=new LensData.Frame(tinted,reference.uv,reference.luma,1);
            renderer.compare=true; renderer.onDrawFrame(null);
            ByteBuffer before=read(w,h);
            renderer.compare=false; renderer.onDrawFrame(null);
            ByteBuffer after=read(w,h);
            assertEquals(0,diff(before,after,4*(2*w+2)));
            int changed=0;
            for(int i=0;i<w*h;i++) if(diff(before,after,i*4)>25) changed++;
            assertTrue("Effect must change a visible face region: "+changed,changed>500);
            renderer.headAmount=0; renderer.onDrawFrame(null);
            ByteBuffer faceOnly=read(w,h);
            int above=0,below=0;
            for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
                if(diff(faceOnly,after,4*((h-1-y)*w+x))<18) continue;
                float u=reference.head.u((x+.5f)/w,(y+.5f)/h);
                float v=reference.head.v((x+.5f)/w,(y+.5f)/h);
                if(v<.08f || (Math.abs(u)>.51f && v<.85f)) above++;
                if(v>1.025f && Math.abs(u)<.48f) below++;
            }
            assertTrue("Expected the source head silhouette, got "+above+" pixels",above>30);
            assertTrue("Expected exposed neck transfer, got "+below+" pixels",below>25);

            float[] open=reference.uv.clone();
            float mouthWidth=.19f,left=.40f,top=.50f;
            int[] upper={78,191,80,81,82,13,312,311,310,415,308};
            int[] lower={78,95,88,178,87,14,317,402,318,324,308};
            for(int i=0;i<upper.length;i++) {
                float t=i/10f,arch=(float)Math.sin(t*Math.PI);
                open[upper[i]*2]=open[lower[i]*2]=left+t*mouthWidth;
                open[upper[i]*2+1]=top-.012f*arch;
                open[lower[i]*2+1]=top+.047f*arch;
            }
            renderer.frame=new LensData.Frame(tinted,open,reference.luma,2);
            renderer.teeth=0; renderer.onDrawFrame(null); ByteBuffer noTeeth=read(w,h);
            renderer.teeth=1; renderer.onDrawFrame(null); ByteBuffer teeth=read(w,h);
            int upperPixels=0,lowerPixels=0;
            for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
                if(diff(noTeeth,teeth,4*((h-1-y)*w+x))<12) continue;
                float u=(x+.5f)/w,v=(y+.5f)/h;
                assertTrue("Enamel escaped mouth bounds",u>=left-.002f && u<=left+mouthWidth+.002f && v>=top-.014f && v<=top+.05f);
                if(v<top+.014f) upperPixels++;
                if(v>top+.026f) lowerPixels++;
            }
            assertTrue("Missing upper or lower arch",upperPixels>15 && lowerPixels>7);
            for(int i=0;i<upper.length;i++) open[lower[i]*2+1]=open[upper[i]*2+1];
            renderer.onDrawFrame(null); ByteBuffer closed=read(w,h);
            renderer.teeth=0; renderer.onDrawFrame(null);
            assertEquals("Closed lips should hide teeth",closed,read(w,h));
            renderer.frame=new LensData.Frame(tinted,null,0,3); renderer.onDrawFrame(null);
            assertEquals("Losing the face must return the original preview",before,read(w,h));
        } finally {
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display,surface); EGL14.eglDestroyContext(display,context); EGL14.eglTerminate(display);
        }
    }
    private static ByteBuffer read(int w,int h) {
        ByteBuffer bytes=ByteBuffer.allocateDirect(w*h*4);
        GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,bytes);
        assertEquals(GLES20.GL_NO_ERROR,GLES20.glGetError());
        return bytes;
    }
    private static int diff(ByteBuffer a,ByteBuffer b,int i) {
        return Math.abs((a.get(i)&255)-(b.get(i)&255))+Math.abs((a.get(i+1)&255)-(b.get(i+1)&255))
            +Math.abs((a.get(i+2)&255)-(b.get(i+2)&255));
    }
}
