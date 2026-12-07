package org.everyonesoftware.copycat;

import org.junit.Test;
import java.io.*;
import static org.junit.Assert.*;

public class ScanMeshTest {
    private static float[] square(float farCorner) {
        return new float[]{0,0,0, .02f,0,0, 0,.02f,0, .02f,.02f,farCorner};
    }

    @Test public void combinesSeparateViewsWithoutDuplicatingTriangles() {
        var mesh=new ScanMesh(.25f);
        mesh.addGrid(square(0),2,2);
        mesh.addGrid(square(0),2,2);
        var second=square(0);
        for(int i=2;i<second.length;i+=3) second[i]=.06f;
        mesh.addGrid(second,2,2);
        assertEquals(4,mesh.triangleCount());
    }

    @Test public void doesNotBridgeMissingDepthOrAJump() {
        var mesh=new ScanMesh(.25f);
        mesh.addGrid(square(Float.NaN),2,2);
        mesh.addGrid(square(.15f),2,2);
        assertEquals(1,mesh.triangleCount());
    }

    @Test public void excludesGeometryOutsideSelectedObjectRegion() {
        var mesh=new ScanMesh(.25f);
        var points=square(0);
        for(int i=0;i<points.length;i+=3) points[i]+=.30f;
        mesh.addGrid(points,2,2);
        assertEquals(0,mesh.triangleCount());
    }

    @Test public void roundTripsOnlyObservedTriangles() throws IOException {
        var mesh=new ScanMesh(.25f);
        mesh.addGrid(square(0),2,2);
        var bytes=new ByteArrayOutputStream();
        ScanMesh.write(bytes,mesh.snapshot());
        assertArrayEquals(mesh.snapshot(),ScanMesh.read(new ByteArrayInputStream(bytes.toByteArray())),0);
    }

    @Test(expected=IOException.class) public void rejectsTruncatedModel() throws IOException {
        var mesh=new ScanMesh(.25f);
        mesh.addGrid(square(0),2,2);
        var bytes=new ByteArrayOutputStream();
        ScanMesh.write(bytes,mesh.snapshot());
        ScanMesh.read(new ByteArrayInputStream(bytes.toByteArray(),0,12));
    }
}
