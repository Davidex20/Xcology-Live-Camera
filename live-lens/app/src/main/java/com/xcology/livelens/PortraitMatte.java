package com.xcology.livelens;

import android.content.Context;
import android.graphics.*;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.*;
import java.nio.channels.FileChannel;
import org.tensorflow.lite.Interpreter;

/** A source-space matte, computed once per reference portrait. */
final class PortraitMatte {
    static final int SIDE=256;
    static byte[] extract(Context context,Bitmap photo,float[] uv,HeadRig rig) throws IOException {
        final int n=SIDE, w=photo.getWidth(), h=photo.getHeight();
        float fit=(float)n/Math.max(w,h), padX=(n-fit*w)*.5f,padY=(n-fit*h)*.5f;
        Bitmap modelImage=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(modelImage); canvas.drawColor(Color.rgb(127,127,127));
        canvas.drawBitmap(photo,null,new RectF(padX,padY,n-padX,n-padY),new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] pixels=new int[n*n];
        modelImage.getPixels(pixels,0,n,0,0,n,n); modelImage.recycle();
        ByteBuffer input=ByteBuffer.allocateDirect(n*n*3*4).order(ByteOrder.nativeOrder());
        for(int rgb:pixels) {
            input.putFloat(Color.red(rgb)/127.5f-1);
            input.putFloat(Color.green(rgb)/127.5f-1);
            input.putFloat(Color.blue(rgb)/127.5f-1);
        }
        input.rewind();
        ByteBuffer output=ByteBuffer.allocateDirect(n*n*6*4).order(ByteOrder.nativeOrder());
        try(var asset=context.getAssets().openFd("selfie_multiclass.tflite");
            var stream=new FileInputStream(asset.getFileDescriptor())) {
            var model=stream.getChannel().map(FileChannel.MapMode.READ_ONLY,asset.getStartOffset(),asset.getDeclaredLength());
            try(Interpreter engine=new Interpreter(model,new Interpreter.Options().setNumThreads(2))) {
                engine.run(input,output);
            }
        }
        output.rewind();
        FloatBuffer scores=output.asFloatBuffer(); int[] label=new int[n*n];
        for(int i=0;i<label.length;i++) {
            int best=0;
            for(int c=1;c<6;c++) if(scores.get(i*6+c)>scores.get(i*6+best)) best=c;
            label[i]=best;
        }

        Bitmap shell=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);
        Canvas mask=new Canvas(shell); mask.drawColor(Color.WHITE);
        float cx=0,cy=0;
        for(int i:MeshMath.OVAL) { cx+=uv[i*2]; cy+=uv[i*2+1]; }
        cx/=MeshMath.OVAL.length; cy/=MeshMath.OVAL.length;
        Path insideFace=new Path();
        for(int j=0;j<MeshMath.OVAL.length;j++) {
            int i=MeshMath.OVAL[j]*2;
            float x=(cx+.80f*(uv[i]-cx))*n,y=(cy+.80f*(uv[i+1]-cy))*n;
            if(j==0) insideFace.moveTo(x,y); else insideFace.lineTo(x,y);
        }
        insideFace.close(); Paint cut=new Paint(Paint.ANTI_ALIAS_FLAG); cut.setColor(Color.BLACK);
        mask.drawPath(insideFace,cut); shell.getPixels(pixels,0,n,0,0,n,n); shell.recycle();
        byte[] raw=new byte[n*n],result=new byte[n*n];
        for(int y=0;y<n;y++) for(int x=0;x<n;x++) {
            float sx=(x+.5f)/n,sy=(y+.5f)/n;
            int mx=Math.min(n-1,(int)(padX+sx*w*fit)),my=Math.min(n-1,(int)(padY+sy*h*fit));
            float keep=rig.regionWeight(label[my*n+mx],rig.u(sx,sy),rig.v(sx,sy));
            float border=HeadRig.smooth(0,.012f,Math.min(Math.min(sx,1-sx),Math.min(sy,1-sy)));
            raw[y*n+x]=(byte)Math.round(Color.red(pixels[y*n+x])*keep*border);
        }
        // A small separable binomial kernel softens the 256-pixel semantic boundary.
        for(int y=1;y<n-1;y++) for(int x=1;x<n-1;x++) {
            int sum=0;
            for(int dy=-1;dy<=1;dy++) for(int dx=-1;dx<=1;dx++)
                sum+=(raw[(y+dy)*n+x+dx]&255)*(dx==0?2:1)*(dy==0?2:1);
            result[y*n+x]=(byte)((sum+8)/16);
        }
        return result;
    }
}
