package org.everyonesoftware.copycat;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import androidx.activity.ComponentActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

abstract class ScanActivity extends ComponentActivity {
    private static final String THEME="palette";
    KittenTheme palette;
    LinearLayout layout;

    static Intent intent(Context context,Class<?> activity,KittenTheme theme) {
        return new Intent(context,activity).putExtra(THEME,theme.name());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String theme=getIntent().getStringExtra(THEME);
        palette=theme==null?KittenTheme.ORIGINAL:KittenTheme.valueOf(theme);
        layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(palette.bg);
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        ViewCompat.setOnApplyWindowInsetsListener(layout,(view,insets)->{
            var safe=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom);
            return insets;
        });
        setContentView(layout);
        boolean light=palette==KittenTheme.MARMALADE || palette==KittenTheme.PATCHWORK || palette==KittenTheme.BLUE_POINT;
        var bars=WindowCompat.getInsetsController(getWindow(),layout);
        bars.setAppearanceLightStatusBars(light);
        bars.setAppearanceLightNavigationBars(light);
    }

    int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
