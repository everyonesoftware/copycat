package org.everyonesoftware.copycat;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.nio.FloatBuffer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public final class ModelActivity extends ScanActivity {
    private static final String MODEL="model";
    private GLSurfaceView view;
    private boolean resumed;

    static Intent open(Context context,KittenTheme theme,String name) {
        return intent(context,ModelActivity.class,theme).putExtra(MODEL,name);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var bar=new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        var back=new Button(this);
        back.setText("Back");
        back.setOnClickListener(v->finish());
        bar.addView(back);
        var title=new TextView(this);
        title.setText("Object model"); title.setTextSize(23); title.setTextColor(palette.text);
        title.setPadding(dp(12),0,0,0);
        bar.addView(title);
        layout.addView(bar);
        var hint=new TextView(this);
        hint.setText("Opening saved model…"); hint.setTextColor(palette.muted);
        hint.setPadding(dp(16),dp(8),dp(16),dp(12));
        layout.addView(hint);
        String name=getIntent().getStringExtra(MODEL);
        new Thread(()->{
            try {
                var renderer=new MeshRenderer(ScanFiles.load(getApplicationContext(),name));
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed()) return;
                    hint.setText("Drag to rotate · Pinch to zoom\nUnscanned areas are left open.");
                    view=new GLSurfaceView(this);
                    view.setContentDescription("3D object model");
                    view.setEGLContextClientVersion(2);
                    view.setRenderer(renderer);
                    view.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
                    bindGestures(renderer);
                    layout.addView(view,new LinearLayout.LayoutParams(-1,0,1));
                    if(!resumed) view.onPause();
                });
            } catch(IOException ex) {
                runOnUiThread(()->{ if(!isDestroyed()) hint.setText("This saved model could not be opened."); });
            }
        },"copycat-model").start();
    }

    @SuppressLint("ClickableViewAccessibility") // The surface is a drag/pinch controller, not a click target.
    private void bindGestures(MeshRenderer renderer) {
        var scale=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float factor=detector.getScaleFactor();
                view.queueEvent(()->renderer.zoom=Math.max(.65f,Math.min(2.5f,renderer.zoom*factor)));
                view.requestRender();
                return true;
            }
        });
        view.setOnTouchListener(new android.view.View.OnTouchListener() {
            private float x,y;
            private boolean drag;
            @Override public boolean onTouch(android.view.View surface,MotionEvent event) {
                scale.onTouchEvent(event);
                switch(event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: drag=true; break;
                    case MotionEvent.ACTION_POINTER_DOWN: case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: drag=false; break;
                    case MotionEvent.ACTION_MOVE:
                        if(drag && event.getPointerCount()==1 && !scale.isInProgress()) {
                            float dx=(event.getX()-x)/dp(1)*.55f, dy=(event.getY()-y)/dp(1)*.55f;
                            view.queueEvent(()->{ renderer.yaw=(renderer.yaw+dx)%360; renderer.pitch=Math.max(-89,Math.min(89,renderer.pitch+dy)); });
                            view.requestRender();
                        }
                        break;
                    default: break;
                }
                x=event.getX(); y=event.getY();
                return true;
            }
        });
    }

    @Override protected void onResume() { super.onResume(); resumed=true; if(view!=null) view.onResume(); }
    @Override protected void onPause() { resumed=false; if(view!=null) view.onPause(); super.onPause(); }

    private static final class MeshRenderer implements GLSurfaceView.Renderer {
        private final FloatBuffer vertices;
        private final int vertexCount;
        private final float[] projection=new float[16], transform=new float[16], mvp=new float[16];
        private float yaw=25,pitch=15,zoom=1;
        private int program,xyz,normal,matrix,rotation;

        MeshRenderer(float[] triangles) {
            float[] min={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE}, max={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
            for(int i=0;i<triangles.length;i++) {
                int axis=i%3;
                min[axis]=Math.min(min[axis],triangles[i]);
                max[axis]=Math.max(max[axis],triangles[i]);
            }
            float[] mid={(min[0]+max[0])*.5f,(min[1]+max[1])*.5f,(min[2]+max[2])*.5f};
            float size=Math.max(.001f,Math.max(max[0]-min[0],Math.max(max[1]-min[1],max[2]-min[2])));
            vertices=ScanGl.buffer(triangles.length*2);
            vertexCount=triangles.length/3;
            for(int i=0;i<triangles.length;i+=9) {
                float ux=triangles[i+3]-triangles[i], uy=triangles[i+4]-triangles[i+1], uz=triangles[i+5]-triangles[i+2];
                float vx=triangles[i+6]-triangles[i], vy=triangles[i+7]-triangles[i+1], vz=triangles[i+8]-triangles[i+2];
                float nx=uy*vz-uz*vy, ny=uz*vx-ux*vz, nz=ux*vy-uy*vx;
                float len=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
                if(len==0) len=1;
                for(int j=i;j<i+9;j+=3) {
                    vertices.put((triangles[j]-mid[0])/size).put((triangles[j+1]-mid[1])/size).put((triangles[j+2]-mid[2])/size);
                    vertices.put(nx/len).put(ny/len).put(nz/len);
                }
            }
            vertices.rewind();
        }

        @Override public void onSurfaceCreated(GL10 ignored,EGLConfig config) {
            program=ScanGl.program(
                "attribute vec3 p,n; uniform mat4 m,r; varying mediump vec3 normal; void main(){gl_Position=m*vec4(p,1.); normal=(r*vec4(n,0.)).xyz;}",
                "precision mediump float; varying mediump vec3 normal; void main(){ vec3 n=normalize(normal); if(n.z<0.) n=-n; float light=.34+.66*max(0.,dot(n,normalize(vec3(-.35,.65,.8)))); gl_FragColor=vec4(vec3(.56,.93,.80)*light,1.); }");
            xyz=GLES20.glGetAttribLocation(program,"p"); normal=GLES20.glGetAttribLocation(program,"n");
            matrix=GLES20.glGetUniformLocation(program,"m"); rotation=GLES20.glGetUniformLocation(program,"r");
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glClearColor(.075f,.07f,.12f,1);
        }

        @Override public void onSurfaceChanged(GL10 ignored,int width,int height) {
            GLES20.glViewport(0,0,width,height);
            float aspect=(float)Math.max(1,width)/Math.max(1,height);
            float verticalFov=(float)Math.toDegrees(2*Math.atan(.45/Math.min(1,aspect)));
            Matrix.perspectiveM(projection,0,verticalFov,aspect,.05f,30);
        }

        @Override public void onDrawFrame(GL10 ignored) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
            Matrix.setIdentityM(transform,0);
            Matrix.translateM(transform,0,0,0,-2.25f/zoom);
            Matrix.rotateM(transform,0,pitch,1,0,0);
            Matrix.rotateM(transform,0,yaw,0,1,0);
            Matrix.multiplyMM(mvp,0,projection,0,transform,0);
            GLES20.glUseProgram(program);
            GLES20.glUniformMatrix4fv(matrix,1,false,mvp,0);
            GLES20.glUniformMatrix4fv(rotation,1,false,transform,0);
            vertices.position(0);
            GLES20.glVertexAttribPointer(xyz,3,GLES20.GL_FLOAT,false,24,vertices);
            vertices.position(3);
            GLES20.glVertexAttribPointer(normal,3,GLES20.GL_FLOAT,false,24,vertices);
            GLES20.glEnableVertexAttribArray(xyz); GLES20.glEnableVertexAttribArray(normal);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,vertexCount);
        }
    }
}
