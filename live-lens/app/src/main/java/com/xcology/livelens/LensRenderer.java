package com.xcology.livelens;

import static android.opengl.GLES20.*;
import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import java.nio.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

final class LensRenderer implements GLSurfaceView.Renderer {
    interface Events { void recording(boolean active,String message); }
    private final Context context;
    private final Events events;
    volatile LensData.Frame frame;
    volatile LensData.Portrait portrait;
    volatile float strength=1, feather=.055f, illumination=.25f, shape=.65f;
    volatile float headAmount=1, teeth=.82f;
    volatile boolean compare, mirror=true;
    private final FloatBuffer quad=floats(new float[]{0,0, 0,1, 1,0, 1,1});
    private final FloatBuffer solid=floats(new float[]{1,1,1,1});
    private final FloatBuffer meshPositions=buffer(MeshMath.POINTS*2), meshUV=buffer(MeshMath.POINTS*2),
        meshEdges=buffer(MeshMath.POINTS);
    private final float[] shaped=new float[MeshMath.POINTS*2];
    private final FloatBuffer headPositions=buffer(HeadRig.SIZE*2),headUV=buffer(HeadRig.SIZE*2);
    private final float[] headGrid=new float[HeadRig.SIZE*2];
    private final ShortBuffer headIndices;
    private final SmileMesh smile=new SmileMesh();
    private final FloatBuffer lips=buffer(SmileMesh.VERTICES*2),dentalUV=buffer(SmileMesh.VERTICES*2),
        lipGaps=buffer(SmileMesh.VERTICES);
    private final int[] textures=new int[3];
    private int layer;
    private float headAlpha,teethAlpha,frameLight;
    private ShortBuffer meshIndices;
    private short[] scratch;
    private int program, pos, uv, edge, scale, direction, gain, mix, soften, sharpen, texel;
    private int width,height,count;
    private Bitmap uploadedFrame;
    private LensData.Portrait uploadedPortrait;
    private ClipWriter clip;
    private long encoded=-1;
    private static FloatBuffer buffer(int n) {
        return ByteBuffer.allocateDirect(n*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }
    private static FloatBuffer floats(float[] a) { FloatBuffer b=buffer(a.length); fill(b,a); return b; }
    private static void fill(FloatBuffer b,float[] a) { b.clear(); b.put(a); b.flip(); }
    LensRenderer(Context context,Events events) { this.context=context; this.events=events;
        short[] indices=HeadRig.triangles();
        headIndices=ByteBuffer.allocateDirect(indices.length*2).order(ByteOrder.nativeOrder()).asShortBuffer();
        headIndices.put(indices).flip();
    }

    static GLSurfaceView.EGLConfigChooser configChooser() {
        return (egl,display)->{
            int[] count=new int[1];
            javax.microedition.khronos.egl.EGLConfig[] configs=new javax.microedition.khronos.egl.EGLConfig[1];
            // Try an RGB888 window configuration compatible with MediaRecorder first.
            for(int[] attrs:new int[][]{
                {0x3040,4,0x3033,4,0x3024,8,0x3023,8,0x3022,8,0x3142,1,0x3038},
                {0x3040,4,0x3033,4,0x3024,8,0x3023,8,0x3022,8,0x3038}}) {
                if(egl.eglChooseConfig(display,attrs,configs,1,count) && count[0]>0) return configs[0];
            }
            throw new IllegalStateException("OpenGL ES 2 window unavailable");
        };
    }
    private int shader(int type,int resource) {
        String source;
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(context.getResources().openRawResource(resource),StandardCharsets.UTF_8))) {
            StringBuilder out=new StringBuilder(); String line;
            while((line=reader.readLine())!=null) out.append(line).append('\n');
            source=out.toString();
        } catch(IOException e) { throw new IllegalStateException(e); }
        int id=glCreateShader(type); glShaderSource(id,source); glCompileShader(id);
        int[] status=new int[1]; glGetShaderiv(id,GL_COMPILE_STATUS,status,0);
        if(status[0]==0) throw new IllegalStateException(glGetShaderInfoLog(id));
        return id;
    }

    @Override public void onSurfaceCreated(GL10 ignored,EGLConfig cfg) {
        int vertex=shader(GL_VERTEX_SHADER,R.raw.lens_vertex),fragment=shader(GL_FRAGMENT_SHADER,R.raw.lens_fragment);
        program=glCreateProgram(); glAttachShader(program,vertex); glAttachShader(program,fragment); glLinkProgram(program);
        int[] status=new int[1]; glGetProgramiv(program,GL_LINK_STATUS,status,0);
        if(status[0]==0) throw new IllegalStateException(glGetProgramInfoLog(program));
        glDeleteShader(vertex); glDeleteShader(fragment); glUseProgram(program);
        pos=glGetAttribLocation(program,"aPosition"); uv=glGetAttribLocation(program,"aTexture");
        edge=glGetAttribLocation(program,"aEdge"); scale=uniform("uScale"); direction=uniform("uMirror");
        gain=uniform("uLightGain"); mix=uniform("uStrength"); soften=uniform("uFeather");
        sharpen=uniform("uDetail"); texel=uniform("uTexel");
        glUniform1i(uniform("uImage"),0); glUniform1i(uniform("uMatte"),1); layer=uniform("uLayer");
        glEnableVertexAttribArray(pos); glEnableVertexAttribArray(uv); glEnableVertexAttribArray(edge);
        glGenTextures(textures.length,textures,0);
        for(int texture:textures) {
            glBindTexture(GL_TEXTURE_2D,texture);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        }
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        glClearColor(.025f,.035f,.035f,1);
        uploadedFrame=null; uploadedPortrait=null;
    }
    private int uniform(String name) { return glGetUniformLocation(program,name); }
    @Override public void onSurfaceChanged(GL10 gl,int w,int h) { width=w; height=h; }
    @Override public void onDrawFrame(GL10 gl) {
        LensData.Frame current=frame;
        LensData.Portrait ref=portrait;
        if(current==null) { glClear(GL_COLOR_BUFFER_BIT); return; }
        Bitmap image=current.bitmap;
        if(uploadedFrame!=image) {
            glBindTexture(GL_TEXTURE_2D,textures[0]);
            if(uploadedFrame!=null && uploadedFrame.getWidth()==image.getWidth() && uploadedFrame.getHeight()==image.getHeight())
                GLUtils.texSubImage2D(GL_TEXTURE_2D,0,0,0,image);
            else GLUtils.texImage2D(GL_TEXTURE_2D,0,image,0);
            uploadedFrame=image;
        }
        if(ref!=uploadedPortrait) {
            if(ref!=null) {
                glBindTexture(GL_TEXTURE_2D,textures[1]); GLUtils.texImage2D(GL_TEXTURE_2D,0,ref.bitmap,0);
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D,textures[2]);
                ByteBuffer mask=ByteBuffer.allocateDirect(ref.matte.length);
                mask.put(ref.matte).flip();
                glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE,PortraitMatte.SIDE,PortraitMatte.SIDE,0,
                    GL_LUMINANCE,GL_UNSIGNED_BYTE,mask);
                glActiveTexture(GL_TEXTURE0);
                ref.head.grid(ref.head,headGrid); fill(headUV,headGrid);
                fill(meshUV,ref.uv); fill(meshEdges,ref.edges);
                scratch=new short[ref.triangles.length];
                meshIndices=ByteBuffer.allocateDirect(scratch.length*2).order(ByteOrder.nativeOrder()).asShortBuffer();
            }
            uploadedPortrait=ref;
        }
        float amount=compare?0:strength, edgeWidth=feather;
        count=0; headAlpha=0; teethAlpha=0; float exposure=1;
        if(ref!=null && current.uv!=null && amount>0) {
            MeshMath.shape(ref.uv,ref.aspect,current.uv,(float)image.getHeight()/image.getWidth(),ref.edges,shape*amount,shaped);
            float aspect=(float)image.getHeight()/image.getWidth();
            HeadRig live=new HeadRig(current.uv,aspect,current.shoulders);
            if(headAmount>0 && ref.head.det>.00001f && live.det>.00001f) {
                ref.head.grid(live,headGrid); fill(headPositions,headGrid); headAlpha=headAmount*amount;
            }
            teethAlpha=teeth*amount*smile.update(current.uv,aspect);
            if(teethAlpha>0) { fill(lips,smile.positions); fill(dentalUV,smile.uv); fill(lipGaps,smile.gaps); }
            fill(meshPositions,shaped);
            count=MeshMath.visibleTriangles(ref.triangles,ref.uv,shaped,scratch);
            meshIndices.clear(); meshIndices.put(scratch,0,count); meshIndices.flip();
            exposure=1+illumination*(MeshMath.clamp(current.luma/Math.max(.06f,ref.luma),.64f,1.5f)-1);
        }
        frameLight=current.luma;
        final float light=exposure;
        boolean flip=mirror;
        draw(image,ref,width,height,amount,edgeWidth,light,flip);
        if(clip!=null && encoded!=current.sequence) {
            try {
                clip.write((w,h)->draw(image,ref,w,h,amount,edgeWidth,light,flip),System.nanoTime());
                encoded=current.sequence;
            } catch(Exception e) {
                clip.close(false); clip=null; events.recording(false,"Recording stopped. Unable to encode this clip.");
            }
        }
    }

    private void draw(Bitmap image,LensData.Portrait ref,int w,int h,float amount,float edgeWidth,float light,boolean flip) {
        glViewport(0,0,w,h); glClear(GL_COLOR_BUFFER_BIT);
        float fit=(float)image.getWidth()*h/(image.getHeight()*(float)w);
        glUniform2f(scale,Math.min(1,fit),Math.min(1,1/fit)); glUniform1f(direction,flip?-1:1);
        glUniform1f(layer,0); glDisable(GL_BLEND); glBindTexture(GL_TEXTURE_2D,textures[0]);
        glUniform1f(gain,1); glUniform1f(mix,1); glUniform1f(soften,.01f); glUniform1f(sharpen,0);
        attributes(quad,quad,solid); glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        if(count==0 || ref==null) return;
        glEnable(GL_BLEND); glBindTexture(GL_TEXTURE_2D,textures[1]);
        if(headAlpha>0) {
            glUniform1f(layer,1); glUniform1f(gain,light); glUniform1f(mix,headAlpha); glUniform1f(sharpen,0);
            glDisableVertexAttribArray(edge); glVertexAttrib1f(edge,1);
            glVertexAttribPointer(pos,2,GL_FLOAT,false,0,headPositions); glVertexAttribPointer(uv,2,GL_FLOAT,false,0,headUV);
            glDrawElements(GL_TRIANGLES,headIndices.limit(),GL_UNSIGNED_SHORT,headIndices);
            glEnableVertexAttribArray(edge); glUniform1f(layer,0);
        }
        glUniform1f(gain,light); glUniform1f(mix,amount); glUniform1f(soften,edgeWidth);
        glUniform1f(sharpen,.85f*amount);
        glUniform2f(texel,1f/ref.bitmap.getWidth(),1f/ref.bitmap.getHeight());
        attributes(meshPositions,meshUV,meshEdges); glDrawElements(GL_TRIANGLES,count,GL_UNSIGNED_SHORT,meshIndices);
        if(teethAlpha>0) {
            glUniform1f(layer,2); glUniform1f(mix,teethAlpha);
            glUniform1f(gain,MeshMath.clamp(.65f+frameLight*.67f,.60f,1.03f));
            attributes(lips,dentalUV,lipGaps); glDrawArrays(GL_TRIANGLE_STRIP,0,SmileMesh.VERTICES);
        }
        glDisable(GL_BLEND);
    }
    private void attributes(FloatBuffer p,FloatBuffer t,FloatBuffer a) {
        glVertexAttribPointer(pos,2,GL_FLOAT,false,0,p); glVertexAttribPointer(uv,2,GL_FLOAT,false,0,t);
        glVertexAttribPointer(edge,1,GL_FLOAT,false,0,a);
    }
    void startClip() {
        if(clip!=null) return;
        LensData.Frame f=frame;
        if(f==null) { events.recording(false,"Wait for the camera preview."); return; }
        ClipWriter next=new ClipWriter(context.getContentResolver());
        float ratio=(float)f.bitmap.getWidth()/f.bitmap.getHeight();
        int w=ratio<=1? (ratio<.66f?720:480) : (ratio>1.5f?1280:640);
        int h=ratio<=1? (ratio<.66f?1280:640) : (ratio>1.5f?720:480);
        try {
            next.start(w,h); clip=next; encoded=-1; events.recording(true,"Recording silent video");
        } catch(Exception e) { events.recording(false,"This device could not start the video encoder."); }
    }
    void stopClip() {
        if(clip==null) return;
        boolean saved=clip.close(true); clip=null;
        events.recording(false,saved?"Clip saved to Movies/Xcology":"Clip was too short or could not be saved.");
    }
}
