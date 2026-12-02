package com.xcology.livelens;

/** Portrait coordinates use the temple span and the forehead-to-chin axis as a basis. */
final class HeadRig {
    static final int COLS=31, ROWS=37, SIZE=COLS*ROWS;
    final float ox,oy,hx,hy,vx,vy,det;
    final float collarX,collarY,sideX,sideY,collarV;

    HeadRig(float[] face,float aspect,float[] shoulders) {
        ox=face[20]; oy=face[21];
        hx=face[908]-face[468]; hy=face[909]-face[469];
        vx=face[304]-ox; vy=face[305]-oy;
        det=hx*vy-hy*vx;
        float midX=ox+vx,midY=oy+vy;
        float height=MeshMath.length(vx,vy*aspect);
        float width=MeshMath.length(hx,hy*aspect);
        // For tight headshots, keep the lower neck closer to vertical than the head.
        float endX=midX+.22f*vx, endY=midY+.55f*height/aspect;
        float sx=width,sy=0;
        if(shoulders!=null) {
            float dx=shoulders[2]-shoulders[0],dy=shoulders[3]-shoulders[1];
            float span=MeshMath.length(dx,dy*aspect);
            float mx=(shoulders[2]+shoulders[0])*.5f,my=(shoulders[3]+shoulders[1])*.5f;
            float depth=v(mx,my);
            if(span>width*.85f && depth>1.08f && depth<2.7f && Math.abs(u(mx,my))<.95f) {
                endX=midX+.87f*(mx-midX); endY=midY+.87f*(my-midY);
                float scale=MeshMath.clamp(span/2.65f,width*.72f,width*1.35f)/span;
                sx=dx*scale; sy=dy*scale;
            }
        }
        collarX=endX; collarY=endY; sideX=sx; sideY=sy;
        collarV=MeshMath.clamp(v(endX,endY),1.12f,2.35f);
    }
    float u(float x,float y) { return ((x-ox)*vy-(y-oy)*vx)/safeDet(); }
    float v(float x,float y) { return (hx*(y-oy)-hy*(x-ox))/safeDet(); }
    private float safeDet() { return Math.abs(det)>.000001f?det:Math.copySign(.000001f,det); }
    static float smooth(float a,float b,float x) {
        float t=MeshMath.clamp((x-a)/(b-a),0,1); return t*t*(3-2*t);
    }
    static short[] triangles() {
        short[] indices=new short[(ROWS-1)*(COLS-1)*6]; int k=0;
        for(int r=0;r<ROWS-1;r++) for(int c=0;c<COLS-1;c++) {
            short i=(short)(r*COLS+c);
            indices[k++]=i; indices[k++]=(short)(i+1); indices[k++]=(short)(i+COLS);
            indices[k++]=(short)(i+1); indices[k++]=(short)(i+COLS+1); indices[k++]=(short)(i+COLS);
        }
        return indices;
    }
    /** Map the portrait grid onto a live face. Movement gradually transfers to the shoulder line below the jaw. */
    void grid(HeadRig destination, float[] out) {
        int k=0;
        for(int r=0;r<ROWS;r++) {
            float y=-1.10f+3.65f*r/(ROWS-1);
            float blend=smooth(.91f,collarV,y);
            float stretch=(y-1)/(collarV-1);
            for(int c=0;c<COLS;c++) {
                float x=-1.48f+2.96f*c/(COLS-1);
                float baseX=ox+x*hx+y*vx,baseY=oy+x*hy+y*vy;
                float lateral=baseX-(ox+vx+stretch*(collarX-ox-vx));
                float vertical=baseY-(oy+vy+stretch*(collarY-oy-vy));
                float sideDet=sideX*vy-sideY*vx;
                float a=Math.abs(sideDet)>.000001f?(lateral*vy-vertical*vx)/sideDet:x;
                float b=Math.abs(sideDet)>.000001f?(sideX*vertical-sideY*lateral)/sideDet:0;
                float fromHeadX=destination.ox+x*destination.hx+y*destination.vx;
                float fromHeadY=destination.oy+x*destination.hy+y*destination.vy;
                float fromBodyX=destination.ox+destination.vx+stretch*(destination.collarX-destination.ox-destination.vx)
                    +a*destination.sideX+b*destination.vx;
                float fromBodyY=destination.oy+destination.vy+stretch*(destination.collarY-destination.oy-destination.vy)
                    +a*destination.sideY+b*destination.vy;
                out[k++]=fromHeadX+blend*(fromBodyX-fromHeadX);
                out[k++]=fromHeadY+blend*(fromBodyY-fromHeadY);
            }
        }
    }
    float regionWeight(int category,float u,float v) {
        float x=Math.abs(u);
        if(category==1) return (1-smooth(1.28f,1.46f,x))*smooth(-1.08f,-.94f,v)*(1-smooth(collarV+.30f,collarV+.66f,v));
        if(category==5) return (1-smooth(.76f,1.04f,x))*smooth(-.96f,-.82f,v)*(1-smooth(.22f,.44f,v));
        if(category==3) return (1-smooth(.70f,.84f,x))*smooth(-.36f,-.20f,v)*(1-smooth(1.05f,1.19f,v));
        if(category!=2) return 0;
        // Body skin covers ears on some images. At the collar, admit only the exposed neck.
        float half=.40f+.17f*smooth(.99f,collarV,v);
        float neck=(1-smooth(half-.10f,half,x))*smooth(.70f,.85f,v)*(1-smooth(collarV-.06f,collarV+.12f,v));
        float ear=smooth(.32f,.42f,x)*(1-smooth(.64f,.77f,x))*smooth(.11f,.23f,v)*(1-smooth(.74f,.85f,v));
        return Math.max(neck,ear);
    }
}
