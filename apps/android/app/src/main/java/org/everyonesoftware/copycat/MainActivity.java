package org.everyonesoftware.copycat;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Date;
import net.everyonesoftware.android.launcher.LauncherIcons;

public final class MainActivity extends ComponentActivity {
    private static final int GRANTS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private enum Screen { LIBRARY, CHOOSE, CAPTURE, SETTINGS }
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
    private LauncherIcons launcherIcons;
    private CopycatUpdateController updater;
    private Screen screen=Screen.LIBRARY;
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
    private final androidx.activity.result.ActivityResultLauncher<Intent> installPermission = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> updater.permissionReturned());
    private final androidx.activity.result.ActivityResultLauncher<Intent> installer = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> updater.installerReturned(result.getResultCode()==RESULT_OK));

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        updater=new ViewModelProvider(this).get(CopycatUpdateController.class);
        getOnBackPressedDispatcher().addCallback(this, back);
        store=new CaptureStore(new File(getFilesDir(),"captures"),MainActivity::decodesJpeg);
        theme=KittenTheme.valueOf(getPreferences(MODE_PRIVATE).getString("kitten", "ORIGINAL"));
        launcherIcons=new LauncherIcons(this, aliasName(KittenTheme.ORIGINAL),
            Arrays.stream(KittenTheme.values()).filter(t->t!=KittenTheme.ORIGINAL).map(MainActivity::aliasName).toArray(String[]::new));
        applyLauncher();
        if(saved!=null) {
            String savedScreen=saved.getString("screen", "LIBRARY");
            screen="THEMES".equals(savedScreen)||"UPDATES".equals(savedScreen)?Screen.SETTINGS:Screen.valueOf(savedScreen);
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
        out.putString("screen",screen.name()); out.putString("mode",mode.name());
        if(session!=null) out.putString("session",session.getName());
        if(pendingUri!=null) out.putString("pending",pendingUri.toString());
    }

    private static String aliasName(KittenTheme t) { return MainActivity.class.getPackage().getName()+"."+t.alias; }
    private void applyLauncher() { launcherIcons.select(aliasName(theme)); }

    void installUpdate() {
        if (!canLaunchUpdate()) return;
        updater.install(intent -> launchUpdateActivity(installPermission,intent), intent -> launchUpdateActivity(installer,intent));
    }

    @Override protected void onPause() {
        updater.invalidateInstallPreparation();
        super.onPause();
    }

    private boolean canLaunchUpdate() {
        return screen==Screen.SETTINGS && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
    }

    private boolean launchUpdateActivity(androidx.activity.result.ActivityResultLauncher<Intent> launcher,Intent intent) {
        if (!canLaunchUpdate()) return false;
        launcher.launch(intent);
        return true;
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
            case SETTINGS: go(Screen.LIBRARY); break;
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
    private Spinner themePicker(ScrollView scroll) {
        var picker=new Spinner(this,Spinner.MODE_DROPDOWN);
        picker.setId(View.generateViewId());
        picker.setBackground(new RippleDrawable(ColorStateList.valueOf(0x224b5287),panel(theme.surface,theme.border,13),null));
        picker.setPopupBackgroundDrawable(panel(theme.surface,theme.border,13));
        var choices=KittenTheme.values();
        picker.setAdapter(new ArrayAdapter<KittenTheme>(this,android.R.layout.simple_spinner_item,choices) {
            private View row(int position,boolean dropdown) {
                var choice=getItem(position);
                String label=choice.title+" · "+choice.cat;
                if(dropdown && choice==theme) label+=" · Selected";
                var item=text(label,16,theme.text,choice==theme);
                item.setMinHeight(dp(52));
                item.setPadding(dp(14),dp(7),dp(14),dp(7));
                item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                var icon=getDrawable(choice.icon);
                icon.setBounds(0,0,dp(37),dp(37));
                var arrow=dropdown?null:getDrawable(R.drawable.ic_dropdown).mutate();
                if(arrow!=null) { arrow.setTint(theme.muted); arrow.setBounds(0,0,dp(24),dp(24)); }
                item.setCompoundDrawablesRelative(icon,null,arrow,null);
                item.setCompoundDrawablePadding(dp(9));
                return item;
            }
            @Override public View getView(int position,View convertView,ViewGroup parent) { return row(position,false); }
            @Override public View getDropDownView(int position,View convertView,ViewGroup parent) { return row(position,true); }
        });
        picker.setSelection(theme.ordinal());
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id) {
                var choice=choices[position];
                if(choice==theme)return;
                getPreferences(MODE_PRIVATE).edit().putString("kitten",choice.name()).apply();
                theme=choice;applyLauncher();int y=scroll.getScrollY();render(parent.hasFocus());
                var updated=scroller;
                updated.post(()->updated.scrollTo(0,y));
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        return picker;
    }
    private void render() { render(false); }
    private void render(boolean restoreThemeFocus) {
        if (screen!=Screen.SETTINGS) updater.invalidateInstallPreparation();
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
        if(screen==Screen.LIBRARY) top.addView(button("Settings",false,()->go(Screen.SETTINGS)));
        else top.addView(button("Back",false,this::navigateBack));
        root.addView(top);
        var scroll=new ScrollView(this); scroll.setFillViewport(true); scroller=scroll;
        body=column(); body.setPadding(dp(21),dp(21),dp(21),dp(27)); scroll.addView(body); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        Spinner settingsPicker=null;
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
            case SETTINGS:
                heading("COPYCAT","Settings","Manage appearance and app updates.");
                add(body,CopycatUpdates.create(this,theme,updater),24);
                var themesTitle=text("Themes",20,theme.text,true);
                var picker=themePicker(scroll);
                settingsPicker=picker;
                themesTitle.setLabelFor(picker.getId());
                ViewCompat.setAccessibilityHeading(themesTitle,true);
                add(body,themesTitle,24);
                add(body,text("Your app colors and launcher icon change together.",16,theme.muted,false),5);
                add(body,picker,9);
                break;
        }
        setContentView(root);
        if(restoreThemeFocus && settingsPicker!=null) settingsPicker.requestFocus();
        var system=WindowCompat.getInsetsController(getWindow(),root);
        system.setAppearanceLightStatusBars(darkIcons);
        system.setAppearanceLightNavigationBars(darkIcons);
    }
}
