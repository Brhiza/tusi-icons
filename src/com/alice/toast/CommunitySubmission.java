package com.alice.toast;

import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.util.DisplayMetrics;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Creator profile, draft icons, safe ZIP import/export, and email submission builder
 * for community icon contributions.
 */
final class CommunitySubmission {
    private static final String PREFS = "community_profile";
    private static final int AVATAR_EDGE = 256;
    private static final int DRAFT_ICON_EDGE = 384;

    static final class CreatorProfile {
        final String authorId;
        final String name;
        final String bio;
        final boolean hasAvatar;

        CreatorProfile(String authorId, String name, String bio, boolean hasAvatar) {
            this.authorId = authorId;
            this.name = name;
            this.bio = bio;
            this.hasAvatar = hasAvatar;
        }
    }

    static final class DraftItem {
        final String id;
        final String appName;
        final String packageName;
        final String component;
        final File iconFile;
        final String note;

        DraftItem(String id, String appName, String packageName, String component, File iconFile, String note) {
            this.id = id;
            this.appName = appName;
            this.packageName = packageName;
            this.component = component;
            this.iconFile = iconFile;
            this.note = note;
        }

        DraftItem withMeta(String nextAppName, String nextPkg, String nextComp, String nextNote) {
            return new DraftItem(
                    id,
                    CommunityPolicy.sanitizeAppName(nextAppName),
                    nextPkg == null ? "" : nextPkg.trim(),
                    nextComp == null ? "" : nextComp.trim(),
                    iconFile,
                    CommunityPolicy.sanitizeNote(nextNote));
        }
    }

    static final class ZipImportResult {
        final List<DraftItem> items;
        final String importedAuthorName;
        final String importedAuthorBio;
        final File importedAvatarFile;
        final int skippedCount;

        ZipImportResult(List<DraftItem> items, String importedAuthorName, String importedAuthorBio,
                        File importedAvatarFile, int skippedCount) {
            this.items = items;
            this.importedAuthorName = importedAuthorName;
            this.importedAuthorBio = importedAuthorBio;
            this.importedAvatarFile = importedAvatarFile;
            this.skippedCount = skippedCount;
        }
    }

    private CommunitySubmission() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static File profileDir(Context ctx) {
        return new File(ctx.getFilesDir(), "community-profile");
    }

    static File avatarFile(Context ctx) {
        return new File(profileDir(ctx), "avatar.png");
    }

