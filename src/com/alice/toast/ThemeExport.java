package com.alice.toast;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import iconkit.PackMapping;
import iconkit.ThemeArchive;
import iconkit.ThemeVendorRules;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/** One export snapshot. Resolve the same catalog and choices as the APK writer. */
final class ThemeExport implements ThemeArchive.Renderer {
    static final class DynamicSupport {
        static final DynamicSupport NONE = new DynamicSupport(false, false, false);
        final boolean hasCalendar;
        final boolean hasClock;
        final boolean hasWeather;

        DynamicSupport(boolean hasCalendar, boolean hasClock, boolean hasWeather) {
            this.hasCalendar = hasCalendar;
            this.hasClock = hasClock;
            this.hasWeather = hasWeather;
        }

        boolean hasAny() {
            return hasCalendar || hasClock || hasWeather;
        }

        String summary() {
            if (!hasAny()) return "当前包暂未内置动态素材，开启后待素材上线自动生效";
            List<String> items = new ArrayList<>(3);
            if (hasCalendar) items.add("动态日历");
            if (hasClock) items.add("动态时钟");
            if (hasWeather) items.add("动态天气");
            String suffix = items.size() < 3 ? "（其余素材补齐后自动生效）" : "";
            return "当前包已就绪：" + String.join(" / ", items) + suffix;
        }
    }

    static final class FullThemeSupport {
        static final FullThemeSupport NONE = new FullThemeSupport(false, "");
        final boolean available;
        final String displayName;

        FullThemeSupport(boolean available, String displayName) {
            this.available = available;
            this.displayName = displayName;
        }
    }

