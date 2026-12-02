package com.xcology.livelens;

import java.util.Arrays;

public final class MeshMathTest {
    private static int cases;
    private static void expect(boolean ok,String why) { if(!ok) throw new AssertionError(why); cases++; }
    private static float[] face() {
        float[] p=new float[MeshMath.POINTS*2];
        Arrays.fill(p,.5f);
        for(int i=0;i<MeshMath.OVAL.length;i++) {
            int k=2*MeshMath.OVAL[i];
            double a=2*Math.PI*i/MeshMath.OVAL.length-Math.PI/2;
            p[k]=.5f+.35f*(float)Math.cos(a); p[k+1]=.5f+.42f*(float)Math.sin(a);
        }
        p[33*2]=.36f; p[33*2+1]=.40f;
        p[263*2]=.64f; p[263*2+1]=.40f;
        return p;
    }
    public static void main(String[] args) {
        float[] live=face(),src=face(),edges=MeshMath.edgeDistances(live,1.33f),result=new float[live.length];
        for(int i:MeshMath.OVAL) expect(edges[i]<.000001f,"Boundary must blend into camera");
        expect(edges[1]>.2f,"Nose should receive full texture");
        src[2]+=.05f; src[66]+=.01f;
        MeshMath.shape(src,1.33f,live,1.33f,edges,0,result);
        expect(Arrays.equals(result,live),"Zero shape must preserve positions");
        MeshMath.shape(src,1.33f,live,1.33f,edges,1,result);
        expect(result[2]>live[2],"Shape must move the nose toward the portrait");
        expect(result[2]-live[2]<=.0281f,"Travel bound must prevent big jumps");
        expect(result[66]==live[66],"Eyelids must remain on the live eyes");
        expect(result[20]==live[20],"Outline must remain anchored");
        MeshMath.shape(live,1.33f,live,1.33f,edges,1,result);
        expect(Arrays.equals(result,live),"Identical coordinate systems must be stationary");
        float[] src2=live.clone();
        for(int i=0;i<src2.length;i+=2) {
            src2[i]=.05f+.8f*live[i]; src2[i+1]=.08f+.8f*1.33f/1.1f*live[i+1];
        }
        MeshMath.shape(src2,1.1f,live,1.33f,edges,1,result);
        expect(Math.abs(result[2]-live[2])<.000001f && Math.abs(result[3]-live[3])<.000001f,"Different image aspect must not stretch the nose");
        MeshMath.Smoother s=new MeshMath.Smoother(); s.update(live.clone(),100,1.33f);
        float[] moved=live.clone(); moved[2]+=.001f;
        s.update(moved,133,1.33f);
        expect(moved[2]>live[2] && moved[2]<live[2]+.001f,"Small motion should be damped");
        float[] jump=live.clone(); jump[2]+=.25f; s.update(jump,166,1.33f);
        expect(jump[2]==live[2]+.25f,"Large displacement should reacquire");
        s.clear(); moved=live.clone(); moved[2]-=.07f; s.update(moved,177,1.33f);
        expect(moved[2]==live[2]-.07f,"After tracking loss, reacquire without stale coordinates");
        float[] a=face(); a[2]=0; a[3]=0; a[4]=1; a[5]=0; a[6]=0; a[7]=1;
        short[] tri={1,2,3,33,7,163};
        short[] kept=new short[6];
        expect(MeshMath.visibleTriangles(tri,a,a,kept)==3 && kept[0]==1 && kept[1]==2 && kept[2]==3,"Preserve a visible triangle and live eye aperture");
        float[] b=a.clone(); b[7]=-1;
        expect(MeshMath.visibleTriangles(tri,a,b,new short[6])==0,"Discard folded triangles");
        System.out.println(cases+" geometry assertions passed");
    }
}