    static File draftsDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "community-drafts");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    private static String ensureAuthorId(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String existing = p.getString("author_id", null);
        if (existing != null && CommunityPolicy.isValidAuthorId(existing)) return existing;
        byte[] rnd = new byte[6];
        new SecureRandom().nextBytes(rnd);
        StringBuilder sb = new StringBuilder(12);
        for (byte b : rnd) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        String created = sb.toString();
        p.edit().putString("author_id", created).apply();
        return created;
    }

    static CreatorProfile loadProfile(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String id = ensureAuthorId(ctx);
        String name = CommunityPolicy.sanitizeAuthorName(p.getString("author_name", ""));
        String bio = CommunityPolicy.sanitizeBio(p.getString("author_bio", ""));
        boolean hasAvatar = avatarFile(ctx).isFile() && avatarFile(ctx).length() > 0;
        return new CreatorProfile(id, name, bio, hasAvatar);
    }

    static CreatorProfile saveProfile(Context ctx, String rawName, String rawBio) {
        String id = ensureAuthorId(ctx);
        String name = CommunityPolicy.sanitizeAuthorName(rawName);
        String bio = CommunityPolicy.sanitizeBio(rawBio);
        prefs(ctx).edit().putString("author_name", name).putString("author_bio", bio).apply();
        boolean hasAvatar = avatarFile(ctx).isFile() && avatarFile(ctx).length() > 0;
        return new CreatorProfile(id, name, bio, hasAvatar);
    }

    static boolean hasConsentedCurrentLicense(Context ctx) {
        String saved = prefs(ctx).getString("consent_license", "");
        return CommunityPolicy.COMMUNITY_LICENSE_ID.equals(saved);
    }

    static void saveConsent(Context ctx, boolean agreed) {
        SharedPreferences.Editor ed = prefs(ctx).edit();
        if (agreed) {
            ed.putString("consent_license", CommunityPolicy.COMMUNITY_LICENSE_ID);
        } else {
            ed.remove("consent_license");
        }
        ed.apply();
    }

    static boolean isReadyForOneTapUpload(Context ctx) {
        return !loadProfile(ctx).name.isEmpty() && hasConsentedCurrentLicense(ctx);
    }

    static File packLocalChoicesZip(Context ctx, CreatorProfile profile,
                                    List<CustomUiApps.Entry> apps, List<String> uKeys) throws Exception {
        List<DraftItem> drafts = new ArrayList<>();
        try {
            int n = Math.min(apps.size(), uKeys.size());
            for (int i = 0; i < n; i++) {
                String uKey = uKeys.get(i);
                if (uKey == null || !uKey.startsWith("u/")) continue;
                drafts.add(createDraftFromLocalKey(ctx, apps.get(i), uKey));
            }
            if (drafts.isEmpty()) throw new IOException("没有可上传的本机自选图标");
            return packSubmissionZip(ctx, profile, drafts);
        } finally {
            for (DraftItem d : drafts) {
                d.iconFile.delete();
            }
        }
    }

    static Bitmap loadAvatar(Context ctx) {
        File f = avatarFile(ctx);
        if (!f.isFile()) return null;
        return BitmapFactory.decodeFile(f.getAbsolutePath());
    }

    static Bitmap saveAvatar(Context ctx, Uri uri) throws IOException {
        Bitmap raw = LocalIcons.read(ctx, uri);
        if (raw == null) throw new IOException("无法读取图片");
        try {
            return saveAvatarBitmap(ctx, raw);
        } finally {
            raw.recycle();
        }
    }

    static Bitmap saveAvatarFromFile(Context ctx, File src) throws IOException {
        Bitmap raw = BitmapFactory.decodeFile(src.getAbsolutePath());
        if (raw == null) throw new IOException("无法解码头像");
        try {
            return saveAvatarBitmap(ctx, raw);
        } finally {
            raw.recycle();
        }
    }

    private static Bitmap saveAvatarBitmap(Context ctx, Bitmap raw) throws IOException {
        int size = Math.min(raw.getWidth(), raw.getHeight());
        int x = Math.max(0, (raw.getWidth() - size) / 2);
        int y = Math.max(0, (raw.getHeight() - size) / 2);
        Bitmap square = Bitmap.createBitmap(raw, x, y, size, size);
        Bitmap scaled = Bitmap.createScaledBitmap(square, AVATAR_EDGE, AVATAR_EDGE, true);
        if (square != raw && square != scaled) square.recycle();
        File dir = profileDir(ctx);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            scaled.recycle();
            throw new IOException("无法创建头像目录");
        }
        File target = avatarFile(ctx);
        File tmp = new File(dir, "avatar.png.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw new IOException("无法编码头像");
            }
        } catch (IOException e) {
            tmp.delete();
            scaled.recycle();
            throw e;
        }
        if (target.exists()) target.delete();
        if (!tmp.renameTo(target)) {
            tmp.delete();
            scaled.recycle();
            throw new IOException("无法保存头像");
        }
        return scaled;
    }

    static void clearAvatar(Context ctx) {
        avatarFile(ctx).delete();
    }

    static DraftItem createDraftFromLocalKey(Context ctx, CustomUiApps.Entry app, String uKey) throws IOException {
        File src = LocalIcons.file(ctx, uKey);
        if (!src.isFile()) throw new IOException("本地自选图已丢失");
        Bitmap raw = BitmapFactory.decodeFile(src.getAbsolutePath());
        if (raw == null) throw new IOException("本地自选图解码失败");
        try {
            ComponentName cn = ComponentName.unflattenFromString(app.id);
            String pkg = cn != null ? cn.getPackageName() : "";
            File dst = saveDraftBitmap(ctx, raw);
            return new DraftItem(
                    UUID.randomUUID().toString(),
                    CommunityPolicy.sanitizeAppName(app.label),
                    pkg,
                    app.id,
                    dst,
                    "");
        } finally {
            raw.recycle();
        }
    }

    static DraftItem createDraftFromUri(Context ctx, Uri imageUri, String appName,
                                        String pkg, String component, String note) throws IOException {
        Bitmap raw = LocalIcons.read(ctx, imageUri);
        if (raw == null) throw new IOException("无法读取图片");
        try {
            File dst = saveDraftBitmap(ctx, raw);
            String cleanPkg = pkg == null ? "" : pkg.trim();
            if (cleanPkg.isEmpty() && component != null) {
                ComponentName cn = ComponentName.unflattenFromString(component);
                if (cn != null) cleanPkg = cn.getPackageName();
            }
            String cleanName = CommunityPolicy.sanitizeAppName(appName);
            if (cleanName.isEmpty()) cleanName = cleanPkg.isEmpty() ? "未命名应用" : cleanPkg;
            return new DraftItem(
                    UUID.randomUUID().toString(),
                    cleanName,
                    cleanPkg,
                    component == null ? "" : component.trim(),
                    dst,
                    CommunityPolicy.sanitizeNote(note));
        } finally {
            raw.recycle();
        }
    }

    private static File saveDraftBitmap(Context ctx, Bitmap raw) throws IOException {
        int longest = Math.max(raw.getWidth(), raw.getHeight());
        Bitmap target = raw;
        if (longest > DRAFT_ICON_EDGE) {
            float scale = (float) DRAFT_ICON_EDGE / longest;
            int w = Math.max(1, Math.round(raw.getWidth() * scale));
            int h = Math.max(1, Math.round(raw.getHeight() * scale));
            target = Bitmap.createScaledBitmap(raw, w, h, true);
        }
        File outFile = new File(draftsDir(ctx), UUID.randomUUID() + ".png");
        try (FileOutputStream out = new FileOutputStream(outFile)) {
            if (!target.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw new IOException("无法保存图标草稿");
            }
        } catch (IOException e) {
            outFile.delete();
            throw e;
        } finally {
            if (target != raw) target.recycle();
        }
        return outFile;
    }

    static ZipImportResult importFromZip(Context ctx, Uri zipUri,
                                         List<CustomUiApps.Entry> installedApps,
                                         List<ToastIconEntry> library) throws IOException {
        Map<String, CustomUiApps.Entry> appByPkg = new HashMap<>();
        if (installedApps != null) {
            for (CustomUiApps.Entry e : installedApps) {
                ComponentName cn = ComponentName.unflattenFromString(e.id);
                if (cn != null) appByPkg.putIfAbsent(cn.getPackageName(), e);
            }
        }
        Map<String, String> libNameByPkg = new HashMap<>();
        if (library != null) {
            for (ToastIconEntry item : library) {
                String pkgs = item.getPackages();
                if (pkgs == null || pkgs.isEmpty()) continue;
                for (String pkg : pkgs.split("\\s+")) {
                    if (!pkg.isEmpty()) libNameByPkg.putIfAbsent(pkg, item.getName());
                }
            }
        }

        Map<String, byte[]> files = new LinkedHashMap<>();
        int entryCount = 0;
        long totalBytes = 0;
        int skipped = 0;
        try (InputStream rawIn = ctx.getContentResolver().openInputStream(zipUri)) {
            if (rawIn == null) throw new IOException("无法打开所选压缩包");
            try (ZipInputStream zis = new ZipInputStream(rawIn)) {
                ZipEntry entry;
                byte[] buf = new byte[8192];
                while ((entry = zis.getNextEntry()) != null) {
                    if (++entryCount > CommunityPolicy.MAX_ZIP_ENTRIES) {
                        throw new IOException("压缩包内文件过多（最多 " + CommunityPolicy.MAX_ZIP_ENTRIES + " 项）");
                    }
                    String name = entry.getName();
                    if (!CommunityPolicy.isSafeZipEntryName(name)) {
                        skipped++;
                        continue;
                    }
                    if (entry.isDirectory() || name.startsWith("__MACOSX/") || name.endsWith(".DS_Store")) {
                        continue;
                    }
                    String lower = name.toLowerCase(Locale.ROOT);
                    boolean isManifest = "community-submission.json".equals(name);
                    boolean isImage = lower.endsWith(".png") || lower.endsWith(".webp")
                            || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
                    if (!isManifest && !isImage) {
                        skipped++;
                        continue;
                    }
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    int n;
                    boolean tooBig = false;
                    while ((n = zis.read(buf)) != -1) {
                        totalBytes += n;
                        if (totalBytes > CommunityPolicy.MAX_ZIP_TOTAL_BYTES) {
                            throw new IOException("压缩包解压体积超过 40 MB 上限");
                        }
                        if (out.size() + n > CommunityPolicy.MAX_ICON_BYTES) {
                            tooBig = true;
                            break;
                        }
                        out.write(buf, 0, n);
                    }
                    if (tooBig) {
                        skipped++;
                        continue;
                    }
                    files.put(name, out.toByteArray());
                }
            }
        }

        List<DraftItem> drafts = new ArrayList<>();
        String importedName = "";
        String importedBio = "";
        File importedAvatar = null;

        byte[] manifestBytes = files.get("community-submission.json");
        if (manifestBytes != null) {
            try {
                JSONObject doc = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));
                if (doc.optInt("schemaVersion", 0) == CommunityPolicy.SCHEMA_VERSION) {
                    JSONObject author = doc.optJSONObject("author");
                    if (author != null) {
                        importedName = CommunityPolicy.sanitizeAuthorName(author.optString("name", ""));
                        importedBio = CommunityPolicy.sanitizeBio(author.optString("bio", ""));
                        String avatarKey = author.optString("avatar", "");
                        byte[] avatarBytes = !avatarKey.isEmpty() ? files.get(avatarKey) : null;
                        if (avatarBytes != null) {
                            Bitmap avBmp = decodeBytesSafe(avatarBytes);
                            if (avBmp != null) {
                                try {
                                    importedAvatar = saveDraftBitmap(ctx, avBmp);
                                } finally {
                                    avBmp.recycle();
                                }
                            }
                        }
                    }
                    JSONArray items = doc.optJSONArray("items");
                    if (items != null) {
                        for (int i = 0; i < items.length(); i++) {
                            JSONObject obj = items.optJSONObject(i);
                            if (obj == null) continue;
                            String iconKey = obj.optString("icon", "");
                            byte[] imgBytes = files.get(iconKey);
                            if (imgBytes == null) {
                                skipped++;
                                continue;
                            }
                            Bitmap bmp = decodeBytesSafe(imgBytes);
                            if (bmp == null) {
                                skipped++;
                                continue;
                            }
                            File saved;
                            try {
                                saved = saveDraftBitmap(ctx, bmp);
                            } finally {
                                bmp.recycle();
                            }
                            String pkg = obj.optString("packageName", "").trim();
                            String comp = obj.optString("component", "").trim();
                            String appName = CommunityPolicy.sanitizeAppName(obj.optString("appName", ""));
                            if (appName.isEmpty()) {
                                CustomUiApps.Entry match = appByPkg.get(pkg);
                                appName = match != null ? match.label : libNameByPkg.getOrDefault(pkg, pkg);
                            }
                            drafts.add(new DraftItem(
                                    UUID.randomUUID().toString(),
                                    appName.isEmpty() ? "未命名应用" : appName,
                                    pkg,
                                    comp,
                                    saved,
                                    CommunityPolicy.sanitizeNote(obj.optString("note", ""))));
                        }
                    }
                    return new ZipImportResult(drafts, importedName, importedBio, importedAvatar, skipped);
                }
            } catch (JSONException ignored) {
                // Fall back to direct image parsing below.
            }
        }

        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            String path = entry.getKey();
            if ("community-submission.json".equals(path) || path.startsWith("originals/")
                    || "avatar.png".equalsIgnoreCase(path)) {
                continue;
            }
            Bitmap bmp = decodeBytesSafe(entry.getValue());
            if (bmp == null) {
                skipped++;
                continue;
            }
            File saved;
            try {
                saved = saveDraftBitmap(ctx, bmp);
            } finally {
                bmp.recycle();
            }
            String pkg = CommunityPolicy.inferPackageFromFilename(path);
            CustomUiApps.Entry match = pkg != null ? appByPkg.get(pkg) : null;
            String baseName = stripDirAndExt(path);
            String appName = match != null ? match.label
                    : (pkg != null ? libNameByPkg.getOrDefault(pkg, pkg) : baseName);
            drafts.add(new DraftItem(
                    UUID.randomUUID().toString(),
                    CommunityPolicy.sanitizeAppName(appName).isEmpty() ? "未命名应用" : CommunityPolicy.sanitizeAppName(appName),
                    pkg != null ? pkg : "",
                    match != null ? match.id : "",
                    saved,
                    ""));
        }
        return new ZipImportResult(drafts, importedName, importedBio, importedAvatar, skipped);
    }

    private static Bitmap decodeBytesSafe(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 4096 || bounds.outHeight > 4096) {
            return null;
        }
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= DRAFT_ICON_EDGE) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    private static String stripDirAndExt(String path) {
        String base = path;
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        return base;
    }

    static String buildSubmissionJson(Context ctx, CreatorProfile profile,
                                      List<DraftItem> items, boolean includeAvatar) throws JSONException {
        String now = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).format(new Date());
        JSONObject author = new JSONObject()
                .put("id", profile.authorId)
                .put("name", profile.name)
                .put("bio", profile.bio)
                .put("avatar", includeAvatar ? "avatar.png" : JSONObject.NULL);

        JSONArray arr = new JSONArray();
        for (int i = 0; i < items.size(); i++) {
            DraftItem item = items.get(i);
            String idx = String.format(Locale.ROOT, "%04d", i + 1);
            arr.put(new JSONObject()
                    .put("index", i + 1)
                    .put("appName", item.appName)
                    .put("packageName", item.packageName)
                    .put("component", item.component)
                    .put("note", item.note)
                    .put("icon", "icons/" + idx + ".png"));
        }

        String appVersion = "unknown";
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            appVersion = info.versionName == null ? String.valueOf(code) : info.versionName;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {}

        JSONObject licenseConsent = new JSONObject()
                .put("agreed", true)
                .put("license", CommunityPolicy.COMMUNITY_LICENSE_ID)
                .put("repo", CommunityPolicy.REPO_URL)
                .put("summary", CommunityPolicy.COMMUNITY_LICENSE_SUMMARY);

        return new JSONObject()
                .put("schemaVersion", CommunityPolicy.SCHEMA_VERSION)
                .put("type", "community_submission")
                .put("style", Product.STYLE)
                .put("styleName", Product.NAME)
                .put("appVersion", appVersion)
                .put("submittedAt", now)
                .put("author", author)
                .put("licenseConsent", licenseConsent)
                .put("items", arr)
                .toString(2);
    }

    static File packSubmissionZip(Context ctx, CreatorProfile profile, List<DraftItem> items) throws Exception {
        File dir = FeedbackProvider.directory(ctx);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建临时目录");
        File[] old = dir.listFiles();
        if (old != null) {
            long cutoff = System.currentTimeMillis() - 86400000L;
            for (File f : old) {
                if (f.getName().startsWith("community-") && f.lastModified() < cutoff) f.delete();
            }
        }
        File outZip = File.createTempFile("community-", ".zip", dir);
        File avFile = avatarFile(ctx);
        boolean includeAvatar = profile.hasAvatar && avFile.isFile() && avFile.length() > 0;
        try {
            JSONObject manifest = new JSONObject(buildSubmissionJson(ctx, profile, items, includeAvatar));
            JSONArray jsonItems = manifest.getJSONArray("items");
            PackageManager pm = ctx.getPackageManager();
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(outZip))) {
                if (includeAvatar) {
                    zip.putNextEntry(new ZipEntry("avatar.png"));
                    copyFile(avFile, zip);
                    zip.closeEntry();
                }
                for (int i = 0; i < items.size(); i++) {
                    DraftItem item = items.get(i);
                    if (!item.iconFile.isFile()) {
                        throw new IOException("草稿图标「" + item.appName + "」已丢失，请重新添加");
                    }
                    String idx = String.format(Locale.ROOT, "%04d", i + 1);
                    zip.putNextEntry(new ZipEntry("icons/" + idx + ".png"));
                    copyFile(item.iconFile, zip);
                    zip.closeEntry();

                    byte[] origPng = tryReadOriginalIcon(pm, item.component, item.packageName);
                    if (origPng != null) {
                        String origPath = "originals/" + idx + ".png";
                        zip.putNextEntry(new ZipEntry(origPath));
                        zip.write(origPng);
                        zip.closeEntry();
                        jsonItems.getJSONObject(i).put("original", origPath);
                    }
                }
                zip.putNextEntry(new ZipEntry("community-submission.json"));
                zip.write(manifest.toString(2).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            return outZip;
        } catch (Exception e) {
            outZip.delete();
            throw e;
        }
    }

    private static byte[] tryReadOriginalIcon(PackageManager pm, String component, String pkg) {
        try {
            Drawable d = null;
            if (component != null && !component.isEmpty()) {
                ComponentName cn = ComponentName.unflattenFromString(component);
                if (cn != null) {
                    ActivityInfo info = pm.getActivityInfo(cn, PackageManager.MATCH_DISABLED_COMPONENTS);
                    int id = info.getIconResource();
                    if (id != 0) {
                        d = pm.getResourcesForApplication(info.applicationInfo)
                                .getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null);
                    }
                    if (d == null) d = info.loadIcon(pm);
                }
            }
            if (d == null && pkg != null && !pkg.isEmpty()) {
                d = pm.getApplicationIcon(pkg);
            }
            if (d == null) return null;
            Bitmap bmp = LocalIcons.render(d, 256);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                return bmp.compress(Bitmap.CompressFormat.PNG, 100, out) ? out.toByteArray() : null;
            } finally {
                bmp.recycle();
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void copyFile(File src, OutputStream out) throws IOException {
        try (FileInputStream in = new FileInputStream(src)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
    }

    static String suggestedZipFileName(CreatorProfile profile) {
        return "toast-community-" + Product.PREFIX + "-" + CommunityPolicy.safeFileSlug(profile.name) + ".zip";
    }

    static void copyZipToUri(Context ctx, File srcZip, Uri dest) throws IOException {
        try (InputStream in = new FileInputStream(srcZip);
             OutputStream out = ctx.getContentResolver().openOutputStream(dest, "wt")) {
            if (out == null) throw new IOException("保存位置无效");
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } finally {
            srcZip.delete();
        }
    }

    static Intent buildMailIntent(Context ctx, File zipFile, CreatorProfile profile, int count) {
        Uri uri = new Uri.Builder().scheme("content")
                .authority(ctx.getPackageName() + ".feedback")
                .appendPath(zipFile.getName()).build();
        String subject = "[吐司适配投稿] " + Product.NAME + " · " + profile.name + " · " + count + " 枚图标";
        String body = "风格：" + Product.NAME + "（" + Product.STYLE + "）\n"
                + "作者：" + profile.name
                + (profile.bio.isEmpty() ? "" : "（" + profile.bio + "）") + "\n"
                + "作者 ID：" + profile.authorId + "\n"
                + "投稿数量：" + count + " 枚\n"
                + "开源项目：" + CommunityPolicy.REPO_URL + "\n"
                + "下载页：" + Feedback.downloadUrl() + "\n"
                + "授权声明：已确认 " + CommunityPolicy.COMMUNITY_LICENSE_ID
                + "（同意作为开源项目免费公开分发、署名展示并计入榜单，版权归原作者所有，随时可发邮件撤稿）。\n"
                + "投稿压缩包见附件，审核通过后将展示在「用户上传」与榜单中。";
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_EMAIL, new String[]{Feedback.EMAIL})
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, body)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("社区投稿压缩包", uri));
        return Intent.createChooser(send, "选择邮箱发送投稿", Updates.chosen(ctx));
    }

    static void cleanupDraftFiles(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "community-drafts");
        File[] files = dir.listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - 86400000L;
        for (File f : files) {
            if (f.lastModified() < cutoff) f.delete();
        }
    }
}