    static FullThemeSupport detectFullThemeSupport(Context app) {
        try (ZipFile z = new ZipFile(app.getApplicationInfo().sourceDir)) {
            java.util.zip.ZipEntry entry = z.getEntry("assets/theme/theme.json");
            if (entry == null) return FullThemeSupport.NONE;
            try (InputStream in = z.getInputStream(entry)) {
                ByteArrayOutputStream raw = new ByteArrayOutputStream(2048);
                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) != -1) raw.write(buf, 0, n);
                ThemeArchive.FullThemeMeta meta = ThemeArchive.FullThemeMeta.parse(raw.toByteArray());
                return new FullThemeSupport(true, meta.displayName);
            }
        } catch (IOException ignored) {
            return FullThemeSupport.NONE;
        }
    }

    private ThemeArchive.FullThemeMeta fullThemeMeta;

    private static boolean hasApkDrawable(ZipFile z, String id) {
        return z.getEntry("res/drawable-nodpi-v4/" + id + ".webp") != null
                || z.getEntry("res/drawable-nodpi-v4/" + id + ".png") != null;
    }

    static DynamicSupport detectDynamicSupport(Context app) {
        try (ZipFile z = new ZipFile(app.getApplicationInfo().sourceDir)) {
            boolean allSprites = true;
            for (int day = 1; day <= 31; day++) {
                if (!hasApkDrawable(z, "calendar_d" + day)) {
                    allSprites = false;
                    break;
                }
            }
            boolean hasCalendar = allSprites || z.getEntry("assets/dynamic/calendar_bg.png") != null;
            boolean hasClock = z.getEntry("assets/dynamic/clock_dial.png") != null
                    && z.getEntry("assets/dynamic/clock_hour.png") != null
                    && z.getEntry("assets/dynamic/clock_minute.png") != null;
            boolean hasWeather = z.getEntry("assets/dynamic/weather_bg.png") != null
                    || z.getEntry("assets/dynamic/weather_sunny.png") != null;
            return new DynamicSupport(hasCalendar, hasClock, hasWeather);
        } catch (IOException ignored) {
            return DynamicSupport.NONE;
        }
    }

    private static final int PNG_CACHE_LIMIT=16*1024*1024;
    private final PackWriter catalog;
    private final Map<String,File> local=new HashMap<>();
    private final Map<String,android.content.ComponentName> unadaptedComponents=new HashMap<>();
    private final Map<String,byte[]> staticMaskCache=new HashMap<>();
    private final Context appContext;
    private final UnadaptedIconMask.Mode maskMode;
    private final ZipFile source;
    private final IconTone.Profile tone;
    private final Consumer<String> progress;
    private final AtomicBoolean cancelled;
    private final List<String> sample=new ArrayList<>();
    private final Set<String> sharedKeys=new HashSet<>();
    private final Map<String,byte[]> encodedCache=new HashMap<>();
    private final Map<String,byte[]> batchCache=new HashMap<>();
    private final Map<String,Bitmap> previewBitmaps=new HashMap<>();
    private final ThemeArchive.Format format;
    private final int size,inset;
    private final Bitmap reusable;
    private final Canvas reusableCanvas;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Rect fullCanvas;
    private final File tmpDir;
    private File dynamicFontFile;
    private Typeface dynamicTypeface;
    private boolean dynamicTypefaceLoaded;
    private ThemeArchive.DynamicMeta dynamicMeta;
    private volatile float cachedClockDialFill = -1f;
    private volatile float cachedVivoWrapperScale = Float.NaN;
    private volatile float cachedClockSurfaceLum = Float.NaN;
    private String calendarSelKey, clockSelKey, weatherSelKey;
    private boolean allowDynamicCalendar = true, allowDynamicClock = true, allowDynamicWeather = true;
    private Bitmap cachedClockDialRaw;
    private Bitmap cachedCalendarBgRaw;
    private final ExecutorService renderPool;
    private final ThreadLocal<WorkerScratch> workerScratch;
    private final List<Bitmap> workerBitmaps=Collections.synchronizedList(new ArrayList<>());
    private int cachedBytes,count,total;

    private static final class WorkerScratch {
        final Bitmap bitmap;
        final Canvas canvas;
        final Paint paint;
        WorkerScratch(int size) {
            this.bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            this.canvas=new Canvas(this.bitmap);
            this.paint=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        }
    }

    private ThemeExport(Context appContext,PackMapping.Labels labels,ZipFile source,IconTone.Profile tone,
                        UnadaptedIconMask.Mode maskMode,Consumer<String> progress,ThemeArchive.Format format,
                        AtomicBoolean cancelled,File tmpDir) {
        this.appContext=appContext;
        this.maskMode=maskMode==null?UnadaptedIconMask.Mode.OFF:maskMode;
        catalog=new PackWriter(labels);
        this.source=source;
        this.tone=tone;
        this.progress=progress;
        this.cancelled=cancelled;
        this.tmpDir=tmpDir;
        this.format=format;
        size=format.canvas();
        inset=format.inset();
        reusable=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        reusableCanvas=new Canvas(reusable);
        fullCanvas=new Rect(0,0,size,size);
        int workers=Math.min(4,Math.max(2,Runtime.getRuntime().availableProcessors()/2));
        renderPool=Executors.newFixedThreadPool(workers,r->{
            Thread t=new Thread(r,"toast-theme-worker");
            t.setDaemon(true);
            return t;
        });
        workerScratch=ThreadLocal.withInitial(()->{
            WorkerScratch ws=new WorkerScratch(size);
            workerBitmaps.add(ws.bitmap);
            return ws;
        });
    }

    private void clearPreviewCache() {
        for(Bitmap bmp:previewBitmaps.values()) {
            if(bmp!=null && !bmp.isRecycled()) bmp.recycle();
        }
        previewBitmaps.clear();
    }

    private void close() {
        renderPool.shutdownNow();
        clearPreviewCache();
        synchronized(workerBitmaps) {
            for(Bitmap bmp:workerBitmaps) {
                if(bmp!=null && !bmp.isRecycled()) bmp.recycle();
            }
            workerBitmaps.clear();
        }
        reusable.recycle();
        if(dynamicFontFile!=null) {
            dynamicFontFile.delete();
            dynamicFontFile=null;
        }
        dynamicTypeface=null;
        if(cachedClockDialRaw!=null && !cachedClockDialRaw.isRecycled()) cachedClockDialRaw.recycle();
        cachedClockDialRaw=null;
        if(cachedCalendarBgRaw!=null && !cachedCalendarBgRaw.isRecycled()) cachedCalendarBgRaw.recycle();
        cachedCalendarBgRaw=null;
        encodedCache.clear();
        batchCache.clear();
    }

    private static void checkCancel(AtomicBoolean cancelled) throws InterruptedIOException {
        if(cancelled!=null && cancelled.get()) throw new InterruptedIOException("已取消导出");
    }

    private static String asciiProduct(String prefix) {
        String[] parts=prefix.split("[-_]+");
        StringBuilder out=new StringBuilder();
        for(String part:parts) {
            if(part.isEmpty()) continue;
            if(out.length()>0) out.append(' ');
            out.append(Character.toUpperCase(part.charAt(0)));
            if(part.length()>1) out.append(part.substring(1));
        }
        return out.length()==0?"Toast":out.toString();
    }

    private static String unwrap(String flat) {
        return (flat.startsWith("ComponentInfo{") && flat.endsWith("}"))
                ? flat.substring(14,flat.length()-1) : flat;
    }

    private static String entryPackage(String flat) {
        flat=unwrap(flat);
        int slash=flat.indexOf('/');
        return slash>0?flat.substring(0,slash):flat;
    }

    private static String entryClass(String flat) {
        flat=unwrap(flat);
        int slash=flat.indexOf('/');
        if(slash<=0 || slash==flat.length()-1) return "";
        String pkg=flat.substring(0,slash), cls=flat.substring(slash+1);
        return cls.startsWith(".")?pkg+cls:cls;
    }

    private static LinkedHashMap<String,String> prioritize(Map<String,String> icons,
                                                          Map<String,String> choices,
                                                          Set<String> visible,
                                                          Set<String> packageKeys,
                                                          ThemeArchive.Format format) {
        LinkedHashMap<String,String> ordered=new LinkedHashMap<>();
        Set<String> chosenKeys=new HashSet<>();
        for(String flat:choices.keySet()) {
            chosenKeys.add(entryPackage(flat));
            String cls=entryClass(flat);
            if(!cls.isEmpty()) chosenKeys.add(cls);
        }
        Set<String> visibleKeys=new HashSet<>();
        for(String flat:visible) {
            visibleKeys.add(entryPackage(flat));
            String cls=entryClass(flat);
            if(!cls.isEmpty()) visibleKeys.add(cls);
        }
        for(Map.Entry<String,String> e:icons.entrySet()) {
            if(chosenKeys.contains(e.getKey())) ordered.put(e.getKey(),e.getValue());
        }
        for(Map.Entry<String,String> e:icons.entrySet()) {
            if(!ordered.containsKey(e.getKey()) && visibleKeys.contains(e.getKey()))
                ordered.put(e.getKey(),e.getValue());
        }
        for(Map.Entry<String,String> e:icons.entrySet()) {
            if(!ordered.containsKey(e.getKey()) && ThemeArchive.isVendorSystemKey(format,e.getKey()))
                ordered.put(e.getKey(),e.getValue());
        }
        if(packageKeys!=null && !packageKeys.isEmpty()) {
            for(Map.Entry<String,String> e:icons.entrySet()) {
                if(!ordered.containsKey(e.getKey()) && packageKeys.contains(e.getKey()))
                    ordered.put(e.getKey(),e.getValue());
            }
        }
        for(Map.Entry<String,String> e:icons.entrySet()) {
            ordered.putIfAbsent(e.getKey(),e.getValue());
        }
        return ordered;
    }

    private static final String THIRD_PARTY_THEME_NOTICE =
            "\n提示：第三方主题包可能触发厂商系统校验、试用限制或无法直接导入，这属于系统限制而非图标包本身问题，请自行搜索对应机型的第三方主题导入教程解决。";

    private static String importGuide(ThemeArchive.Format format) {
        return importGuide(format, false);
    }

    private static String importGuide(ThemeArchive.Format format, boolean fullTheme) {
        switch(format) {
            case HWT:
                return (fullTheme
                        ? "已打包为完整全局主题。将文件放入内部存储 Huawei/Themes/，打开「主题 → 我的」直接整包应用（或在混搭中按需勾选）。若未刷新请重启手机。"
                        : "将文件放入内部存储 Huawei/Themes/，打开「主题 → 我的」应用，或在混搭中只选「图标」。若未刷新请重启手机。")
                        + THIRD_PARTY_THEME_NOTICE;
            case HNT:
                return (fullTheme
                        ? "已打包为完整全局主题。将文件放入内部存储 Honor/Themes/（新版 MagicOS 可放入 Android/data/com.hihonor.android.thememanager/files/Download/Honor/Themes/），打开「主题 → 我的」整包应用（或按需混搭）。"
                        : "将文件放入内部存储 Honor/Themes/（新版 MagicOS 若未识别可放入 Android/data/com.hihonor.android.thememanager/files/Download/Honor/Themes/），打开「主题 → 我的」应用，或在混搭中只选「图标」。若未刷新请重启手机。")
                        + THIRD_PARTY_THEME_NOTICE;
            case COLOR:
                return (fullTheme
                        ? "已打包为完整全局主题（含壁纸/锁屏/桌面/系统界面配色）。ColorOS 12+ 桌面仍建议优先安装吐司 APK（无试用限制）。"
                        : "ColorOS 12+ 桌面建议直接安装吐司 APK（无试用限制）。使用 .theme 文件时，请用兼容的本地主题工具导入并仅选「图标」。")
                        + THIRD_PARTY_THEME_NOTICE;
            case MTZ:
                return (fullTheme
                        ? "已打包为完整全局主题（含 MAML 锁屏/桌面时钟/系统与控制中心配色）。大陆稳定版需通过设计师账号或第三方工具导入后整包或混搭应用。"
                        : "已打包为完整主题壳。MIUI / HyperOS 大陆稳定版需通过设计师账号或第三方工具导入，导入后在「混搭 → 图标」中应用。")
                        + THIRD_PARTY_THEME_NOTICE;
            case ITZ:
            case ITZ_COMPAT:
                return (fullTheme
                        ? "已打包为完整全局主题。推荐直接用「吐司图标助手」按模块一键热替换应用（支持勾选图标/壁纸/锁屏/桌面/系统与界面）。"
                        : "已打包为完整主题壳（兼容 VFont / zTheme）。新版 i主题不支持直接导入本地 ITZ，请使用 VFont（配合 Shizuku）或兼容工具应用。")
                        + THIRD_PARTY_THEME_NOTICE;
            case MAGISK:
            case MAGISK_VIVO:
                return "在 Magisk / KernelSU / APatch 中刷入后重启。";
            case ZIP:
            default:
                return "解压即可获取透明 PNG。";
        }
    }

    private static final String OS_PREFS = "toast_export_os_prefs";
    private static final String KEY_VIVO_OS = "vivo_os_target";
    private static final String KEY_MIUI_OS = "miui_os_target";
    private static final String KEY_COLOR_OS = "color_os_target";

    private static String readSystemProperty(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object val = sp.getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            return val instanceof String ? ((String) val).trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    static String getVivoOsTarget(Context ctx) {
        String v = ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).getString(KEY_VIVO_OS, "auto");
        return ("legacy".equals(v) || "os7".equals(v)) ? v : "auto";
    }

    static void setVivoOsTarget(Context ctx, String val) {
        String safe = ("legacy".equals(val) || "os7".equals(val)) ? val : "auto";
        ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_VIVO_OS, safe).apply();
    }

    static String getMiuiOsTarget(Context ctx) {
        String v = ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).getString(KEY_MIUI_OS, "auto");
        return ("14".equals(v) || "15".equals(v) || "17".equals(v)) ? v : "auto";
    }

    static void setMiuiOsTarget(Context ctx, String val) {
        String safe = ("14".equals(val) || "15".equals(val) || "17".equals(val)) ? val : "auto";
        ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MIUI_OS, safe).apply();
    }

    static String getColorOsTarget(Context ctx) {
        String v = ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).getString(KEY_COLOR_OS, "auto");
        return ("14000".equals(v) || "15000".equals(v) || "16000".equals(v) || "17000".equals(v)) ? v : "auto";
    }

    static void setColorOsTarget(Context ctx, String val) {
        String safe = ("14000".equals(val) || "15000".equals(val) || "16000".equals(val) || "17000".equals(val)) ? val : "auto";
        ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_COLOR_OS, safe).apply();
    }

    static boolean isOplusDevice() {
        String brand = (android.os.Build.BRAND == null ? "" : android.os.Build.BRAND).toLowerCase(Locale.ROOT);
        String maker = (android.os.Build.MANUFACTURER == null ? "" : android.os.Build.MANUFACTURER).toLowerCase(Locale.ROOT);
        if (brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") || brand.contains("oplus")
                || maker.contains("oppo") || maker.contains("oneplus") || maker.contains("realme") || maker.contains("oplus")) {
            return true;
        }
        return !readSystemProperty("ro.oplus.theme.version").isEmpty()
                || !readSystemProperty("ro.build.version.oplusrom").isEmpty()
                || !readSystemProperty("ro.build.version.opporom").isEmpty();
    }

    static boolean detectedVivoLegacy1x1ClockHands() {
        return ThemeArchive.detectVivoLegacy1x1ClockHands(
                readSystemProperty("ro.vivo.os.build.display.id"),
                readSystemProperty("ro.vivo.os.version"),
                isVivoDevice(),
                android.os.Build.VERSION.SDK_INT);
    }

    static String detectedVivoOsLabel() {
        return detectedVivoLegacy1x1ClockHands() ? "OriginOS 4–6" : "OriginOS 7+";
    }

    static int detectedMiuiUiVersion() {
        return ThemeArchive.detectMiuiUiVersion(
                readSystemProperty("ro.mi.os.version.name"),
                readSystemProperty("ro.mi.os.version.code"),
                readSystemProperty("ro.miui.ui.version.name"),
                readSystemProperty("ro.miui.ui.version.code"),
                android.os.Build.VERSION.SDK_INT);
    }

    static String detectedMiuiOsLabel() {
        int ui = detectedMiuiUiVersion();
        if (ui < 15) return "MIUI 12–14";
        return ui >= 17 ? "澎湃 3" : "澎湃 1–2";
    }

    static String readColorOsEditorVersion() {
        return ThemeArchive.detectColorOsEditorVersion(
                readSystemProperty("ro.oplus.theme.version"),
                readSystemProperty("ro.build.version.oplusrom"),
                readSystemProperty("ro.build.version.opporom"),
                isOplusDevice(),
                android.os.Build.VERSION.SDK_INT);
    }

    static String detectedColorOsLabel() {
        String ver = readColorOsEditorVersion();
        if ("14000".equals(ver)) return "ColorOS 14";
        if ("15000".equals(ver)) return "ColorOS 15";
        if ("16000".equals(ver)) return "ColorOS 16";
        if ("17000".equals(ver)) return "ColorOS 17";
        if (ver.length() >= 5) return "ColorOS " + ver.substring(0, 2);
        return "ColorOS " + ver;
    }

    static boolean isXiaomiDevice() {
        String brand = (android.os.Build.BRAND == null ? "" : android.os.Build.BRAND).toLowerCase(Locale.ROOT);
        String maker = (android.os.Build.MANUFACTURER == null ? "" : android.os.Build.MANUFACTURER).toLowerCase(Locale.ROOT);
        if (brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") || brand.contains("blackshark")
                || maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poco") || maker.contains("blackshark")) {
            return true;
        }
        return !readSystemProperty("ro.mi.os.version.name").isEmpty()
                || !readSystemProperty("ro.miui.ui.version.name").isEmpty()
                || !readSystemProperty("ro.miui.ui.version.code").isEmpty();
    }

    static boolean isLegacyMiuiDevice() {
        return detectedMiuiUiVersion() < 15;
    }

    static String xiaomiProfileHint() {
        if (!isXiaomiDevice()) return null;
        int ui = detectedMiuiUiVersion();
        if (ui < 15) return "已自动适配经典 MIUI";
        return ui >= 17 ? "已自动适配澎湃 OS 3" : "已自动适配澎湃 OS 1–2";
    }

    private static boolean isVivoDevice() {
        String brand=(android.os.Build.BRAND==null?"":android.os.Build.BRAND).toLowerCase(Locale.ROOT);
        String maker=(android.os.Build.MANUFACTURER==null?"":android.os.Build.MANUFACTURER).toLowerCase(Locale.ROOT);
        return brand.contains("vivo") || brand.contains("iqoo") || maker.contains("vivo") || maker.contains("iqoo");
    }

    static String save(Context app,Uri uri,ThemeArchive.Format format,boolean deviceOnly,
                       boolean originals,Map<String,String> choices,IconTone.Profile tone,
                       Consumer<String> progress,AtomicBoolean cancelled) throws Exception {
        return save(app,uri,format,deviceOnly,originals,Collections.emptyMap(),choices,tone,progress,cancelled);
    }

    static String save(Context app,Uri uri,ThemeArchive.Format format,boolean deviceOnly,
                       boolean originals,Map<String,String> seriesOverrides,Map<String,String> choices,
                       IconTone.Profile tone,Consumer<String> progress,AtomicBoolean cancelled) throws Exception {
        return save(app,uri,format,deviceOnly,originals,seriesOverrides,choices,tone,false,progress,cancelled);
    }

    static String save(Context app,Uri uri,ThemeArchive.Format format,boolean deviceOnly,
                       boolean originals,Map<String,String> seriesOverrides,Map<String,String> choices,
                       IconTone.Profile tone,boolean includeDynamicIcons,
                       Consumer<String> progress,AtomicBoolean cancelled) throws Exception {
        return save(app,uri,format,deviceOnly,originals,seriesOverrides,choices,tone,includeDynamicIcons,false,progress,cancelled);
    }

    static String save(Context app,Uri uri,ThemeArchive.Format format,boolean deviceOnly,
                       boolean originals,Map<String,String> seriesOverrides,Map<String,String> choices,
                       IconTone.Profile tone,boolean includeDynamicIcons,boolean fullTheme,
                       Consumer<String> progress,AtomicBoolean cancelled) throws Exception {
        return save(app,uri,format,deviceOnly,originals,seriesOverrides,choices,tone,
                includeDynamicIcons,fullTheme,UnadaptedIconMask.Mode.OFF,progress,cancelled);
    }

    static String save(Context app,Uri uri,ThemeArchive.Format format,boolean deviceOnly,
                       boolean originals,Map<String,String> seriesOverrides,Map<String,String> choices,
                       IconTone.Profile tone,boolean includeDynamicIcons,boolean fullTheme,
                       UnadaptedIconMask.Mode maskMode,
                       Consumer<String> progress,AtomicBoolean cancelled) throws Exception {
        if(format==ThemeArchive.Format.MAGISK && isVivoDevice()) format=ThemeArchive.Format.MAGISK_VIVO;
        UnadaptedIconMask.Mode effMask=maskMode==null?UnadaptedIconMask.Mode.OFF:maskMode;
        boolean useOriginals=Product.SMARTISAN && originals;
        Map<String,String> safeChoices=new LinkedHashMap<>();
        if(choices!=null) {
            for(Map.Entry<String,String> e:choices.entrySet()) {
                if(e.getValue()!=null && (Product.SMARTISAN || !e.getValue().startsWith("s/")))
                    safeChoices.put(e.getKey(),e.getValue());
            }
        }
        choices=safeChoices;
        PackMapping.Labels labels=CustomUiApps.launchers(app,true);
        CustomUiApps.supplementChoices(app,labels,choices.keySet());
        Set<String> visible=labels.entries.keySet();
        if(deviceOnly) choices.keySet().retainAll(visible);
        Set<String> conflicts=new TreeSet<>();
        CustomPack.cleanupTempFiles(app.getCacheDir());
        File tmpDir=CustomPack.tempDir(app.getCacheDir());
        boolean saved=false;
        ThemeExport export=null;
        try(ZipFile source=new ZipFile(app.getApplicationInfo().sourceDir)) {
            export=new ThemeExport(app,labels,source,tone,effMask,progress,format,cancelled,tmpDir);
            PackMapping rules=export.catalog.prepare(source,useOriginals,seriesOverrides,choices,visible,LocalIcons.directory(app),export.local);
            Set<String> rawInstalledPackages=null;
            if(deviceOnly) {
                rawInstalledPackages=new HashSet<>();
                for(String flat:visible) rawInstalledPackages.add(entryPackage(flat));
                try {
                    for(android.content.pm.PackageInfo pi:app.getPackageManager().getInstalledPackages(0)) {
                        if(pi.packageName!=null && !pi.packageName.isEmpty()) rawInstalledPackages.add(pi.packageName);
                    }
                } catch(Throwable ignored) {
                    // Keep visible launcher packages if querying all installed packages is restricted.
                }
            }
            Map<String,String> resolved=rules.themeEntries(
                    deviceOnly?visible:null,
                    deviceOnly?rawInstalledPackages:null,
                    format.supportsActivityNames(),
                    conflicts);
            Set<String> installedPackages=deviceOnly
                    ? ThemeVendorRules.expandInstalledPackages(rawInstalledPackages)
                    : null;
            LinkedHashMap<String,String> supplemented=ThemeArchive.supplementSystemSlots(
                    format,resolved,export.catalog::availableDrawable,installedPackages);
            LinkedHashMap<String,String> expanded=ThemeArchive.expandAliases(format,supplemented);
            if(deviceOnly && !visible.isEmpty() && format.vivo()) {
                expanded=ThemeVendorRules.deduplicateDeviceEntries(format,expanded,visible,installedPackages);
            }
            LinkedHashMap<String,String> icons=prioritize(expanded,choices,visible,rules.packageKeys(),format);
            conflicts.removeIf(icons::containsKey);
            int unadaptedCount=0;
            if(effMask.includesLocal()) {
                String selfPkg=app.getPackageName();
                String customPkg=CustomPack.packageName(app);
                int idx=0;
                for(String flat:visible) {
                    String pkg=entryPackage(flat);
                    String cls=entryClass(flat);
                    if(pkg.isEmpty() || selfPkg.equals(pkg) || customPkg.equals(pkg)) continue;
                    boolean hasPkg=icons.containsKey(pkg);
                    boolean hasCls=!cls.isEmpty() && icons.containsKey(cls);
                    if(hasPkg || hasCls) continue;
                    String synthKey="u_mask/"+(idx++);
                    android.content.ComponentName cn=cls.isEmpty()
                            ? new android.content.ComponentName(pkg,pkg)
                            : new android.content.ComponentName(pkg,cls);
                    export.unadaptedComponents.put(synthKey,cn);
                    if(!hasPkg) icons.put(pkg,synthKey);
                    if(format.supportsActivityNames() && !cls.isEmpty() && !icons.containsKey(cls)) {
                        icons.put(cls,synthKey);
                    }
                    unadaptedCount++;
                }
            }
            if(icons.isEmpty()) throw new IOException("没有可导出的图标，请手选图标或切换到完整图库");
            export.resolveDynamicSelectionKeys(icons, choices, useOriginals, seriesOverrides);
            export.total=Math.min(icons.size(),format.maxIcons());
            Map<String,Integer> freq=new HashMap<>();
            for(String key:icons.values()) freq.merge(key,1,Integer::sum);
            for(Map.Entry<String,Integer> e:freq.entrySet()) if(e.getValue()>1) export.sharedKeys.add(e.getKey());
            LinkedHashSet<String> sampleSet=new LinkedHashSet<>();
            for(String entry:choices.keySet()) {
                String cls=entryClass(entry);
                String key=!cls.isEmpty()?icons.get(cls):null;
                if(key==null) key=icons.get(entryPackage(entry));
                if(key!=null && !key.startsWith("u_mask/")) sampleSet.add(key);
                if(sampleSet.size()==64) break;
            }
            for(String key:icons.values()) {
                if(sampleSet.size()==64) break;
                if(!key.startsWith("u_mask/")) sampleSet.add(key);
            }
            if(sampleSet.isEmpty()) {
                for(String key:icons.values()) {
                    if(sampleSet.size()==64) break;
                    sampleSet.add(key);
                }
            }
            export.sample.addAll(sampleSet);
            String version=app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName;
            boolean customized=!choices.isEmpty() || useOriginals
                    || (seriesOverrides!=null && !seriesOverrides.isEmpty())
                    || (tone!=null && tone.hasAny());
            String title=customized?(Product.CUSTOM+" "+version):(Product.NAME+" "+version);
            String asciiTitle=asciiProduct(Product.PREFIX)+" "+version+(customized?" Custom":"");
            ThemeArchive.Result stats;
            String colorTarget = getColorOsTarget(app);
            String editorVersion = format == ThemeArchive.Format.COLOR
                    ? ("auto".equals(colorTarget) ? readColorOsEditorVersion() : colorTarget)
                    : ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION;
            String miuiTarget = getMiuiOsTarget(app);
            int miuiUiVersion = "14".equals(miuiTarget) ? 14
                    : "15".equals(miuiTarget) ? 15
                    : "17".equals(miuiTarget) ? 17
                    : detectedMiuiUiVersion();
            boolean legacyMiui = (format == ThemeArchive.Format.MTZ || format == ThemeArchive.Format.MAGISK)
                    && miuiUiVersion < 15;
            String vivoTarget = getVivoOsTarget(app);
            boolean vivoLegacy1x1ClockHands = "legacy".equals(vivoTarget) ? true
                    : "os7".equals(vivoTarget) ? false
                    : detectedVivoLegacy1x1ClockHands();
            progress.accept("正在生成 "+format.suffix.toUpperCase(Locale.ROOT));
            try(OutputStream rawOut=app.getContentResolver().openOutputStream(uri,"wt")) {
                if(rawOut==null) throw new IOException("无法写入，请重新选择保存位置");
                try(OutputStream buffered=new BufferedOutputStream(rawOut,131072)) {
                    stats=ThemeArchive.write(buffered,format,title,asciiTitle,"Brhiza",version,
                            editorVersion,icons,export,tmpDir,
                            ()->cancelled!=null && cancelled.get(),includeDynamicIcons,fullTheme,false,legacyMiui,
                            vivoLegacy1x1ClockHands,miuiUiVersion);
                }
            }
            checkCancel(cancelled);
            saved=true;
            String sizeText=String.format(Locale.ROOT,"%.1f MiB",stats.bytes/(1024.0*1024.0));
            StringBuilder result=new StringBuilder("已写入 "+stats.written+" 个图标（"+sizeText+"）· ."+format.suffix);
            if(format == ThemeArchive.Format.MTZ || format == ThemeArchive.Format.MAGISK) {
                String profileHint = "auto".equals(miuiTarget)
                        ? xiaomiProfileHint()
                        : (miuiUiVersion < 15 ? "已按手动选择适配 MIUI 12–14"
                                : miuiUiVersion >= 17 ? "已按手动选择适配澎湃 OS 3" : "已按手动选择适配澎湃 OS 1–2");
                if(profileHint != null) {
                    result.append(" · ").append(profileHint);
                }
            }
            if(stats.fullThemeModules>0) {
                result.append("（含 ").append(stats.fullThemeModules).append(" 组完整主题模块）");
            }
            if(stats.dynamicWritten>0) {
                result.append("（含 ").append(stats.dynamicWritten).append(" 组动态图标）");
            }
            if(unadaptedCount>0) {
                result.append("（含 ").append(unadaptedCount).append(" 枚未适配精修）");
            }
            if(effMask.includesStatic() && format!=ThemeArchive.Format.ZIP) {
                result.append(" · 已启用桌面遮罩");
            }
            if(stats.limitSkipped>0) {
                result.append("\n已按厂商单包上限优先打包本机应用，省略了 ").append(stats.limitSkipped).append(" 枚未安装图标。");
            }
            if(stats.caseSkipped>0) {
                result.append("\n跳过 ").append(stats.caseSkipped).append(" 个大小写重名项以防导入器拒收。");
            }
            if(!conflicts.isEmpty()) {
                result.append("\n跳过 ").append(conflicts.size()).append(" 个多图包名。可为同包入口统一选图后重试。\n");
                int i=0;
                for(String pkg:conflicts) {
                    if(i++==4) { result.append("…"); break; }
                    result.append(pkg).append('\n');
                }
            }
            return result.append('\n').append(importGuide(format,stats.fullThemeModules>0)).toString();
        } finally {
            if(export!=null) export.close();
            if(!saved) CustomPack.deleteQuietly(app,uri);
        }
    }

    private byte[] readRawIconBytes(String openKey,File file) throws IOException {
        if(file!=null) {
            return java.nio.file.Files.readAllBytes(file.toPath());
        }
        synchronized(source) {
            try(InputStream in=catalog.image(source,openKey)) {
                ByteArrayOutputStream raw=new ByteArrayOutputStream(16384);
                byte[] buf=new byte[16384];
                int n;
                while((n=in.read(buf))!=-1) raw.write(buf,0,n);
                return raw.toByteArray();
            }
        }
    }

    private static int[] measureOpaqueBounds(Bitmap raw) {
        int w = raw.getWidth(), h = raw.getHeight();
        if (w <= 0 || h <= 0) return null;
        int[] px = new int[w * h];
        raw.getPixels(px, 0, w, 0, 0, w, h);
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if (((px[row + x] >>> 24) & 0xFF) > 12) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return null;
        return new int[]{minX, minY, maxX + 1, maxY + 1};
    }

    private static int[] measureOpaqueBbox(Bitmap raw) {
        int[] bounds = measureOpaqueBounds(raw);
        if (bounds == null) return null;
        return new int[]{Math.max(1, bounds[2] - bounds[0]), Math.max(1, bounds[3] - bounds[1])};
    }

    private static float clampScaledSide(int targetSize, float baseSide, float fill, float userScale) {
        if (userScale <= 1.0f) return Math.max(1f, baseSide * userScale);
        float desired = baseSide * userScale;
        float canvasSafe = Math.max(1f, targetSize - 4f);
        float maxNoClip = canvasSafe / Math.max(0.1f, fill);
        return Math.min(desired, Math.max(baseSide, maxNoClip));
    }

    private int computeStaticDrawSide(File file, Bitmap raw, int targetSize) {
        int drawSide = ThemeVendorRules.packDrawSide(format, file == null ? Product.STYLE : null);
        int safeBox = targetSize - 2 * inset;
        if (drawSide <= safeBox) return drawSide;
        int[] bounds = measureOpaqueBounds(raw);
        if (bounds == null) return safeBox;
        float cx = raw.getWidth() / 2f, cy = raw.getHeight() / 2f;
        float spanX = Math.max(1f, 2f * Math.max(cx - bounds[0], bounds[2] - cx));
        float spanY = Math.max(1f, 2f * Math.max(cy - bounds[1], bounds[3] - cy));
        int pad = inset == 0 ? 2 : 0;
        int maxNoClip = (int) ((safeBox - 2 * pad) * Math.min((float) raw.getWidth() / spanX, (float) raw.getHeight() / spanY));
        return Math.min(drawSide, Math.max(safeBox, maxNoClip));
    }

    private float computeScaledDrawSide(File file, Bitmap raw, int targetSize, float userScale) {
        float baseSide = computeStaticDrawSide(file, raw, targetSize);
        if (userScale <= 1.0f) return Math.max(1f, baseSide * userScale);
        int[] bbox = measureOpaqueBbox(raw);
        float fill = bbox == null ? 1.0f : Math.max((float) bbox[0] / raw.getWidth(), (float) bbox[1] / raw.getHeight());
        return clampScaledSide(targetSize, baseSide, fill, userScale);
    }

    private float measureDynamicFill(Bitmap raw, String relPath) {
        boolean isClockHand = relPath != null && (relPath.equals("dynamic/clock_hour.png")
                || relPath.equals("dynamic/clock_minute.png")
                || relPath.equals("dynamic/clock_second.png"));
        if (isClockHand) {
            float dialFill = cachedClockDialFill;
            if (dialFill > 0f) return dialFill;
            try {
                byte[] dialBytes = readAssetBytes("assets/dynamic/clock_dial.png");
                if (dialBytes != null) {
                    Bitmap dial = BitmapFactory.decodeByteArray(dialBytes, 0, dialBytes.length);
                    if (dial != null) {
                        try {
                            int[] bb = measureOpaqueBbox(dial);
                            dialFill = bb == null ? 1f : Math.max((float) bb[0] / dial.getWidth(), (float) bb[1] / dial.getHeight());
                        } finally {
                            dial.recycle();
                        }
                        cachedClockDialFill = dialFill;
                        return dialFill;
                    }
                }
            } catch (IOException ignored) {
            }
            return 1f;
        }
        if (raw == null) return 1f;
        int[] bb = measureOpaqueBbox(raw);
        float fill = bb == null ? 1f : Math.max((float) bb[0] / raw.getWidth(), (float) bb[1] / raw.getHeight());
        if ("dynamic/clock_dial.png".equals(relPath)) cachedClockDialFill = fill;
        return fill;
    }

    private RectF plateRect(Rect area, boolean applyFormatScale) {
        if (!applyFormatScale) return new RectF(area);
        int pi = ThemeVendorRules.plateInset(format);
        return new RectF(pi, pi, size - pi, size - pi);
    }

    private RectF scaledDynamicDst(Bitmap raw, String relPath, int targetSize, int targetInset, IconTone active) {
        float baseSide = targetSize - 2f * targetInset;
        if (active == null || active.scale == IconTone.DEFAULT_SCALE) {
            return new RectF(targetInset, targetInset, targetSize - targetInset, targetSize - targetInset);
        }
        float f = active.scaleFactor();
        float desiredSide = f <= 1f ? Math.max(1f, baseSide * f)
                : clampScaledSide(targetSize, baseSide, measureDynamicFill(raw, relPath), f);
        float c = targetSize / 2f;
        float half = desiredSide / 2f;
        return new RectF(c - half, c - half, c + half, c + half);
    }

    private void draw(Canvas canvas,String key,Rect area,Paint localPaint,boolean applyFormatScale) throws IOException {
        if(key!=null && key.startsWith("u_mask/")) {
            android.content.ComponentName cn=unadaptedComponents.get(key);
            if(cn==null || appContext==null) return;
            int targetSize=applyFormatScale?size:Math.max(area.width(),area.height());
            int targetInset=applyFormatScale?inset:0;
            Bitmap rawApp=UnadaptedIconMask.loadAppIconBitmap(appContext.getPackageManager(),cn,288);
            if(rawApp==null) return;
            Bitmap styled=null;
            try {
                styled=UnadaptedIconMask.stylizeAppIcon(
                        appContext,rawApp,targetSize,targetInset,Product.STYLE,
                        resolveGlobalStyleBackdrop(),resolveGlobalStyleTone(),themeAccentColor());
                if(styled!=null) {
                    localPaint.setColorFilter(null);
                    canvas.save();
                    canvas.clipRect(area);
                    canvas.drawBitmap(styled,null,new RectF(area),localPaint);
                    canvas.restore();
                }
            } finally {
                if(styled!=null && styled!=rawApp && !styled.isRecycled()) styled.recycle();
                if(!rawApp.isRecycled()) rawApp.recycle();
            }
            return;
        }
        File file=local.get(key);
        RegionSeries.Spec regionSpec=file==null?RegionSeries.parseSynthetic(key):null;
        String openKey=regionSpec!=null?regionSpec.baseDrawableId:key;
        byte[] rawBytes=readRawIconBytes(openKey,file);
        Bitmap raw=BitmapFactory.decodeByteArray(rawBytes,0,rawBytes.length);
        if(raw==null) throw new IOException("图标文件损坏，请重新选图");
        Bitmap composed=null;
        Bitmap badged=null;
        try {
            String selKey=catalog.selectionKey(key);
            IconTone active=tone==null?null:tone.resolve(selKey);
            IconBackdrop bg=tone==null?null:tone.resolveBackdrop(selKey);
            if(regionSpec!=null) {
                // Composite backdrop/tone on the clean base icon first, then overlay the region badge last.
                if(bg!=null && bg.hasPlate()) {
                    RectF plateArea=plateRect(area,applyFormatScale);
                    composed=IconTone.applyBitmap(raw,active,bg,Math.max(Math.round(plateArea.width()),Math.round(plateArea.height())));
                    badged=RegionBadge.apply(composed,regionSpec.badge);
                    localPaint.setColorFilter(null);
                    canvas.save();
                    canvas.clipRect(area);
                    canvas.drawBitmap(badged,null,plateArea,localPaint);
                    canvas.restore();
                } else {
                    int baseSize=applyFormatScale?size:Math.max(area.width(),area.height());
                    float userScale=active==null?1f:active.scaleFactor();
                    IconTone activeNoScale=active==null?null:active.withoutScale();
                    IconBackdrop overlayOnly=(bg!=null && bg.hasOverlay())?bg:null;
                    Bitmap unbadged=IconTone.applyBitmap(raw,activeNoScale,overlayOnly,baseSize);
                    Bitmap canvasBmp=null;
                    try {
                        float scaledSide=applyFormatScale
                                ? computeScaledDrawSide(file,raw,size,userScale)
                                : Math.min((float)area.width(),(float)area.height())*userScale;
                        canvasBmp=Bitmap.createBitmap(baseSize,baseSize,Bitmap.Config.ARGB_8888);
                        Canvas tmpCanvas=new Canvas(canvasBmp);
                        float scale=scaledSide/Math.max(unbadged.getWidth(),unbadged.getHeight());
                        float x=unbadged.getWidth()*scale/2f, y=unbadged.getHeight()*scale/2f;
                        tmpCanvas.drawBitmap(unbadged,null,new RectF(baseSize/2f-x,baseSize/2f-y,
                                baseSize/2f+x,baseSize/2f+y),localPaint);
                        composed=canvasBmp;
                        canvasBmp=null;
                        badged=RegionBadge.apply(composed,regionSpec.badge);
                        localPaint.setColorFilter(null);
                        canvas.save();
                        canvas.clipRect(area);
                        canvas.drawBitmap(badged,null,new RectF(area),localPaint);
                        canvas.restore();
                    } finally {
                        if(canvasBmp!=null && !canvasBmp.isRecycled()) canvasBmp.recycle();
                        if(unbadged!=null && unbadged!=raw && unbadged!=composed && !unbadged.isRecycled()) unbadged.recycle();
                    }
                }
            } else if(bg!=null && bg.hasPlate()) {
                RectF plateArea=plateRect(area,applyFormatScale);
                canvas.save();
                canvas.clipRect(area);
                IconBackdrop.drawForegroundOnBackdrop(canvas,plateArea,raw,active,bg,localPaint);
                canvas.restore();
            } else if((bg!=null && bg.hasOverlay()) || (active!=null && (active.hasPixelEffect() || active.hasPreGrade()))) {
                RectF fgArea;
                IconTone fgTone=active;
                if(applyFormatScale) {
                    float userScale=active==null?1f:active.scaleFactor();
                    float half=computeScaledDrawSide(file,raw,size,userScale)/2f;
                    fgArea=new RectF(area.centerX()-half,area.centerY()-half,
                            area.centerX()+half,area.centerY()+half);
                    fgTone=active==null?null:active.withoutScale();
                } else {
                    fgArea=new RectF(area);
                }
                canvas.save();
                canvas.clipRect(area);
                IconBackdrop.drawForegroundOnBackdrop(canvas,fgArea,raw,fgTone,(bg!=null && bg.hasOverlay())?bg:null,localPaint);
                canvas.restore();
            } else {
                localPaint.setColorFilter(active==null?null:active.filter);
                float userScale=active==null?1f:active.scaleFactor();
                float drawSide=applyFormatScale
                        ? computeScaledDrawSide(file,raw,size,userScale)
                        : Math.min((float)area.width(),(float)area.height())*userScale;
                float scale=drawSide/Math.max(raw.getWidth(),raw.getHeight());
                float x=raw.getWidth()*scale/2f, y=raw.getHeight()*scale/2f;
                canvas.save();
                canvas.clipRect(area);
                canvas.drawBitmap(raw,null,new RectF(area.centerX()-x,area.centerY()-y,
                        area.centerX()+x,area.centerY()+y),localPaint);
                canvas.restore();
            }
        } finally {
            if(badged!=null && badged!=composed) badged.recycle();
            if(composed!=null && composed!=raw) composed.recycle();
            raw.recycle();
        }
    }

    private Bitmap renderPreviewBitmap(String key) throws IOException {
        Bitmap cached=previewBitmaps.get(key);
        if(cached!=null && !cached.isRecycled()) return cached;
        final int previewEdge=288;
        Bitmap bmp=Bitmap.createBitmap(previewEdge,previewEdge,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bmp);
        Paint p=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        try {
            draw(c,key,new Rect(0,0,previewEdge,previewEdge),p,false);
        } catch(IOException | RuntimeException e) {
            bmp.recycle();
            throw e;
        }
        previewBitmaps.put(key,bmp);
        return bmp;
    }

    @Override public void prepareBatch(List<String> keys) throws IOException {
        checkCancel(cancelled);
        clearPreviewCache();
        batchCache.clear();
        if(keys==null || keys.isEmpty()) return;
        LinkedHashSet<String> unique=new LinkedHashSet<>();
        for(String key:keys) {
            if(!encodedCache.containsKey(key)) unique.add(key);
        }
        if(unique.size()<=1) return;
        Map<String,Future<byte[]>> futures=new LinkedHashMap<>(unique.size());
        for(String key:unique) {
            futures.put(key,renderPool.submit(()->{
                checkCancel(cancelled);
                WorkerScratch ws=workerScratch.get();
                ws.bitmap.eraseColor(Color.TRANSPARENT);
                draw(ws.canvas,key,fullCanvas,ws.paint,true);
                ByteArrayOutputStream buf=new ByteArrayOutputStream(32768);
                if(!ws.bitmap.compress(Bitmap.CompressFormat.PNG,100,buf))
                    throw new IOException("图标写入失败，请检查存储空间");
                return buf.toByteArray();
            }));
        }
        try {
            for(Map.Entry<String,Future<byte[]>> e:futures.entrySet()) {
                checkCancel(cancelled);
                batchCache.put(e.getKey(),e.getValue().get());
            }
        } catch(java.util.concurrent.ExecutionException e) {
            for(Future<byte[]> f:futures.values()) f.cancel(true);
            Throwable cause=e.getCause();
            if(cause instanceof IOException) throw (IOException)cause;
            throw new IOException(cause!=null && cause.getMessage()!=null?cause.getMessage():"图标渲染失败",cause);
        } catch(InterruptedException e) {
            for(Future<byte[]> f:futures.values()) f.cancel(true);
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("已取消导出");
        }
    }

    @Override public void icon(String key,OutputStream out) throws IOException {
        checkCancel(cancelled);
        if(count%40==0) progress.accept("打包 "+count+" / "+total);
        byte[] cached=encodedCache.get(key);
        if(cached!=null) {
            out.write(cached);
            count++;
            return;
        }
        byte[] prepared=batchCache.remove(key);
        if(prepared!=null) {
            if(sharedKeys.contains(key) && cachedBytes+prepared.length<=PNG_CACHE_LIMIT) {
                encodedCache.put(key,prepared);
                cachedBytes+=prepared.length;
            }
            out.write(prepared);
            count++;
            return;
        }
        reusable.eraseColor(Color.TRANSPARENT);
        draw(reusableCanvas,key,fullCanvas,paint,true);
        if(sharedKeys.contains(key) && cachedBytes<PNG_CACHE_LIMIT) {
            ByteArrayOutputStream buf=new ByteArrayOutputStream(32768);
            if(!reusable.compress(Bitmap.CompressFormat.PNG,100,buf)) throw new IOException("图标写入失败，请检查存储空间");
            byte[] png=buf.toByteArray();
            if(cachedBytes+png.length<=PNG_CACHE_LIMIT) {
                encodedCache.put(key,png);
                cachedBytes+=png.length;
            }
            out.write(png);
        } else {
            if(!reusable.compress(Bitmap.CompressFormat.PNG,100,out)) throw new IOException("图标写入失败，请检查存储空间");
        }
        count++;
    }

    @Override public void preview(int offset,int cols,int rows,int w,int h,boolean png,OutputStream out) throws IOException {
        checkCancel(cancelled);
        Bitmap page=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas=new Canvas(page);
            boolean darkHero = tone != null && IconBackdrop.needsDarkPreview(tone.backdrop, tone.global);
            if (offset == 0 && darkHero) {
                Paint heroPaint = new Paint(Paint.DITHER_FLAG);
                heroPaint.setShader(new LinearGradient(0, 0, w, h,
                        new int[]{0xff0e2356, 0xff144c72, 0xff156e7f, 0xff0e224f},
                        null, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, heroPaint);
            } else {
                canvas.drawColor(offset == 0 ? 0xfffaf5ee : 0xff2c3039);
            }
            int cell=Math.min(w/cols,h/rows), half=cell*36/100, clipHalf=cell/2;
            Paint drawPaint=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            for(int i=0;i<cols*rows;i++) {
                int x=(2*(i%cols)+1)*w/(2*cols), y=(2*(i/cols)+1)*h/(2*rows);
                canvas.save();
                canvas.clipRect(x-clipHalf,y-clipHalf,x+clipHalf,y+clipHalf);
                Bitmap bmp=renderPreviewBitmap(sample.get((offset+i)%sample.size()));
                canvas.drawBitmap(bmp,null,new Rect(x-half,y-half,x+half,y+half),drawPaint);
                canvas.restore();
            }
            if(!page.compress(png?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,png?100:90,out))
                throw new IOException("预览图写入失败");
        } finally { page.recycle(); }
    }

    @Override public byte[] renderUnadaptedMaskAsset(String slot, int targetSize) throws IOException {
        if(!maskMode.includesStatic() || slot==null || targetSize<=0) return null;
        String cacheKey=slot+"@"+targetSize;
        synchronized(staticMaskCache) {
            if(staticMaskCache.containsKey(cacheKey)) return staticMaskCache.get(cacheKey);
        }
        byte[] rendered=UnadaptedIconMask.renderVendorSlot(
                appContext,slot,targetSize,Product.STYLE,resolveGlobalStyleBackdrop(),resolveGlobalStyleTone(),themeAccentColor());
        synchronized(staticMaskCache) {
            staticMaskCache.put(cacheKey,rendered);
        }
        return rendered;
    }

    @Override public boolean hasDynamicAsset(String relPath) {
        if(relPath==null || relPath.isEmpty()) return false;
        synchronized(source) {
            if(relPath.startsWith("dynamic/")) {
                return source.getEntry("assets/"+relPath)!=null;
            }
            return hasApkDrawable(source,relPath);
        }
    }

    @Override public boolean allowDynamicSlot(String slot) {
        if ("calendar".equals(slot)) return allowDynamicCalendar;
        if ("clock".equals(slot)) return allowDynamicClock;
        if ("weather".equals(slot)) return allowDynamicWeather;
        return true;
    }

    private boolean isSlotCustomized(Map<String,String> choices, String... pkgs) {
        if (choices == null || choices.isEmpty()) return false;
        Set<String> targetSet = new HashSet<>(Arrays.asList(pkgs));
        for (String flat : choices.keySet()) {
            if (flat == null) continue;
            String pkg = entryPackage(flat);
            if (targetSet.contains(pkg)) return true;
        }
        return false;
    }

    private void resolveDynamicSelectionKeys(Map<String,String> icons, Map<String,String> choices,
                                             boolean useOriginals, Map<String,String> seriesOverrides) {
        String[] calPkgs = new String[]{
                "com.bbk.calendar", "com.android.calendar", "com.xiaomi.calendar",
                "com.huawei.calendar", "com.hihonor.calendar", "com.coloros.calendar"
        };
        String[] clkPkgs = new String[]{
                "com.android.BBKClock", "com.android.bbkclock", "com.android.deskclock",
                "com.miui.deskclock", "com.huawei.deskclock", "com.hihonor.deskclock",
                "com.coloros.alarmclock"
        };
        String[] wthPkgs = new String[]{
                "com.vivo.weather", "com.miui.weather2", "com.miui.weather", "com.huawei.android.totemweather",
                "com.hihonor.android.totemweather", "com.coloros.weather2"
        };
        calendarSelKey = pickDynamicSelKey(icons, calPkgs);
        clockSelKey = pickDynamicSelKey(icons, clkPkgs);
        weatherSelKey = pickDynamicSelKey(icons, wthPkgs);
        allowDynamicCalendar = !isSlotCustomized(choices, calPkgs);
        allowDynamicClock = !isSlotCustomized(choices, clkPkgs);
        allowDynamicWeather = !isSlotCustomized(choices, wthPkgs);
    }

    private String pickDynamicSelKey(Map<String,String> icons, String... pkgs) {
        String first = null;
        for (String pkg : pkgs) {
            String drawableId = icons.get(pkg);
            if (drawableId == null) continue;
            String sel = catalog.selectionKey(drawableId);
            if (sel == null) continue;
            if (tone != null && tone.hasOverride(sel)) return sel;
            if (first == null) first = sel;
        }
        return first;
    }

    private IconTone resolveDynamicTone(DynamicIconStyle.Role role) {
        if (tone == null) return null;
        String key = DynamicIconStyle.kindKey(role, calendarSelKey, clockSelKey, weatherSelKey);
        return key == null ? null : tone.resolve(key);
    }

    private IconBackdrop resolveDynamicBackdrop(DynamicIconStyle.Role role) {
        if (tone == null) return null;
        String key = DynamicIconStyle.kindKey(role, calendarSelKey, clockSelKey, weatherSelKey);
        return key == null ? null : tone.resolveBackdrop(key);
    }

    private IconBackdrop resolveGlobalStyleBackdrop() {
        if (tone == null || !Product.BACKDROP || tone.backdrop == null || !tone.backdrop.hasPlate()) return null;
        return tone.backdrop;
    }

    private IconTone resolveGlobalStyleTone() {
        if (tone == null || tone.global == null || tone.global.isDefault()) return null;
        return tone.global;
    }

    private int themeAccentColor() {
        try {
            if (fullThemeMeta == null) fullThemeMeta = ThemeArchive.FullThemeMeta.parse(readFullThemeMeta());
            return fullThemeMeta == null ? 0 : parseColorInt(fullThemeMeta.accent, 0);
        } catch (IOException ignored) {
            return 0;
        }
    }

    private Bitmap getCachedDynamicBase(boolean clock) throws IOException {
        if (clock) {
            if (cachedClockDialRaw != null && !cachedClockDialRaw.isRecycled()) return cachedClockDialRaw;
            String path = hasDynamicAsset("dynamic/clock_bg.png") ? "assets/dynamic/clock_bg.png" : "assets/dynamic/clock_dial.png";
            byte[] bytes = readAssetBytes(path);
            if (bytes == null) return null;
            cachedClockDialRaw = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            return cachedClockDialRaw;
        }
        if (cachedCalendarBgRaw != null && !cachedCalendarBgRaw.isRecycled()) return cachedCalendarBgRaw;
        byte[] bytes = readAssetBytes("assets/dynamic/calendar_bg.png");
        if (bytes == null) return null;
        cachedCalendarBgRaw = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        return cachedCalendarBgRaw;
    }

    @Override public byte[] readDynamicMeta() throws IOException {
        byte[] rawBytes;
        synchronized(source) {
            java.util.zip.ZipEntry entry=source.getEntry("assets/dynamic/meta.json");
            if(entry==null) return null;
            try(InputStream in=source.getInputStream(entry)) {
                ByteArrayOutputStream raw=new ByteArrayOutputStream(1024);
                byte[] buf=new byte[1024];
                int n;
                while((n=in.read(buf))!=-1) raw.write(buf,0,n);
                rawBytes=raw.toByteArray();
            }
        }
        return DynamicIconStyle.adaptDynamicMetaJson(
                rawBytes,
                resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_CALENDAR),
                resolveDynamicTone(DynamicIconStyle.Role.BASE_CALENDAR),
                resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_WEATHER),
                resolveDynamicTone(DynamicIconStyle.Role.BASE_WEATHER));
    }

    @Override public byte[] readDynamicFont() throws IOException {
        synchronized(source) {
            java.util.zip.ZipEntry entry=source.getEntry("assets/dynamic/digits.ttf");
            if(entry==null) return null;
            try(InputStream in=source.getInputStream(entry)) {
                ByteArrayOutputStream raw=new ByteArrayOutputStream(8192);
                byte[] buf=new byte[4096];
                int n;
                while((n=in.read(buf))!=-1) raw.write(buf,0,n);
                return raw.toByteArray();
            }
        }
    }

    private static int parseColorInt(String argbHex, int fallback) {
        if(argbHex==null || argbHex.isEmpty()) return fallback;
        try { return Color.parseColor(argbHex); } catch(IllegalArgumentException ignored) { return fallback; }
    }

    private Typeface loadDynamicTypeface() throws IOException {
        if(dynamicTypefaceLoaded) return dynamicTypeface;
        dynamicTypefaceLoaded=true;
        byte[] fontBytes=readDynamicFont();
        if(fontBytes==null || fontBytes.length==0) return null;
        dynamicFontFile=tmpDir==null
                ? File.createTempFile("toast-digits-",".ttf")
                : File.createTempFile("toast-digits-",".ttf",tmpDir);
        try(FileOutputStream fos=new FileOutputStream(dynamicFontFile)) {
            fos.write(fontBytes);
        }
        dynamicTypeface=Typeface.createFromFile(dynamicFontFile);
        return dynamicTypeface;
    }

    @Override public boolean renderStyledCalendarDay(int day,int targetSize,int targetInset,OutputStream out) throws IOException {
        checkCancel(cancelled);
        Typeface tf=loadDynamicTypeface();
        if(tf==null) return false;
        if(dynamicMeta==null) dynamicMeta=ThemeArchive.DynamicMeta.parse(readDynamicMeta());
        ThemeArchive.DynamicMeta m=dynamicMeta;
        byte[] bgBytes;
        synchronized(source) {
            java.util.zip.ZipEntry entry=source.getEntry("assets/dynamic/calendar_bg.png");
            if(entry==null) return false;
            try(InputStream in=source.getInputStream(entry)) {
                ByteArrayOutputStream bufOut=new ByteArrayOutputStream(16384);
                byte[] buf=new byte[16384];
                int n;
                while((n=in.read(buf))!=-1) bufOut.write(buf,0,n);
                bgBytes=bufOut.toByteArray();
            }
        }
        Bitmap bg=BitmapFactory.decodeByteArray(bgBytes,0,bgBytes.length);
        if(bg==null) return false;
        Bitmap canvasBmp=Bitmap.createBitmap(targetSize,targetSize,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(canvasBmp);
            IconTone active=resolveDynamicTone(DynamicIconStyle.Role.BASE_CALENDAR);
            IconBackdrop bd=resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_CALENDAR);
            RectF dst=scaledDynamicDst(bg,"dynamic/calendar_bg.png",targetSize,targetInset,active);
            DynamicIconStyle.drawCalendarDayStyled(c,targetSize,targetInset,format,bg,day,tf,m,dst,active,bd,
                    ()->cancelled!=null && cancelled.get());
            return canvasBmp.compress(Bitmap.CompressFormat.PNG,100,out);
        } finally {
            bg.recycle();
            canvasBmp.recycle();
        }
    }

    @Override public boolean renderVivoWeatherSprite(String relPath,int targetSize,int targetInset,OutputStream out) throws IOException {
        checkCancel(cancelled);
        byte[] rawBytes=readAssetBytes("assets/"+relPath);
        if(rawBytes==null) return false;
        Bitmap raw=BitmapFactory.decodeByteArray(rawBytes,0,rawBytes.length);
        if(raw==null) return false;
        Bitmap canvasBmp=Bitmap.createBitmap(targetSize,targetSize,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(canvasBmp);
            Paint imgPaint=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            IconTone active=resolveDynamicTone(DynamicIconStyle.Role.BASE_WEATHER);
            IconBackdrop bd=resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_WEATHER);
            RectF dst=scaledDynamicDst(raw,relPath,targetSize,targetInset,active);
            DynamicIconStyle.drawBaseLayer(c,targetSize,targetInset,format,raw,dst,active,bd,imgPaint,false,
                    ()->cancelled!=null && cancelled.get());
            return canvasBmp.compress(Bitmap.CompressFormat.PNG,100,out);
        } finally {
            raw.recycle();
            canvasBmp.recycle();
        }
    }

    @Override public void dynamicAsset(String relPath,int targetSize,int targetInset,OutputStream out) throws IOException {
        dynamicAsset(relPath,targetSize,targetInset,0,out);
    }

    @Override public void dynamicAsset(String relPath,int targetSize,int targetInset,int rotateDegrees,OutputStream out) throws IOException {
        checkCancel(cancelled);
        Bitmap canvasBmp=Bitmap.createBitmap(targetSize,targetSize,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(canvasBmp);
            if(rotateDegrees!=0) {
                c.rotate(rotateDegrees,targetSize/2f,targetSize/2f);
            }
            Paint p=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            Rect dst=new Rect(targetInset,targetInset,targetSize-targetInset,targetSize-targetInset);
            if(relPath.startsWith("dynamic/")) {
                byte[] rawBytes;
                synchronized(source) {
                    java.util.zip.ZipEntry entry=source.getEntry("assets/"+relPath);
                    if(entry==null) throw new IOException("缺少动态图标素材："+relPath);
                    try(InputStream in=source.getInputStream(entry)) {
                        ByteArrayOutputStream bufOut=new ByteArrayOutputStream(16384);
                        byte[] buf=new byte[16384];
                        int n;
                        while((n=in.read(buf))!=-1) bufOut.write(buf,0,n);
                        rawBytes=bufOut.toByteArray();
                    }
                }
                Bitmap raw=BitmapFactory.decodeByteArray(rawBytes,0,rawBytes.length);
                if(raw==null) throw new IOException("动态图标素材损坏："+relPath);
                try {
                    DynamicIconStyle.Role role=DynamicIconStyle.classifyThemeAsset(
                            relPath,!format.vivo() && hasDynamicAsset("dynamic/clock_bg.png"));
                    IconTone active=resolveDynamicTone(role);
                    IconBackdrop bd=resolveDynamicBackdrop(role);
                    RectF dstF=scaledDynamicDst(raw,relPath,targetSize,targetInset,active);
                    if(role==DynamicIconStyle.Role.OVERLAY_CLOCK
                            || role==DynamicIconStyle.Role.OVERLAY_CALENDAR_DIGIT) {
                        boolean isClock=(role==DynamicIconStyle.Role.OVERLAY_CLOCK);
                        Bitmap refBase=getCachedDynamicBase(isClock);
                        float surfLum=Float.NaN;
                        if(isClock && ((bd!=null && bd.hasPlate()) || (active!=null && (active.hasPixelEffect() || active.hasPreGrade())))) {
                            surfLum=cachedClockSurfaceLum;
                            if(Float.isNaN(surfLum)) {
                                String dialKey=hasDynamicAsset("dynamic/clock_bg.png")?"dynamic/clock_bg.png":"dynamic/clock_dial.png";
                                RectF dialDst=scaledDynamicDst(refBase,dialKey,targetSize,targetInset,active);
                                surfLum=DynamicIconStyle.measureRenderedClockLum(targetSize,targetInset,format,refBase,dialDst,active,bd,
                                        ()->cancelled!=null && cancelled.get());
                                cachedClockSurfaceLum=surfLum;
                            }
                        }
                        DynamicIconStyle.drawOverlayLayer(c,targetSize,targetInset,format,raw,refBase,dstF,active,bd,p,
                                isClock,surfLum,()->cancelled!=null && cancelled.get());
                    } else if(role==DynamicIconStyle.Role.BASE_CLOCK) {
                        DynamicIconStyle.drawBaseLayer(c,targetSize,targetInset,format,raw,dstF,active,bd,p,
                                true,()->cancelled!=null && cancelled.get());
                    } else {
                        DynamicIconStyle.drawBaseLayer(c,targetSize,targetInset,format,raw,dstF,active,bd,p,
                                false,()->cancelled!=null && cancelled.get());
                    }
                } finally {
                    raw.recycle();
                }
            } else {
                byte[] rawBytes;
                synchronized(source) {
                    String webp="res/drawable-nodpi-v4/"+relPath+".webp";
                    String png="res/drawable-nodpi-v4/"+relPath+".png";
                    java.util.zip.ZipEntry entry=source.getEntry(webp);
                    if(entry==null) entry=source.getEntry(png);
                    if(entry==null) throw new IOException("缺少动态日历图标："+relPath);
                    try(InputStream in=source.getInputStream(entry)) {
                        ByteArrayOutputStream bufOut=new ByteArrayOutputStream(16384);
                        byte[] buf=new byte[16384];
                        int n;
                        while((n=in.read(buf))!=-1) bufOut.write(buf,0,n);
                        rawBytes=bufOut.toByteArray();
                    }
                }
                Bitmap raw=BitmapFactory.decodeByteArray(rawBytes,0,rawBytes.length);
                if(raw==null) throw new IOException("动态日历图标损坏："+relPath);
                try {
                    String calKey=calendarSelKey!=null?calendarSelKey:("t/"+relPath);
                    IconTone active=tone==null?null:tone.resolve(calKey);
                    IconBackdrop bg=tone==null?null:tone.resolveBackdrop(calKey);
                    if(bg!=null && bg.hasPlate()) {
                        RectF plateArea=DynamicIconStyle.dynamicPlateRect(format,targetSize,targetInset);
                        IconBackdrop.drawForegroundOnBackdrop(c,plateArea,raw,active,bg,p);
                    } else if((bg!=null && bg.hasOverlay()) || (active!=null && (active.hasPixelEffect() || active.hasPreGrade()))) {
                        RectF fgArea=scaledDynamicDst(raw,relPath,targetSize,targetInset,active);
                        c.save();
                        c.clipRect(0,0,targetSize,targetSize);
                        IconBackdrop.drawForegroundOnBackdrop(c,fgArea,raw,active==null?null:active.withoutScale(),
                                (bg!=null && bg.hasOverlay())?bg:null,p);
                        c.restore();
                    } else {
                        p.setColorFilter(active==null?null:active.filter);
                        float userScale=active==null?1f:active.scaleFactor();
                        float baseSide=dst.width();
                        float scaledSide=userScale<=1f?Math.max(1f,baseSide*userScale)
                                :clampScaledSide(targetSize,baseSide,measureDynamicFill(raw,relPath),userScale);
                        float scale=scaledSide/Math.max(raw.getWidth(),raw.getHeight());
                        float hw=raw.getWidth()*scale/2f, hh=raw.getHeight()*scale/2f;
                        c.save();
                        c.clipRect(0,0,targetSize,targetSize);
                        c.drawBitmap(raw,null,new RectF(targetSize/2f-hw,targetSize/2f-hh,
                                targetSize/2f+hw,targetSize/2f+hh),p);
                        c.restore();
                    }
                } finally {
                    raw.recycle();
                }
            }
            if(!canvasBmp.compress(Bitmap.CompressFormat.PNG,100,out)) {
                throw new IOException("动态图标写入失败");
            }
        } finally {
            canvasBmp.recycle();
        }
    }

    @Override public void wallpaper(int w,int h,boolean lock,boolean png,OutputStream out) throws IOException {
        checkCancel(cancelled);
        Bitmap page=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas=new Canvas(page);
            int top=lock?0xff222731:0xfffcf8f2;
            int mid=lock?0xff2d3442:0xfff4ece0;
            int bottom=lock?0xff1d212a:0xffebe0d0;
            Paint wallPaint=new Paint(Paint.DITHER_FLAG);
            wallPaint.setShader(new LinearGradient(0,0,w,h,new int[]{top,mid,bottom},
                    new float[]{0f,0.52f,1f},Shader.TileMode.CLAMP));
            canvas.drawRect(0,0,w,h,wallPaint);
            if(!page.compress(png?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,png?100:86,out))
                throw new IOException("壁纸写入失败");
        } finally { page.recycle(); }
    }

    private byte[] readAssetBytes(String fullAssetPath) throws IOException {
        synchronized(source) {
            java.util.zip.ZipEntry entry=source.getEntry(fullAssetPath);
            if(entry==null) return null;
            try(InputStream in=source.getInputStream(entry)) {
                ByteArrayOutputStream raw=new ByteArrayOutputStream(8192);
                byte[] buf=new byte[8192];
                int n;
                while((n=in.read(buf))!=-1) raw.write(buf,0,n);
                return raw.toByteArray();
            }
        }
    }

    @Override public boolean hasFullThemeAsset(String relPath) {
        if(relPath==null || relPath.isEmpty()) return false;
        synchronized(source) {
            return source.getEntry("assets/"+relPath)!=null;
        }
    }

    @Override public byte[] readFullThemeMeta() throws IOException {
        return readAssetBytes("assets/theme/theme.json");
    }

    private static boolean isVivoWrapperAsset(String relPath) {
        return "theme/launcher_icon_mask.png".equals(relPath)
                || "theme/launcher_icon_bg_solid.png".equals(relPath)
                || "theme/launcher_icon_bg_frost.png".equals(relPath)
                || "theme/launcher_icon_folder_dark.png".equals(relPath);
    }

    private float resolveVivoWrapperScale(String relPath, byte[] fallbackRaw) throws IOException {
        float cached = cachedVivoWrapperScale;
        if (!Float.isNaN(cached)) return cached;
        float userScale = tone.global.scaleFactor();
        float eff = userScale;
        if (userScale > 1.0f) {
            byte[] bgBytes = "theme/launcher_icon_bg_solid.png".equals(relPath)
                    ? fallbackRaw : readAssetBytes("assets/theme/launcher_icon_bg_solid.png");
            if (bgBytes == null) bgBytes = fallbackRaw;
            Bitmap bg = BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.length);
            if (bg != null) {
                try {
                    int[] bb = measureOpaqueBbox(bg);
                    if (bb != null) {
                        int w = bg.getWidth(), h = bg.getHeight();
                        float bgFill = Math.max((float) bb[0] / w, (float) bb[1] / h);
                        float maxScale = (Math.max(1f, Math.min(w, h) - 8f) / Math.max(1f, Math.min(w, h))) / Math.max(0.1f, bgFill);
                        eff = Math.min(userScale, Math.max(1.0f, maxScale));
                    }
                } finally {
                    bg.recycle();
                }
            }
        }
        cachedVivoWrapperScale = eff;
        return eff;
    }

    private byte[] maybeScaleVivoWrapperAsset(String relPath, byte[] raw) throws IOException {
        if (!format.vivo() || tone == null || tone.global == null || tone.global.scale == IconTone.DEFAULT_SCALE) {
            return raw;
        }
        if (!isVivoWrapperAsset(relPath)) return raw;
        float effScale = resolveVivoWrapperScale(relPath, raw);
        if (Math.abs(effScale - 1.0f) < 0.001f) return raw;
        Bitmap src = BitmapFactory.decodeByteArray(raw, 0, raw.length);
        if (src == null) return raw;
        Bitmap dst = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(dst);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            float hw = src.getWidth() * effScale / 2f;
            float hh = src.getHeight() * effScale / 2f;
            float cx = src.getWidth() / 2f;
            float cy = src.getHeight() / 2f;
            c.drawBitmap(src, null, new RectF(cx - hw, cy - hh, cx + hw, cy + hh), p);
            ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length);
            return dst.compress(Bitmap.CompressFormat.PNG, 100, out) ? out.toByteArray() : raw;
        } finally {
            src.recycle();
            dst.recycle();
        }
    }

    @Override public byte[] readFullThemeAssetBytes(String relPath) throws IOException {
        if(relPath==null || relPath.isEmpty()) return null;
        byte[] raw=readAssetBytes("assets/"+relPath);
        if(raw==null) return null;
        IconBackdrop globalBg=resolveGlobalStyleBackdrop();
        if(globalBg!=null && isVivoWrapperAsset(relPath)) {
            BitmapFactory.Options bo=new BitmapFactory.Options();
            bo.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(raw,0,raw.length,bo);
            int w=bo.outWidth>0?bo.outWidth:("theme/launcher_icon_mask.png".equals(relPath)?168:240);
            int h=bo.outHeight>0?bo.outHeight:w;
            IconTone globalTone=resolveGlobalStyleTone();
            int accent=themeAccentColor();
            byte[] styled;
            if("theme/launcher_icon_mask.png".equals(relPath)) {
                styled=DynamicIconStyle.renderWrapperMask(w,h,format,globalBg,globalTone);
            } else if("theme/launcher_icon_bg_solid.png".equals(relPath)) {
                styled=DynamicIconStyle.renderWrapperPlate(w,h,format,globalBg,globalTone,accent,false);
            } else if("theme/launcher_icon_bg_frost.png".equals(relPath)) {
                styled=DynamicIconStyle.renderWrapperPlate(w,h,format,globalBg,globalTone,accent,true);
            } else {
                styled=DynamicIconStyle.renderFolderPlate(w,h,globalBg,globalTone,accent,true);
            }
            if(styled!=null) return styled;
        }
        return maybeScaleVivoWrapperAsset(relPath,raw);
    }

    private Bitmap decodeAssetBitmap(String relPath) throws IOException {
        byte[] raw=readAssetBytes("assets/"+relPath);
        if(raw==null) return null;
        return BitmapFactory.decodeByteArray(raw,0,raw.length);
    }

    private static Rect centerCropRect(int sw,int sh,int tw,int th) {
        float sr=(float)sw/Math.max(1,sh);
        float tr=(float)tw/Math.max(1,th);
        if(sr>tr) {
            int nw=Math.max(1,Math.round(sh*tr));
            int left=(sw-nw)/2;
            return new Rect(left,0,left+nw,sh);
        }
        int nh=Math.max(1,Math.round(sw/tr));
        int top=(sh-nh)/2;
        return new Rect(0,top,sw,top+nh);
    }

    private static boolean isFolderPlateAsset(String relPath) {
        return "theme/folder_bg.png".equals(relPath)
                || "theme/folder_bg_dark.png".equals(relPath)
                || "theme/folder_icon_cover.png".equals(relPath);
    }

    @Override public void themeImage(String relPath,int targetW,int targetH,boolean png,OutputStream out) throws IOException {
        checkCancel(cancelled);
        if(png && isFolderPlateAsset(relPath)) {
            IconBackdrop globalBg=resolveGlobalStyleBackdrop();
            if(globalBg!=null) {
                byte[] styledFolder=DynamicIconStyle.renderFolderPlate(
                        targetW,targetH,globalBg,resolveGlobalStyleTone(),themeAccentColor(),relPath.endsWith("_dark.png"));
                if(styledFolder!=null) {
                    out.write(styledFolder);
                    return;
                }
            }
        }
        Bitmap src=decodeAssetBitmap(relPath);
        if(src==null) throw new IOException("缺少完整主题素材："+relPath);
        Bitmap dst=Bitmap.createBitmap(targetW,targetH,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(dst);
            Paint p=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            if(png && isFolderPlateAsset(relPath)) {
                IconTone globalTone=resolveGlobalStyleTone();
                if(globalTone!=null && globalTone.filter!=null) p.setColorFilter(globalTone.filter);
            }
            if(png) {
                c.drawBitmap(src,null,new Rect(0,0,targetW,targetH),p);
            } else {
                Rect crop=centerCropRect(src.getWidth(),src.getHeight(),targetW,targetH);
                c.drawBitmap(src,crop,new Rect(0,0,targetW,targetH),p);
            }
            if(!dst.compress(png?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,png?100:86,out)) {
                throw new IOException("主题图片写入失败："+relPath);
            }
        } finally {
            src.recycle();
            dst.recycle();
        }
    }

    @Override public byte[] themeImageNinePatch(String relPath,int targetW,int targetH) throws IOException {
        checkCancel(cancelled);
        Bitmap src=decodeAssetBitmap(relPath);
        if(src==null) return null;
        int nw=targetW+2, nh=targetH+2;
        Bitmap dst=Bitmap.createBitmap(nw,nh,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(dst);
            Paint p=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            Rect crop=centerCropRect(src.getWidth(),src.getHeight(),targetW,targetH);
            c.drawBitmap(src,crop,new Rect(1,1,targetW+1,targetH+1),p);
            for(int x=1;x<=targetW;x++) {
                dst.setPixel(x,0,0xFF000000);
                dst.setPixel(x,nh-1,0xFF000000);
            }
            for(int y=1;y<=targetH;y++) {
                dst.setPixel(0,y,0xFF000000);
                dst.setPixel(nw-1,y,0xFF000000);
            }
            ByteArrayOutputStream out=new ByteArrayOutputStream(131072);
            if(!dst.compress(Bitmap.CompressFormat.PNG,100,out)) {
                throw new IOException("九宫格主题图片写入失败："+relPath);
            }
            return out.toByteArray();
        } finally {
            src.recycle();
            dst.recycle();
        }
    }

    @Override public byte[] themeImageCompiledNinePatch(String relPath,int targetW,int targetH) throws IOException {
        checkCancel(cancelled);
        Bitmap src=decodeAssetBitmap(relPath);
        if(src==null) return null;
        Bitmap dst=Bitmap.createBitmap(targetW,targetH,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(dst);
            Paint p=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            Rect crop=centerCropRect(src.getWidth(),src.getHeight(),targetW,targetH);
            c.drawBitmap(src,crop,new Rect(0,0,targetW,targetH),p);
            ByteArrayOutputStream out=new ByteArrayOutputStream(131072);
            if(!dst.compress(Bitmap.CompressFormat.PNG,100,out)) {
                throw new IOException("编译态九宫格图片写入失败："+relPath);
            }
            return iconkit.ThemeArchive.injectFullStretchNpTc(out.toByteArray(),targetW,targetH);
        } finally {
            src.recycle();
            dst.recycle();
        }
    }

    @Override public void renderFullPreview(String kind,int w,int h,boolean png,OutputStream out) throws IOException {
        checkCancel(cancelled);
        if(fullThemeMeta==null) fullThemeMeta=ThemeArchive.FullThemeMeta.parse(readFullThemeMeta());
        ThemeArchive.FullThemeMeta m=fullThemeMeta;
        String wallKey="land".equals(kind)?"theme/wallpaper_land.webp"
                :("lock".equals(kind)?"theme/wallpaper_lock.webp":"theme/wallpaper_home_light.webp");
        Bitmap page=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(page);
            Paint p=new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            Bitmap wall=decodeAssetBitmap(wallKey);
            if(wall!=null) {
                try {
                    c.drawBitmap(wall,centerCropRect(wall.getWidth(),wall.getHeight(),w,h),new Rect(0,0,w,h),p);
                } finally {
                    wall.recycle();
                }
            } else {
                c.drawColor(parseColorInt(m.surfaceLight,0xfffaf5ee));
            }
            if("lock".equals(kind)) {
                float scale=w/1080f;
                int clockY=Math.round(h*m.clockYRatio);
                Bitmap frame=decodeAssetBitmap("theme/lock_clock_frame.png");
                if(frame!=null) {
                    try {
                        int fw=Math.max(1,Math.round(640*scale)), fh=Math.max(1,Math.round(260*scale));
                        c.drawBitmap(frame,null,new Rect(w/2-fw/2,clockY-fh/2,w/2+fw/2,clockY+fh/2),p);
                    } finally { frame.recycle(); }
                }
                Bitmap badge=decodeAssetBitmap("theme/lock_badge.png");
                if(badge!=null) {
                    try {
                        int bs=Math.max(1,Math.round(92*scale));
                        int by=clockY-Math.round(178*scale);
                        c.drawBitmap(badge,null,new Rect(w/2-bs/2,by-bs/2,w/2+bs/2,by+bs/2),p);
                    } finally { badge.recycle(); }
                }
                Paint tp=new Paint(m.antiAlias?(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG):0);
                Typeface tf=loadDynamicTypeface();
                if(tf!=null) tp.setTypeface(tf);
                float cSize=Math.max(18f,m.clockSize*scale*0.85f);
                tp.setTextSize(cSize);
                int clockColor=parseColorInt(m.clockColor,0xffffffff);
                tp.setColor(clockColor);
                float cx=w/2f;
                float midY=clockY-Math.round(22*scale);
                float dotR=Math.max(4f,cSize*0.08f);
                float dotGap=Math.max(10f,cSize*0.22f);
                float numGap=Math.max(14f,cSize*0.24f);
                Paint.FontMetrics fm=tp.getFontMetrics();
                float baselineY=midY-(fm.ascent+fm.descent)/2f;
                tp.setTextAlign(Paint.Align.RIGHT);
                c.drawText("08",cx-numGap,baselineY,tp);
                tp.setTextAlign(Paint.Align.LEFT);
                c.drawText("08",cx+numGap,baselineY,tp);
                Paint dotPaint=new Paint(m.antiAlias?Paint.ANTI_ALIAS_FLAG:0);
                dotPaint.setColor(clockColor);
                if("voxel".equals(m.styleVariant)) {
                    c.drawRect(cx-dotR,midY-dotGap-dotR,cx+dotR,midY-dotGap+dotR,dotPaint);
                    c.drawRect(cx-dotR,midY+dotGap-dotR,cx+dotR,midY+dotGap+dotR,dotPaint);
                } else {
                    c.drawCircle(cx,midY-dotGap,dotR,dotPaint);
                    c.drawCircle(cx,midY+dotGap,dotR,dotPaint);
                }
                tp.setTextAlign(Paint.Align.CENTER);
                tp.setTypeface(Typeface.DEFAULT);
                tp.setTextSize(Math.max(18f,m.dateSize*scale*1.15f));
                tp.setColor(parseColorInt(m.dateColor,0xffe8d9c5));
                c.drawText("12月26日 星期六",cx,clockY+Math.round(78*scale),tp);
                tp.setTextSize(Math.max(16f,32f*scale));
                tp.setColor(parseColorInt(m.hintColor,0xccf5ede2));
                c.drawText(m.unlockHint,cx,h*0.90f,tp);
            } else {
                int offset="icons2".equals(kind)?32:0;
                int cols="land".equals(kind)?6:(h<420?3:((w==h && w<=700)?2:4));
                int rows="land".equals(kind)?4:(h<420?2:((w==h && w<=700)?2:6));
                int topPad=Math.round(h*("home".equals(kind)?0.14f:0.08f));
                int botPad=Math.round(h*("home".equals(kind)?0.16f:0.08f));
                int usableH=Math.max(1,h-topPad-botPad);
                int cell=Math.min(w/cols,usableH/rows);
                int side=Math.max(1,cell*72/100);
                Bitmap folderBg=null;
                if("home".equals(kind) && rows>=4) {
                    IconBackdrop globalBg=resolveGlobalStyleBackdrop();
                    if(globalBg!=null) {
                        byte[] fb=DynamicIconStyle.renderFolderPlate(256,256,globalBg,resolveGlobalStyleTone(),themeAccentColor(),false);
                        if(fb!=null) folderBg=BitmapFactory.decodeByteArray(fb,0,fb.length);
                    }
                    if(folderBg==null) folderBg=decodeAssetBitmap("theme/folder_bg.png");
                }
                try {
                    for(int i=0;i<cols*rows;i++) {
                        int cx=(2*(i%cols)+1)*w/(2*cols);
                        int cy=topPad+(2*(i/cols)+1)*usableH/(2*rows);
                        if(i==0 && folderBg!=null) {
                            c.drawBitmap(folderBg,null,new Rect(cx-side/2,cy-side/2,cx+side/2,cy+side/2),p);
                            int mini=Math.max(1,side/3);
                            for(int j=0;j<4;j++) {
                                Bitmap mb=renderPreviewBitmap(sample.get(j%sample.size()));
                                int mx=cx+(j%2==0?-1:1)*(mini/2+2);
                                int my=cy+(j<2?-1:1)*(mini/2+2);
                                c.drawBitmap(mb,null,new Rect(mx-mini/2,my-mini/2,mx+mini/2,my+mini/2),p);
                            }
                        } else {
                            Bitmap bmp=renderPreviewBitmap(sample.get((offset+i)%sample.size()));
                            c.drawBitmap(bmp,null,new Rect(cx-side/2,cy-side/2,cx+side/2,cy+side/2),p);
                        }
                    }
                } finally {
                    if(folderBg!=null) folderBg.recycle();
                }
                if("home".equals(kind) && h>=900) {
                    int dockW=Math.round(w*0.88f);
                    int dockH=Math.round(side*1.38f);
                    int dockX=(w-dockW)/2;
                    int dockY=h-botPad+Math.round(botPad*0.14f);
                    float rad=Math.max(12f,m.folderCornerRadius*(w/1080f)*1.8f);
                    Paint dp=new Paint(Paint.ANTI_ALIAS_FLAG);
                    dp.setColor(parseColorInt(m.folderBgLight,0xccfaf3e8));
                    c.drawRoundRect(new RectF(dockX,dockY,dockX+dockW,Math.min(h-10,dockY+dockH)),rad,rad,dp);
                    for(int k=0;k<4;k++) {
                        int dcx=dockX+(2*k+1)*dockW/8;
                        int dcy=dockY+dockH/2;
                        Bitmap bmp=renderPreviewBitmap(sample.get((16+k)%sample.size()));
                        c.drawBitmap(bmp,null,new Rect(dcx-side/2,dcy-side/2,dcx+side/2,dcy+side/2),p);
                    }
                }
            }
            if(!page.compress(png?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,png?100:88,out)) {
                throw new IOException("完整主题预览图写入失败");
            }
        } finally {
            page.recycle();
        }
    }
}
