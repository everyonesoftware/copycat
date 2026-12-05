package org.everyonesoftware.copycat;

import android.graphics.Color;

public enum KittenTheme {
    ORIGINAL("Original", "Mint mascot", "LauncherOriginal", R.mipmap.ic_original, "#242044", "#302753", "#534875", "#F7F2FF", "#CBC1E2", "#A5F6D6", "#252046"),
    MARMALADE("Marmalade", "Orange tabby", "LauncherMarmalade", R.mipmap.ic_marmalade, "#FFF4E3", "#FFFAF2", "#E7C9AD", "#392216", "#755440", "#9E421C", "#FFF7ED"),
    BLACK_TIE("Black Tie", "Tuxedo", "LauncherBlackTie", R.mipmap.ic_black_tie, "#181C26", "#232936", "#41495B", "#FCF8EE", "#BABFCD", "#F8D78D", "#261F15"),
    PATCHWORK("Patchwork", "Calico", "LauncherPatchwork", R.mipmap.ic_patchwork, "#FFF5EF", "#FFFCF7", "#E6C9BD", "#442923", "#76554B", "#994932", "#FFF9F3"),
    BLUE_POINT("Blue Point", "Siamese", "LauncherBluePoint", R.mipmap.ic_blue_point, "#ECF4FC", "#F7FAFE", "#C1D2E6", "#222F47", "#4B607C", "#365B8B", "#FFFFFF"),
    SILVER_SAGE("Silver Sage", "Russian Blue", "LauncherSilverSage", R.mipmap.ic_silver_sage, "#192E2E", "#243B3B", "#466363", "#F0FAF4", "#ADC8BD", "#BCE8AC", "#1C302A");
    final String title, cat, alias;
    final int icon, bg, surface, border, text, muted, accent, onAccent;
    KittenTheme(String title, String cat, String alias, int icon, String... values) {
        this.title=title; this.cat=cat; this.alias=alias; this.icon=icon;
        bg=Color.parseColor(values[0]); surface=Color.parseColor(values[1]); border=Color.parseColor(values[2]);
        text=Color.parseColor(values[3]); muted=Color.parseColor(values[4]); accent=Color.parseColor(values[5]); onAccent=Color.parseColor(values[6]);
    }
}
