package com.xcology.livelens;

final class MeshMath {
    static final int POINTS = 468;
    static final int[] OVAL = {10,338,297,332,284,251,389,356,454,323,361,288,397,365,379,378,400,377,
        152,148,176,149,150,136,172,58,132,93,234,127,162,21,54,103,67,109};
    private static final int[] INNER_MOUTH = {78,191,80,81,82,13,312,311,310,415,308,324,318,402,317,14,87,178,88,95};
    private static final int[] EYE_A = {33,7,163,144,145,153,154,155,133,173,157,158,159,160,161,246};
    private static final int[] EYE_B = {263,249,390,373,374,380,381,382,362,398,384,385,386,387,388,466};
    static final boolean[] APERTURE = new boolean[POINTS];
    static {
        for (int[] ring : new int[][]{INNER_MOUTH, EYE_A, EYE_B})
            for (int i : ring) APERTURE[i] = true;
    }

    static float clamp(float value, float lo, float hi) {
        return Math.max(lo, Math.min(hi, value));
    }
    static float length(float x, float y) { return (float)Math.hypot(x, y); }

    // Distance to the nearest outline segment, in units of face width.
    static float[] edgeDistances(float[] uv, float aspectY) {
        float width = Math.max(0.001f, length(uv[454*2]-uv[234*2], aspectY*(uv[454*2+1]-uv[234*2+1])));
        float[] out = new float[POINTS];
        for (int i=0; i<POINTS; i++) {
            float x=uv[2*i], y=uv[2*i+1]*aspectY;
            float best=Float.POSITIVE_INFINITY;
            for (int j=0; j<OVAL.length; j++) {
                int a=OVAL[j]*2, b=OVAL[(j+1)%OVAL.length]*2;
                float ax=uv[a], ay=uv[a+1]*aspectY, dx=uv[b]-ax, dy=uv[b+1]*aspectY-ay;
                float t=clamp(((x-ax)*dx+(y-ay)*dy)/Math.max(dx*dx+dy*dy,1e-12f),0,1);
                best=Math.min(best,length(x-ax-t*dx,y-ay-t*dy));
            }
            out[i]=best/width;
        }
        return out;
    }

    static final class Smoother {
        private float[] previous;
        private long last;
        void clear() { previous=null; last=0; }
        float[] update(float[] points, long millis, float aspectY) {
            float span=Math.max(.02f, length(points[2*263]-points[2*33], aspectY*(points[2*263+1]-points[2*33+1])));
            long dt=millis-last;
            if (previous!=null && dt>0 && dt<250
                && length(points[2]-previous[2],aspectY*(points[3]-previous[3])) < .55f*span) {
                for(int i=0;i<points.length;i+=2) {
                    float movement=length(points[i]-previous[i],aspectY*(points[i+1]-previous[i+1]))/span;
                    float cutoff=3.8f+Math.min(36f,6f*movement*1000/dt);
                    float alpha=(float)(1.0-Math.exp(-2*Math.PI*cutoff*dt*.001));
                    points[i]=previous[i]+alpha*(points[i]-previous[i]);
                    points[i+1]=previous[i+1]+alpha*(points[i+1]-previous[i+1]);
                }
            }
            previous=points; last=millis;
            return points;
        }
    }

    // Transfer some source geometry around the nose and cheeks while anchoring openings and outline.
    static void shape(float[] src, float srcAspect, float[] live, float liveAspect,
                      float[] edges, float strength, float[] out) {
        System.arraycopy(live,0,out,0,live.length);
        if(strength<=0) return;
        int a=33*2, b=263*2;
        float sx=src[b]-src[a], sy=(src[b+1]-src[a+1])*srcAspect;
        float dx=live[b]-live[a], dy=(live[b+1]-live[a+1])*liveAspect;
        float span=length(dx,dy), denom=sx*sx+sy*sy;
        if(denom<.00001f || span<.008f) return;
        float m=(dx*sx+dy*sy)/denom, n=(dy*sx-dx*sy)/denom;
        for(int i=0;i<POINTS;i++) {
            if(APERTURE[i]) continue;
            int j=2*i;
            float px=src[j]-src[a], py=(src[j+1]-src[a+1])*srcAspect;
            float vx=live[a]+m*px-n*py-live[j];
            float vy=(live[a+1]-live[j+1])*liveAspect+n*px+m*py;
            float radius=length(vx,vy);
            float weight=strength*clamp(edges[i]/.13f,0,1)*Math.min(1,.10f*span/Math.max(.00001f,radius));
            out[j]+=weight*vx; out[j+1]+=weight*vy/liveAspect;
        }
    }

    static float area(float[] xy,int a,int b,int c) {
        a*=2; b*=2; c*=2;
        return (xy[b]-xy[a])*(xy[c+1]-xy[a+1])-(xy[b+1]-xy[a+1])*(xy[c]-xy[a]);
    }
    static int visibleTriangles(short[] triangles,float[] src,float[] dst,short[] scratch) {
        int count=0;
        for(int i=0;i<triangles.length;i+=3) {
            short a=triangles[i], b=triangles[i+1], c=triangles[i+2];
            if(APERTURE[a] && APERTURE[b] && APERTURE[c]) continue;
            if(area(src,a,b,c)*area(dst,a,b,c)<=0) continue;
            scratch[count++]=a; scratch[count++]=b; scratch[count++]=c;
        }
        return count;
    }
}
