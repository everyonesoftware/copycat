package org.everyonesoftware.copycat;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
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
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import java.io.File;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Date;
import net.everyonesoftware.android.launcher.LauncherIcons;

public final class MainActivity extends ComponentActivity {
    private enum Screen { LIBRARY, SETTINGS }
    private KittenTheme theme;
    private LauncherIcons launcherIcons;
    private CopycatUpdateController updater;
    private Screen screen=Screen.LIBRARY;
    private LinearLayout body;
    private ScrollView scroller;

    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { navigateBack(); }
    };

    private final androidx.activity.result.ActivityResultLauncher<Intent> installPermission = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> updater.permissionReturned());
    private final androidx.activity.result.ActivityResultLauncher<Intent> installer = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> updater.installerReturned(result.getResultCode()==RESULT_OK));

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        updater=new ViewModelProvider(this).get(CopycatUpdateController.class);
        getOnBackPressedDispatcher().addCallback(this, back);
        theme=KittenTheme.valueOf(getPreferences(MODE_PRIVATE).getString("kitten", "ORIGINAL"));
        launcherIcons=new LauncherIcons(this, aliasName(KittenTheme.ORIGINAL),
            Arrays.stream(KittenTheme.values()).filter(t->t!=KittenTheme.ORIGINAL).map(MainActivity::aliasName).toArray(String[]::new));
        applyLauncher();
        if(saved!=null) {
            String savedScreen=saved.getString("screen", "LIBRARY");
            if("SETTINGS".equals(savedScreen)||"THEMES".equals(savedScreen)||"UPDATES".equals(savedScreen)) screen=Screen.SETTINGS;
        }
        if(screen==Screen.SETTINGS) render();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen",screen.name());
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

    @Override protected void onResume() {
        super.onResume();
        if(screen==Screen.LIBRARY) render();
    }

    private void go(Screen next) { screen=next; render(); }
    private void navigateBack() {
        if(screen==Screen.SETTINGS) go(Screen.LIBRARY);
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
                heading("SCAN LIBRARY","Your scans","Walk around an object to build a 3D model on this device.");
                add(body,button("Scan an object",true,()->startActivity(ScanActivity.intent(this,LiveScanActivity.class,theme))),20);
                add(body,text("Saved models",20,theme.text,true),24);
                var models=ScanFiles.list(this);
                if(models.length==0) card("No models yet","Start with a still, textured object in good light.");
                for(File item:models) {
                    String date=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(item.lastModified()));
                    add(body,button("Object scan\n"+date,false,()->startActivity(ModelActivity.open(this,theme,item.getName()))),10);
                }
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
