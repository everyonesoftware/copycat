package org.everyonesoftware.copycat;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.result.contract.ActivityResultContracts;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Config;
import com.google.ar.core.Session;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.FatalException;
import com.google.ar.core.exceptions.UnavailableException;
import java.io.IOException;

public final class LiveScanActivity extends ScanActivity {
    private static final float[] RADII={.15f,.24f,.38f};
    private static final String[] SIZES={"Small", "Medium", "Large"};
    private static final String WARMUP="Move the phone gently to start tracking.";
    private GLSurfaceView preview;
    private LiveScanRenderer renderer;
    private Session session;
    private TextView status,reticle;
    private Button action,size;
    private boolean running,resumed,permissionPrompted,installRequested,recording,working,cameraFailed;
    private int sizeIndex=1;
    private long noticeUntil;
    private final androidx.activity.result.ActivityResultLauncher<String> permission=registerForActivityResult(
        new ActivityResultContracts.RequestPermission(),granted->{
            if(granted && resumed) startCamera();
            else if(!granted) message("Camera access is required for live scanning.","Allow camera");
        });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(state!=null) {
            permissionPrompted=state.getBoolean("permission");
            installRequested=state.getBoolean("install");
            sizeIndex=state.getInt("size",1);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        var head=new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        var back=new Button(this);
        back.setText("Cancel"); back.setOnClickListener(v->finish());
        head.addView(back);
        var title=new TextView(this);
        title.setPadding(dp(12),0,0,0); title.setTextSize(23); title.setTextColor(palette.text);
        title.setText("Live object scan"); head.addView(title);
        layout.addView(head);
        var frame=new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        preview=new GLSurfaceView(this);
        preview.setEGLContextClientVersion(2);
        renderer=new LiveScanRenderer(this,preview);
        preview.setRenderer(renderer);
        frame.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        reticle=new TextView(this);
        reticle.setText("+"); reticle.setTextSize(36); reticle.setTextColor(Color.WHITE);
        reticle.setGravity(Gravity.CENTER); reticle.setShadowLayer(dp(3),0,0,Color.BLACK);
        reticle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame.addView(reticle,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        layout.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        var controls=new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(16),dp(10),dp(16),dp(8));
        status=new TextView(this);
        status.setTextColor(palette.text); status.setTextSize(15);
        controls.addView(status);
        var buttons=new LinearLayout(this);
        size=new Button(this);
        updateSize();
        size.setOnClickListener(v->{ sizeIndex=(sizeIndex+1)%RADII.length; updateSize(); });
        buttons.addView(size,new LinearLayout.LayoutParams(0,-2,1));
        action=new Button(this);
        action.setText("Start scan");
        action.setOnClickListener(v->act());
        buttons.addView(action,new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(buttons);
        layout.addView(controls);
        message("Opening live camera…",null);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("permission",permissionPrompted);
        state.putBoolean("install",installRequested);
        state.putInt("size",sizeIndex);
    }

    @Override protected void onResume() {
        super.onResume(); resumed=true;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            if(!permissionPrompted) askPermission();
            else message("Camera access is required for live scanning.","Allow camera");
        } else startCamera();
    }

    private void askPermission() {
        permissionPrompted=true;
        permission.launch(Manifest.permission.CAMERA);
    }

    private void startCamera() {
        if(running || cameraFailed) return;
        try {
            if(session==null) {
                if(ArCoreApk.getInstance().requestInstall(this,!installRequested)==ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    installRequested=true;
                    message("Set up Google Play Services for AR to continue.",null);
                    return;
                }
                session=new Session(this);
                if(!session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                    cameraError("This device does not support ARCore Depth. Live scanning is unavailable.");
                    return;
                }
                var config=session.getConfig();
                config.setDepthMode(Config.DepthMode.AUTOMATIC);
                config.setFocusMode(Config.FocusMode.AUTO);
                config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);
                session.configure(config);
            }
            session.resume();
            renderer.attach(session);
            preview.onResume();
            running=true;
            message(WARMUP,recording && !working?"Finish scan":null);
        } catch(UnavailableException ex) {
            cameraError("Live scanning needs a compatible device and up-to-date Google Play Services for AR.");
        } catch(CameraNotAvailableException | FatalException | SecurityException ex) {
            cameraError("The live camera is unavailable. Close other camera apps and reopen the scanner.");
        }
    }

    private void act() {
        noticeUntil=0;
        if(working) return;
        if(!running && !recording) {
            if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) askPermission();
            return;
        }
        working=true;
        action.setEnabled(false);
        size.setEnabled(false);
        if(recording) {
            message("Saving model…",null);
            preview.queueEvent(renderer::finishScan);
        } else {
            message("Finding the object under the crosshair…",null);
            float radius=RADII[sizeIndex];
            preview.queueEvent(()->renderer.requestStart(radius));
        }
    }

    private void updateSize() { size.setText("Size: "+SIZES[sizeIndex]); }

    private void message(String text,String label) {
        if(!text.contentEquals(status.getText())) status.setText(text);
        action.setEnabled(label!=null);
        if(label!=null && !label.contentEquals(action.getText())) action.setText(label);
        size.setEnabled(running && !recording && !working && !cameraFailed);
    }

    void tracking(boolean tracked,int count) {
        if(!running || working || cameraFailed || SystemClock.uptimeMillis()<noticeUntil) return;
        if(recording) message(!tracked?"Tracking paused. Move back toward a scanned view.":
            count==ScanMesh.MAX_TRIANGLES?"Model limit reached. Finish to view it.":
            "Circle slowly, then tilt down to scan the top.\n"+count+" surface triangles", "Finish scan");
        else message(tracked?"Aim at the center of a still object, then start. Match the size first.":WARMUP,tracked?"Start scan":null);
    }

    void started(boolean success) {
        if(isFinishing() || isDestroyed() || cameraFailed) return;
        working=false;
        recording=success;
        reticle.setVisibility(success?View.INVISIBLE:View.VISIBLE);
        if(success) tracking(true,0);
        else notice("No reliable depth at the crosshair. Move sideways a little, aim again, then start.","Start scan");
    }

    void completed(float[] triangles) {
        if(isFinishing() || isDestroyed()) return;
        if(triangles==null) {
            working=false;
            if(cameraFailed) message("The camera stopped before there was enough surface to save. Start a new scan.",null);
            else notice("Not enough surface yet. Keep circling slowly in good light.","Finish scan");
            return;
        }
        new Thread(()->{
            try {
                String name=ScanFiles.save(getApplicationContext(),triangles);
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed()) return;
                    if(resumed) startActivity(ModelActivity.open(this,palette,name));
                    finish();
                });
            } catch(IOException ex) {
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed()) return;
                    working=false;
                    notice("Couldn't save this model. Check available storage, then try again.","Finish scan");
                });
            }
        },"copycat-save-model").start();
    }

    void cameraError(String text) {
        cameraFailed=true;
        if(recording && working) return; // A queued save can still finish without the camera.
        working=false;
        message(recording?"The camera stopped. Finish to keep the surface captured so far.":text,
            recording?"Finish scan":null);
    }

    private void notice(String text,String label) {
        noticeUntil=SystemClock.uptimeMillis()+4500;
        message(text,label);
    }

    @Override protected void onPause() {
        resumed=false;
        if(running) {
            preview.onPause();
            session.pause();
            running=false;
        }
        super.onPause();
    }

    @Override protected void onDestroy() {
        if(session!=null) {
            Session toClose=session;
            new Thread(toClose::close,"copycat-ar-close").start();
        }
        super.onDestroy();
    }
}
