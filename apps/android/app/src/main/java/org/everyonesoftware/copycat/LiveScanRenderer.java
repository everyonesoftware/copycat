package org.everyonesoftware.copycat;

import android.media.Image;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import com.google.ar.core.Anchor;
import com.google.ar.core.Camera;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.DepthPoint;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.FatalException;
import com.google.ar.core.exceptions.NotTrackingException;
import com.google.ar.core.exceptions.NotYetAvailableException;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Owns the AR frame, anchor and mesh on the GLSurfaceView thread. */
final class LiveScanRenderer implements GLSurfaceView.Renderer {
    private static final int MIN_TRIANGLES=40;
    private static final int MIN_CONFIDENCE=96;
    private final LiveScanActivity activity;
    private final GLSurfaceView surface;
    private final FloatBuffer quad=ScanGl.buffer(8), uv=ScanGl.buffer(8);
    private final float[] transform=new float[16];
    private volatile Session session;
    private int texture,program,position,texCoord,sampler,width,height,rotation=-1;
    private boolean updateGeometry=true, textureSet,failed;
    private float pendingRadius;
    private long lastStatus,lastDepth,lastSample;
    private Anchor anchor;
    private ScanMesh mesh;
    private float[] grid=new float[0];

    LiveScanRenderer(LiveScanActivity activity,GLSurfaceView surface) {
        this.activity=activity; this.surface=surface;
        quad.put(new float[]{-1,-1, 1,-1, -1,1, 1,1}).rewind();
    }

    void attach(Session session) { this.session=session; }
    void requestStart(float radius) { pendingRadius=radius; }
    void finishScan() {
        float[] result=mesh!=null && mesh.triangleCount()>=MIN_TRIANGLES?mesh.snapshot():null;
        activity.runOnUiThread(()->activity.completed(result));
    }

    @Override public void onSurfaceCreated(GL10 ignored,EGLConfig config) {
        try {
            int[] id=new int[1];
            int target=GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
            GLES20.glGenTextures(1,id,0);
            texture=id[0];
            GLES20.glBindTexture(target,texture);
            GLES20.glTexParameteri(target,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(target,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
            program=ScanGl.program(
                "attribute vec2 p,t; varying mediump vec2 uv; void main(){gl_Position=vec4(p,0.,1.); uv=t;}",
                "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying mediump vec2 uv; uniform samplerExternalOES camera; void main(){gl_FragColor=texture2D(camera,uv);}");
            position=GLES20.glGetAttribLocation(program,"p"); texCoord=GLES20.glGetAttribLocation(program,"t");
            sampler=GLES20.glGetUniformLocation(program,"camera");
            GLES20.glClearColor(0,0,0,1);
            textureSet=false;
            updateGeometry=true;
        } catch(IllegalStateException ex) { fail("Couldn't display the live camera on this device."); }
    }

    @Override public void onSurfaceChanged(GL10 ignored,int width,int height) {
        this.width=width; this.height=height;
        GLES20.glViewport(0,0,width,height);
        updateGeometry=true;
    }

    @Override public void onDrawFrame(GL10 ignored) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        Session ar=session;
        if(ar==null || failed || width==0 || height==0) return;
        try {
            if(!textureSet) { ar.setCameraTextureName(texture); textureSet=true; }
            var display=surface.getDisplay();
            int currentRotation=display==null?0:display.getRotation();
            if(updateGeometry || rotation!=currentRotation) {
                rotation=currentRotation;
                ar.setDisplayGeometry(rotation,width,height);
                updateGeometry=true;
            }
            Frame frame=ar.update();
            if(frame.getTimestamp()==0) return;
            drawPreview(frame);
            Camera camera=frame.getCamera();
            boolean tracking=camera.getTrackingState()==TrackingState.TRACKING;
            if(pendingRadius!=0) {
                boolean started=tracking && start(ar,frame,camera,pendingRadius);
                pendingRadius=0;
                lastStatus=SystemClock.uptimeMillis();
                activity.runOnUiThread(()->activity.started(started));
            }
            boolean usable=tracking && (anchor==null || anchor.getTrackingState()==TrackingState.TRACKING);
            long now=SystemClock.uptimeMillis();
            if(usable && mesh!=null && mesh.triangleCount()<ScanMesh.MAX_TRIANGLES && now-lastSample>=110 && sample(frame,camera)) {
                lastSample=now;
            }
            if(now-lastStatus>=400) {
                lastStatus=now;
                int count=mesh==null?0:mesh.triangleCount();
                activity.runOnUiThread(()->activity.tracking(usable,count));
            }
        } catch(CameraNotAvailableException | FatalException ex) {
            fail("The live camera stopped. Reopen the scanner to try again.");
        }
    }

    private void fail(String message) {
        failed=true;
        activity.runOnUiThread(()->activity.cameraError(message));
    }

    private void drawPreview(Frame frame) {
        if(updateGeometry || frame.hasDisplayGeometryChanged()) {
            quad.rewind(); uv.rewind();
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,quad,Coordinates2d.TEXTURE_NORMALIZED,uv);
            updateGeometry=false;
        }
        quad.rewind(); uv.rewind();
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glUniform1i(sampler,0);
        GLES20.glVertexAttribPointer(position,2,GLES20.GL_FLOAT,false,0,quad);
        GLES20.glVertexAttribPointer(texCoord,2,GLES20.GL_FLOAT,false,0,uv);
        GLES20.glEnableVertexAttribArray(position); GLES20.glEnableVertexAttribArray(texCoord);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
    }

