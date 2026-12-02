package com.xcology.livelens;

import android.content.Context;
import java.io.IOException;
import android.graphics.Bitmap;
import android.graphics.Color;
import com.google.mlkit.vision.facemesh.FaceMesh;
import com.google.mlkit.vision.facemesh.FaceMeshPoint;

final class LensData {
    static float[] coordinates(FaceMesh face,int width,int height) {
        if(face.getAllPoints().size()!=MeshMath.POINTS) throw new IllegalArgumentException("Incomplete face mesh");
        float[] xy=new float[MeshMath.POINTS*2];
        for(FaceMeshPoint point:face.getAllPoints()) {
            int i=point.getIndex()*2;
            xy[i]=point.getPosition().getX()/width;
            xy[i+1]=point.getPosition().getY()/height;
        }
        return xy;
    }

    // Average small cheek patches to estimate exposure while keeping the portrait's hue.
    static float cheekLuma(Bitmap image,float[] uv) {
        float sum=0; int count=0;
        int radius=Math.max(1,Math.round(Math.abs(uv[33*2]-uv[263*2])*image.getWidth()*.018f));
        for(int index:new int[]{50,101,280,330}) {
            int cx=Math.round(uv[2*index]*image.getWidth()), cy=Math.round(uv[2*index+1]*image.getHeight());
            for(int dy=-radius;dy<=radius;dy+=radius) for(int dx=-radius;dx<=radius;dx+=radius) {
                int x=Math.max(0,Math.min(image.getWidth()-1,cx+dx));
                int y=Math.max(0,Math.min(image.getHeight()-1,cy+dy));
                int rgb=image.getPixel(x,y);
                sum+=(.2126f*Color.red(rgb)+.7152f*Color.green(rgb)+.0722f*Color.blue(rgb))/255f; count++;
            }
        }
        return sum/count;
    }

    static final class Portrait {
        final Bitmap bitmap;
        final float[] uv, edges;
        final short[] triangles;
        final float luma,aspect;
        final HeadRig head;
        final byte[] matte;
        Portrait(Context context,Bitmap image,FaceMesh face) throws IOException {
            bitmap=image; aspect=(float)image.getHeight()/image.getWidth();
            uv=coordinates(face,image.getWidth(),image.getHeight());
            edges=MeshMath.edgeDistances(uv,aspect);
            var topology=face.getAllTriangles();
            if(topology.isEmpty()) throw new IllegalArgumentException("No portrait surface found");
            triangles=new short[topology.size()*3]; int offset=0;
            for(var triangle:topology) for(FaceMeshPoint p:triangle.getAllPoints()) triangles[offset++]=(short)p.getIndex();
            luma=cheekLuma(image,uv);
            try(ShoulderTracker tracker=new ShoulderTracker(false)) {
                head=new HeadRig(uv,aspect,tracker.read(image));
            }
            matte=PortraitMatte.extract(context,image,uv,head);
        }
    }
    static final class Frame {
        final Bitmap bitmap;
        final float[] uv;
        final float luma;
        final long sequence;
        final float[] shoulders;
        Frame(Bitmap bitmap,float[] uv,float luma,long sequence) {
            this(bitmap,uv,luma,sequence,null);
        }
        Frame(Bitmap bitmap,float[] uv,float luma,long sequence,float[] shoulders) {
            this.shoulders=shoulders;
            this.bitmap=bitmap; this.uv=uv; this.luma=luma; this.sequence=sequence;
        }
    }
}
