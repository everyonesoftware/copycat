package org.everyonesoftware.copycat;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;

public final class MainActivity extends ComponentActivity {
    private static final int GRANTS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private enum Screen { LIBRARY, CHOOSE, CAPTURE, THEMES }
    private enum Mode {
        OBJECT("Object", "Keep the curves and fine detail.", "Start at eye level, then circle the object. Overlap each photo with the last. Take a second pass from higher up to catch the top."),
        ROOM("Room", "Capture the structure of an interior.", "Walk the perimeter and photograph wall corners, the floor, and ceiling edges. Catch the same wall above and beside furniture when possible."),
        EXTERIOR("Exterior", "Walk around a building from outside.", "Work your way around the building. Take extra overlapping photos through corners. Roof areas you cannot see are not captured.");
        final String title, summary, guide;
        Mode(String title, String summary, String guide) { this.title=title; this.summary=summary; this.guide=guide; }
        String id() { return name().toLowerCase(java.util.Locale.ROOT); }
        static Mode from(File session) { return valueOf(CaptureStore.mode(session).toUpperCase(java.util.Locale.ROOT)); }
    }
    private KittenTheme theme;
    private Screen screen=Screen.LIBRARY, previous=Screen.LIBRARY;
    private Mode mode=Mode.OBJECT;
    private CaptureStore store;
    private File session;
    private Uri pendingUri;
    private LinearLayout body;
    private ScrollView scroller;
    private String error;
    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { navigateBack(); }
    };
    private final androidx.activity.result.ActivityResultLauncher<Intent> camera = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> onPhotoResult(result.getResultCode()));

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getOnBackPressedDispatcher().addCallback(this, back);
        store=new CaptureStore(new File(getFilesDir(),"captures"),MainActivity::decodesJpeg);
        theme=KittenTheme.valueOf(getPreferences(MODE_PRIVATE).getString("kitten", "ORIGINAL"));
        applyLauncher();
        if(saved!=null) {
            screen=Screen.valueOf(saved.getString("screen", "LIBRARY"));
            previous=Screen.valueOf(saved.getString("previous", "LIBRARY"));
            mode=Mode.valueOf(saved.getString("mode", "OBJECT"));
            String name=saved.getString("session");
            if(name!=null) try { session=store.resolve(name); } catch(IOException x) { screen=Screen.LIBRARY; }
            String uri=saved.getString("pending");
            if(uri!=null && session!=null) pendingUri=Uri.parse(uri);
        }
        render();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen",screen.name()); out.putString("previous",previous.name()); out.putString("mode",mode.name());
        if(session!=null) out.putString("session",session.getName());
        if(pendingUri!=null) out.putString("pending",pendingUri.toString());
    }

    private ComponentName alias(KittenTheme t) { return new ComponentName(this,getPackageName()+"."+t.alias); }
    private void applyLauncher() {
        var manager=getPackageManager();
        if(Build.VERSION.SDK_INT>=33) {
            var changes=new ArrayList<PackageManager.ComponentEnabledSetting>();
            for(var t:KittenTheme.values()) {
                int target=desired(t);
                if(manager.getComponentEnabledSetting(alias(t))!=target)
                    changes.add(new PackageManager.ComponentEnabledSetting(alias(t),target,PackageManager.DONT_KILL_APP));
            }
            if(!changes.isEmpty()) manager.setComponentEnabledSettings(changes);
        } else {
            setAlias(manager,theme);
            for(var t:KittenTheme.values()) if(t!=theme) setAlias(manager,t);
        }
    }
    private int desired(KittenTheme t) { return t==theme?PackageManager.COMPONENT_ENABLED_STATE_ENABLED:PackageManager.COMPONENT_ENABLED_STATE_DISABLED; }
    private void setAlias(PackageManager manager, KittenTheme t) {
        if(manager.getComponentEnabledSetting(alias(t))!=desired(t))
            manager.setComponentEnabledSetting(alias(t),desired(t),PackageManager.DONT_KILL_APP);
    }

    private void capture() {
        if(pendingUri!=null) return;
        try {
            if(session==null) session=store.create(mode.id());
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".captures",store.pending(session));
            Intent intent=new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT,uri);
            intent.addFlags(GRANTS);
            intent.setClipData(ClipData.newRawUri("Copycat photo destination",uri));
            pendingUri=uri;
            camera.launch(intent);
        } catch (ActivityNotFoundException x) {
            pendingUri=null; error="No camera app is available on this device."; render();
        } catch (IOException | SecurityException x) {
            pendingUri=null; error="Could not open the camera or prepare photo storage."; render();
        }
    }

    private void onPhotoResult(int result) {
        if(session==null || pendingUri==null) return;
        String file=pendingUri.getLastPathSegment();
        revokeUriPermission(pendingUri,GRANTS);
        pendingUri=null;
        try {
            boolean saved=store.finish(session,file,result==RESULT_OK);
            if(result==RESULT_OK&&!saved) error="The camera did not return a usable photo. Try again.";
        } catch(IOException x) { error="The photo could not be saved. Try again."; }
        screen=Screen.CAPTURE;
        render();
    }

    private static boolean decodesJpeg(File file) {
        var opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),opts);
        int biggest=Math.max(opts.outWidth,opts.outHeight);
        if(opts.outWidth<=0||opts.outHeight<=0||biggest>32768||!"image/jpeg".equals(opts.outMimeType))return false;
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=1;
        while(biggest/opts.inSampleSize>1024)opts.inSampleSize*=2;
        var sample=BitmapFactory.decodeFile(file.getPath(),opts);
        if(sample==null)return false;
        sample.recycle();return true;
    }

    private void go(Screen next) { error=null; screen=next; render(); }
    private void leaveCapture(Screen next) {
        if(session!=null) try { store.discardEmpty(session); } catch(IOException ignored) { /* An empty folder is not a library item. */ }
        session=null; go(next);
    }
    private void navigateBack() {
        switch(screen) {
            case CAPTURE: leaveCapture(Screen.LIBRARY); break;
            case THEMES: go(previous); break;
            case CHOOSE: go(Screen.LIBRARY); break;
            default: break;
        }
    }

    private int dp(float v) { return Math.round(v*getResources().getDisplayMetrics().density); }
    private LinearLayout column() { var v=new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private GradientDrawable panel(int color,int border,int radius) {
        var d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius));
        if(border!=0) d.setStroke(dp(1),border); return d;
    }
    private TextView text(String s,int size,int fg,boolean bold) {
        var t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(fg);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL)); return t;
    }
    private void add(LinearLayout target,View view,int top) {
        var p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(top); target.addView(view,p);
    }
    private Button button(String s,boolean primary,Runnable action) {
        var b=new Button(this); b.setAllCaps(false); b.setText(s); b.setTextColor(primary?theme.onAccent:theme.text); b.setTextSize(16);
        b.setMinHeight(dp(52)); b.setPadding(dp(14),dp(9),dp(14),dp(9));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x224b5287),panel(primary?theme.accent:theme.surface,primary?0:theme.border,13),null));
        b.setOnClickListener(v->action.run()); return b;
    }
    private void heading(String kicker,String title,String sub) {
        add(body,text(kicker,12,theme.accent,true),0); add(body,text(title,33,theme.text,true),7);
        add(body,text(sub,16,theme.muted,false),8);
    }
    private void card(String title,String desc) {
        var block=column(); block.setPadding(dp(15),dp(13),dp(15),dp(14)); block.setBackground(panel(theme.surface,theme.border,14));
        add(block,text(title,17,theme.text,true),0); add(block,text(desc,15,theme.muted,false),5); add(body,block,14);
    }
    private void render() {
        back.setEnabled(screen!=Screen.LIBRARY);
        var root=column(); root.setBackgroundColor(theme.bg);
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        boolean darkIcons=theme==KittenTheme.MARMALADE||theme==KittenTheme.PATCHWORK||theme==KittenTheme.BLUE_POINT;

        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            var bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom); return insets;
        });
        var top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(17),dp(9),dp(17),dp(8));
        var logo=new ImageView(this); logo.setImageResource(theme.icon); top.addView(logo,new LinearLayout.LayoutParams(dp(47),dp(47)));
        var brand=text("Copycat",24,theme.text,true); var brandParams=new LinearLayout.LayoutParams(0,-2,1); brandParams.leftMargin=dp(9); top.addView(brand,brandParams);
        if(screen==Screen.LIBRARY) top.addView(button("Themes",false,()->{previous=screen;go(Screen.THEMES);}));
        else top.addView(button("Back",false,this::navigateBack));
        root.addView(top);
        var scroll=new ScrollView(this); scroll.setFillViewport(true); scroller=scroll;
        body=column(); body.setPadding(dp(21),dp(21),dp(21),dp(27)); scroll.addView(body); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        switch(screen) {
            case LIBRARY:
                heading("SCAN LIBRARY","Your scans","Capture objects, rooms, and buildings. Saved photos stay on this device.");
                add(body,button("New scan",true,()->go(Screen.CHOOSE)),20);
                add(body,text("Projects",20,theme.text,true),24);
                var sessions=store.sessions();
                if(sessions.isEmpty()) card("No captures yet","Start a scan to collect overlapping photos.");
                for(File item:sessions) {
                    int n=store.frames(item).size();
                    String date=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(item.lastModified()));
                    add(body,button(Mode.from(item).title+" · "+n+(n==1?" photo":" photos")+"\n"+date,false,()->{mode=Mode.from(item);session=item;go(Screen.CAPTURE);}),10);
                }
                break;
            case CHOOSE:
                heading("NEW SCAN","What are you scanning?","Choose the guide that matches your subject.");
                for(var kind:Mode.values()) add(body,button(kind.title+"\n"+kind.summary,false,()->{mode=kind;session=null;go(Screen.CAPTURE);}),14);
                break;
            case CAPTURE:
                heading("CAPTURE GUIDE",mode.title+" scan",mode.guide);
                int count=session==null?0:store.frames(session).size();
                card(count+(count==1?" photo saved":" photos saved"),"Each photo opens Android’s camera. Reconstruction is not available in this build.");
                if(error!=null) card("Capture needs attention",error);
                var take=button("Take photo",true,()->{error=null;capture();}); take.setEnabled(pendingUri==null); add(body,take,17);
                add(body,button("Done",false,()->leaveCapture(Screen.LIBRARY)),10);
                break;
            case THEMES:
                heading("APPEARANCE","Pick your Copy Kitten","Your app colors and launcher icon change together.");
                for(var choice:KittenTheme.values()) {
                    var b=button(choice.title+" · "+choice.cat+(choice==theme?" · Selected":""),choice==theme,()->{
                        if(choice==theme)return;
                        getPreferences(MODE_PRIVATE).edit().putString("kitten",choice.name()).apply();
                        theme=choice;applyLauncher();int y=scroll.getScrollY();render();
                        var updated=scroller;
                        updated.post(()->updated.scrollTo(0,y));
                    });
                    var drawable=getDrawable(choice.icon); drawable.setBounds(0,0,dp(37),dp(37));
                    b.setCompoundDrawablesRelative(drawable,null,null,null); b.setCompoundDrawablePadding(dp(9)); b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                    add(body,b,9);
                }
                break;
        }
        setContentView(root);
        var system=WindowCompat.getInsetsController(getWindow(),root);
        system.setAppearanceLightStatusBars(darkIcons);
        system.setAppearanceLightNavigationBars(darkIcons);
    }
}
