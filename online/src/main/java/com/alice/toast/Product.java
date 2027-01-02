package com.alice.toast;

/**
 * Dynamic runtime style context for the migrated original Toast appearance engine.
 */
public final class Product {
    public static volatile String STYLE = "toast";
    public static volatile boolean BACKDROP = true;
    public static volatile boolean SMARTISAN = true;

    private Product() {}

    public static void configureOffline(String style, boolean backdrop, boolean smartisan) {
        String s = style == null ? "toast" : style.trim().toLowerCase();
        if ("crystal".equals(s)) s = "ios6";
        STYLE = s;
        BACKDROP = backdrop;
        SMARTISAN = smartisan;
    }

    public static void setActiveStyle(String styleId) {
        String s = styleId == null ? "toast" : styleId.trim().toLowerCase();
        if ("crystal".equals(s)) s = "ios6";
        STYLE = s;
        BACKDROP = true;
        SMARTISAN = "toast".equals(s) || "light".equals(s) || "ios6".equals(s);
    }
}
