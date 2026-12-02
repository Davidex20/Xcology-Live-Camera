package com.xcology.livelens;

/** The inner lip contour clips two virtual dental arches. All depths are measured in mouth widths. */
final class SmileMesh {
    private static final int[] UPPER={78,191,80,81,82,13,312,311,310,415,308};
    private static final int[] LOWER={78,95,88,178,87,14,317,402,318,324,308};
    static final int VERTICES=UPPER.length*2;
    final float[] positions=new float[VERTICES*2],uv=new float[VERTICES*2],gaps=new float[VERTICES];

    float update(float[] xy,float aspect) {
        int left=UPPER[0]*2,right=UPPER[UPPER.length-1]*2;
        float dx=xy[right]-xy[left],dy=(xy[right+1]-xy[left+1])*aspect;
        float width2=dx*dx+dy*dy;
        if(width2<.00002f) return 0;
        for(int col=0;col<UPPER.length;col++) {
            int top=UPPER[col]*2,bottom=LOWER[col]*2;
            float depth=((xy[bottom+1]-xy[top+1])*aspect*dx-(xy[bottom]-xy[top])*dy)/width2;
            depth=Math.max(0,depth);
            for(int j=0;j<2;j++) {
                int k=col*2+j,src=j==0?top:bottom;
                positions[k*2]=xy[src]; positions[k*2+1]=xy[src+1];
                uv[k*2]=((xy[src]-xy[left])*dx+(xy[src+1]-xy[left+1])*aspect*dy)/width2;
                uv[k*2+1]=j*depth;
                gaps[k]=depth;
            }
        }
        return HeadRig.smooth(.035f,.105f,gaps[10]);
    }
}
