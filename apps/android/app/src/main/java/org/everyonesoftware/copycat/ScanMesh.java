package org.everyonesoftware.copycat;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashMap;

final class ScanMesh {
    private static final int MAGIC=0x43434d31; // CCM1: anchor-local XYZ, triangle list.
    static final int MAX_TRIANGLES=60_000;
    private static final int FLOATS_PER_TRIANGLE=9;
    private static final float CELL=.009f;
    private static final float MAX_EDGE_SQUARED=.05f*.05f;
    private final float radiusSquared;
    private final HashMap<Integer,Integer> firstView=new HashMap<>();
    private final float[] triangles=new float[MAX_TRIANGLES*FLOATS_PER_TRIANGLE];
    private int used,view;

    ScanMesh(float radius) { radiusSquared=radius*radius; }

    void addGrid(float[] points,int width,int height) {
        view++;
        for(int y=1;y<height && triangleCount()<MAX_TRIANGLES;y++) {
            for(int x=1;x<width && triangleCount()<MAX_TRIANGLES;x++) {
                int a=((y-1)*width+x-1)*3, b=a+3, c=a+width*3, d=c+3;
                float ad=edgeSquared(points,a,d), bc=edgeSquared(points,b,c);
                if(Float.isFinite(ad) && (!Float.isFinite(bc) || ad<bc)) {
                    add(points,a,c,d);
                    add(points,a,d,b);
                } else {
                    add(points,a,c,b);
                    add(points,b,c,d);
                }
            }
        }
    }

    private void add(float[] p,int a,int b,int c) {
        if(triangleCount()==MAX_TRIANGLES || !(inside(p,a)&&inside(p,b)&&inside(p,c))) return;
        if(edgeSquared(p,a,b)>MAX_EDGE_SQUARED || edgeSquared(p,b,c)>MAX_EDGE_SQUARED || edgeSquared(p,c,a)>MAX_EDGE_SQUARED) return;
        float ux=p[b]-p[a], uy=p[b+1]-p[a+1], uz=p[b+2]-p[a+2];
        float vx=p[c]-p[a], vy=p[c+1]-p[a+1], vz=p[c+2]-p[a+2];
        float nx=uy*vz-uz*vy, ny=uz*vx-ux*vz, nz=ux*vy-uy*vx;
        if(nx*nx+ny*ny+nz*nz<1e-12f) return;
        int x=cell(p,a,b,c,0), y=cell(p,a,b,c,1), z=cell(p,a,b,c,2);
        // Preserve adjacent triangles from the first view of each cell, not overlapping layers.
        Integer previous=firstView.putIfAbsent((x<<20)|(y<<10)|z,view);
        if(previous!=null && previous!=view) return;
        System.arraycopy(p,a,triangles,used,3);
        System.arraycopy(p,b,triangles,used+3,3);
        System.arraycopy(p,c,triangles,used+6,3);
        used+=FLOATS_PER_TRIANGLE;
    }

    private static int cell(float[] p,int a,int b,int c,int axis) {
        return 512+Math.round((p[a+axis]+p[b+axis]+p[c+axis])/(3*CELL));
    }

    private boolean inside(float[] p,int i) {
        return p[i]*p[i]+p[i+1]*p[i+1]+p[i+2]*p[i+2]<=radiusSquared;
    }

    private static float edgeSquared(float[] p,int a,int b) {
        float x=p[a]-p[b], y=p[a+1]-p[b+1], z=p[a+2]-p[b+2];
        return x*x+y*y+z*z;
    }

    int triangleCount() { return used/FLOATS_PER_TRIANGLE; }
    float[] snapshot() { return Arrays.copyOf(triangles,used); }

    static void write(OutputStream out,float[] triangles) throws IOException {
        if(triangles.length==0 || triangles.length%FLOATS_PER_TRIANGLE!=0 || triangles.length/FLOATS_PER_TRIANGLE>MAX_TRIANGLES)
            throw new IOException("Invalid triangle list");
        var data=new DataOutputStream(new BufferedOutputStream(out));
        data.writeInt(MAGIC);
        data.writeInt(triangles.length/FLOATS_PER_TRIANGLE);
        for(float coordinate:triangles) data.writeFloat(coordinate);
        data.flush();
    }

    static float[] read(InputStream in) throws IOException {
        var data=new DataInputStream(new BufferedInputStream(in));
        if(data.readInt()!=MAGIC) throw new IOException("Unknown model format");
        int count=data.readInt();
        if(count<1 || count>MAX_TRIANGLES) throw new IOException("Invalid triangle count");
        var triangles=new float[count*FLOATS_PER_TRIANGLE];
        for(int i=0;i<triangles.length;i++) {
            float coordinate=data.readFloat();
            if(!Float.isFinite(coordinate) || Math.abs(coordinate)>2) throw new IOException("Invalid vertex");
            triangles[i]=coordinate;
        }
        if(data.read()!=-1) throw new IOException("Unexpected model data");
        return triangles;
    }
}