    private boolean start(Session ar,Frame frame,Camera camera,float radius) {
        for(var hit:frame.hitTest(width*.5f,height*.5f)) {
            float distance=hit.getDistance();
            if(!(hit.getTrackable() instanceof DepthPoint) || distance<.30f || distance>1.8f) continue;
            // The crosshair hits the front surface. Move the crop center a little farther along the ray.
            Pose p=hit.getHitPose(), eye=camera.getPose();
            float shift=.5f*radius/distance;
            try {
                anchor=ar.createAnchor(Pose.makeTranslation(p.tx()+(p.tx()-eye.tx())*shift,
                    p.ty()+(p.ty()-eye.ty())*shift,p.tz()+(p.tz()-eye.tz())*shift));
            } catch(NotTrackingException ex) { return false; }
            mesh=new ScanMesh(radius);
            lastDepth=0;
            return true;
        }
        return false;
    }

    private boolean sample(Frame frame,Camera camera) {
        try(Image depth=frame.acquireRawDepthImage16Bits()) {
            // Only integrate new measurements, not a reprojection of an older depth map.
            if(depth.getTimestamp()==lastDepth) return false;
            try(Image confidence=frame.acquireRawDepthConfidenceImage()) {
                addDepth(depth,confidence,camera);
                lastDepth=depth.getTimestamp();
                return true;
            }
        } catch(NotYetAvailableException | NotTrackingException ignored) {
            // Depth may be temporarily unavailable even while camera tracking is valid.
            return false;
        }
    }

    private void addDepth(Image depth,Image confidence,Camera camera) {
        int w=depth.getWidth(), h=depth.getHeight();
        if(w!=confidence.getWidth() || h!=confidence.getHeight()) return;
        var intrinsics=camera.getTextureIntrinsics();
        int[] dimensions=intrinsics.getImageDimensions();
        float[] focal=intrinsics.getFocalLength(), principal=intrinsics.getPrincipalPoint();
        float sx=(float)w/dimensions[0], sy=(float)h/dimensions[1];
        float fx=focal[0]*sx, fy=focal[1]*sy, cx=principal[0]*sx, cy=principal[1]*sy;
        if(!(fx>0 && fy>0)) return;
        anchor.getPose().inverse().compose(camera.getPose()).toMatrix(transform,0);
        var dp=depth.getPlanes()[0]; var cp=confidence.getPlanes()[0];
        var db=dp.getBuffer().order(ByteOrder.LITTLE_ENDIAN); var cb=cp.getBuffer();
        int stride=Math.max(1,(Math.max(w,h)+239)/240);
        int gw=(w+stride-1)/stride, gh=(h+stride-1)/stride;
        if(grid.length!=gw*gh*3) grid=new float[gw*gh*3];
        int i=0;
        for(int row=0;row<h;row+=stride) {
            int dRow=row*dp.getRowStride(), cRow=row*cp.getRowStride();
            for(int col=0;col<w;col+=stride,i+=3) {
                int quality=cb.get(cRow+col*cp.getPixelStride())&0xff;
                if(quality<MIN_CONFIDENCE) { grid[i]=Float.NaN; continue; }
                int mm=db.getShort(dRow+col*dp.getPixelStride())&0xffff;
                if(mm<250 || mm>2200) { grid[i]=Float.NaN; continue; }
                float z=mm*.001f, x=(col-cx)*z/fx, y=(cy-row)*z/fy;
                grid[i]=transform[0]*x+transform[4]*y-transform[8]*z+transform[12];
                grid[i+1]=transform[1]*x+transform[5]*y-transform[9]*z+transform[13];
                grid[i+2]=transform[2]*x+transform[6]*y-transform[10]*z+transform[14];
            }
        }
        mesh.addGrid(grid,gw,gh);
    }
}
