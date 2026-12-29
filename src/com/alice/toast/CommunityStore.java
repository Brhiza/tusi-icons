package com.alice.toast;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Loads, caches, and ranks approved community-submitted icons and creators.
 * Online-first via Brhiza/tusi-community with dynamic mirror acceleration and tusi.cc fallback.
 */
final class CommunityStore {
    static final class Author {
        final String id;
        final String name;
        final String avatarPath;
        final String bio;
        final String joinedAt;
        final int featuredCount;
        final int popularityScore;
        final String avatarSha256;

        Author(String id, String name, String avatarPath, String bio, String joinedAt,
               int featuredCount, int popularityScore, String avatarSha256) {
            this.id = id;
            this.name = name;
            this.avatarPath = avatarPath;
            this.bio = bio;
            this.joinedAt = joinedAt;
            this.featuredCount = Math.max(0, featuredCount);
            this.popularityScore = Math.max(0, popularityScore);
            this.avatarSha256 = CommunityPolicy.isValidSha256(avatarSha256) ? avatarSha256 : "";
        }
    }

    static final class IconEntry {
        final String id;
        final String style;
        final String styleLabel;
        final String authorId;
        final String authorName;
        final String authorAvatar;
        final String appName;
        final String packageName;
        final String component;
        final String iconPath;
        final String approvedAt;
        final int popularity;
        final boolean featured;
        final String note;
        final String sha256;

        IconEntry(String id, String style, String styleLabel, String authorId, String authorName,
                  String authorAvatar, String appName, String packageName, String component,
                  String iconPath, String approvedAt, int popularity, boolean featured,
                  String note, String sha256) {
            this.id = id;
            this.style = style;
            this.styleLabel = styleLabel;
            this.authorId = authorId;
            this.authorName = authorName;
            this.authorAvatar = authorAvatar;
            this.appName = appName;
            this.packageName = packageName;
            this.component = component;
            this.iconPath = iconPath;
            this.approvedAt = approvedAt;
            this.popularity = Math.max(0, popularity);
            this.featured = featured;
            this.note = note;
            this.sha256 = CommunityPolicy.isValidSha256(sha256) ? sha256 : "";
        }

        String searchBlob() {
            return (appName + " " + packageName + " " + component + " " + authorName + " " + styleLabel + " " + note)
                    .toLowerCase(Locale.ROOT);
        }
    }

    static final class Catalog {
        static final Catalog EMPTY = new Catalog(
                CommunityPolicy.SCHEMA_VERSION,
                "",
                CommunityPolicy.DEFAULT_RAW_BASE_URL,
                CommunityPolicy.ASSET_BASE_URL,
                Collections.emptyList(),
                Collections.emptyMap(),
                Collections.emptyMap(),
                Collections.emptyList(),
                false);

        final int schemaVersion;
        final String updatedAt;
        final String rawBaseUrl;
        final String assetBaseUrl;
        final List<UpdatePolicy.Source> mirrors;
        final Map<String, String> styles;
        final Map<String, Author> authors;
        final List<IconEntry> icons;
        final Map<String, String> assetShaByPath;
        final boolean fromRemote;

        Catalog(int schemaVersion, String updatedAt, String rawBaseUrl, String assetBaseUrl,
                List<UpdatePolicy.Source> mirrors, Map<String, String> styles,
                Map<String, Author> authors, List<IconEntry> icons, boolean fromRemote) {
            this.schemaVersion = schemaVersion;
            this.updatedAt = updatedAt == null ? "" : updatedAt;
            this.rawBaseUrl = CommunityPolicy.isValidRawBaseUrl(rawBaseUrl)
                    ? rawBaseUrl : CommunityPolicy.DEFAULT_RAW_BASE_URL;
            this.assetBaseUrl = CommunityPolicy.isValidAssetBaseUrl(assetBaseUrl)
                    ? assetBaseUrl : CommunityPolicy.ASSET_BASE_URL;
            this.mirrors = Collections.unmodifiableList(new ArrayList<>(mirrors));
            this.styles = Collections.unmodifiableMap(new LinkedHashMap<>(styles));
            this.authors = Collections.unmodifiableMap(new LinkedHashMap<>(authors));
            this.icons = Collections.unmodifiableList(new ArrayList<>(icons));
            Map<String, String> shaMap = new LinkedHashMap<>();
            for (Author author : authors.values()) {
                if (!author.avatarPath.isEmpty() && !author.avatarSha256.isEmpty()) {
                    shaMap.put(author.avatarPath, author.avatarSha256);
                }
            }
            for (IconEntry icon : icons) {
                if (!icon.iconPath.isEmpty() && !icon.sha256.isEmpty()) {
                    shaMap.put(icon.iconPath, icon.sha256);
                }
            }
            this.assetShaByPath = Collections.unmodifiableMap(shaMap);
            this.fromRemote = fromRemote;
        }
    }

    static final class RefreshResult {
        final Catalog catalog;
        final boolean updated;
        final boolean noRemoteData;
        final String message;

        RefreshResult(Catalog catalog, boolean updated, boolean noRemoteData, String message) {
            this.catalog = catalog;
            this.updated = updated;
            this.noRemoteData = noRemoteData;
            this.message = message;
        }
    }

    private static final String SYNC_PREFS = "community_sync";
    private static final String KEY_HAS_SYNCED = "has_synced_once";
    private static final String KEY_LAST_SYNC_MS = "last_sync_ms";
    private static final long AUTO_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L;
    private static final long BAD_MIRROR_TTL_MS = 3L * 60L * 1000L;
    private static final int MEMORY_CACHE_MAX_KB = 8 * 1024;
    private static volatile Catalog activeCatalog = Catalog.EMPTY;
    private static volatile String preferredMirrorKey = "";
    private static final ConcurrentHashMap<String, Long> BAD_MIRROR_UNTIL_MS = new ConcurrentHashMap<>();
    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<String, Bitmap>(MEMORY_CACHE_MAX_KB) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    private CommunityStore() {}

    private static SharedPreferences syncPrefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE);
    }

    static boolean hasSyncedOnce(Context ctx) {
        return syncPrefs(ctx).getBoolean(KEY_HAS_SYNCED, false);
    }

    static boolean isAutoRefreshDue(Context ctx) {
        SharedPreferences sp = syncPrefs(ctx);
        if (!sp.getBoolean(KEY_HAS_SYNCED, false)) return false;
        long last = sp.getLong(KEY_LAST_SYNC_MS, 0L);
        long now = System.currentTimeMillis();
        return last <= 0L || now < last || now - last >= AUTO_REFRESH_INTERVAL_MS;
    }

    static File rootDir(Context ctx) {
        return new File(ctx.getFilesDir(), "community");
    }

    private static File cachedIndexFile(Context ctx) {
        return new File(rootDir(ctx), "index.json");
    }

    private static File cachedAssetFile(Context ctx, String relPath) {
        return new File(new File(rootDir(ctx), "cache"), relPath);
    }

    static Catalog loadLocal(Context ctx) {
        Catalog cached = loadCached(ctx);
        Catalog resolved;
        if (cached != null) {
            resolved = cached;
        } else {
            Catalog bundled = loadBundled(ctx);
            resolved = bundled != null ? bundled : Catalog.EMPTY;
        }
        activeCatalog = resolved;
        return resolved;
    }

    private static Catalog loadBundled(Context ctx) {
        try (InputStream in = ctx.getAssets().open("community/index.json")) {
            byte[] data = readLimited(in, CommunityPolicy.MAX_INDEX_BYTES);
            return parseCatalog(new String(data, StandardCharsets.UTF_8), false);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Catalog loadCached(Context ctx) {
        File f = cachedIndexFile(ctx);
        if (!f.isFile() || f.length() > CommunityPolicy.MAX_INDEX_BYTES) return null;
        try (InputStream in = new FileInputStream(f)) {
            byte[] data = readLimited(in, CommunityPolicy.MAX_INDEX_BYTES);
            return parseCatalog(new String(data, StandardCharsets.UTF_8), true);
        } catch (Exception ignored) {
            return null;
        }
    }

    static RefreshResult refreshFromRemote(Context ctx) {
        Catalog current = loadLocal(ctx);
        boolean saw404 = false;
        boolean sawOtherFailure = false;
        for (String endpoint : CommunityPolicy.INDEX_ENDPOINTS) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(endpoint).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setUseCaches(false);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Accept", "application/json");
                int status = conn.getResponseCode();
                if (status == 404) {
                    saw404 = true;
                    continue;
                }
                String ct = conn.getContentType();
                if (status != 200 || ct == null || !ct.toLowerCase(Locale.ROOT).startsWith("application/json")) {
                    sawOtherFailure = true;
                    continue;
                }
                byte[] body;
                try (InputStream in = conn.getInputStream()) {
                    body = readLimited(in, CommunityPolicy.MAX_INDEX_BYTES);
                }
                String text = new String(body, StandardCharsets.UTF_8);
                Catalog remote = parseCatalog(text, true);
                if (remote == null) {
                    sawOtherFailure = true;
                    continue;
                }
                writeAtomic(cachedIndexFile(ctx), body);
                if (!remote.updatedAt.equals(current.updatedAt)) {
                    BITMAP_CACHE.evictAll();
                }
                activeCatalog = remote;
                clearBadMirrors();
                syncPrefs(ctx).edit()
                        .putBoolean(KEY_HAS_SYNCED, true)
                        .putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis())
                        .apply();
                return new RefreshResult(
                        remote,
                        true,
                        false,
                        remote.icons.isEmpty() ? "已同步最新列表（暂无审核收录图标）" : "已同步 " + remote.icons.size() + " 枚社区图标");
            } catch (Exception ignored) {
                sawOtherFailure = true;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        if (saw404 && !sawOtherFailure) {
            return new RefreshResult(current, false, true, "线上社区列表尚未发布，当前展示本地收录");
        }
        return new RefreshResult(current, false, false, "同步失败，请检查网络或稍后重试");
    }

    static Catalog parseCatalog(String jsonText, boolean fromRemote) {
        if (jsonText == null || jsonText.trim().isEmpty()) return null;
        try {
            JSONObject doc = new JSONObject(jsonText);
            if (doc.optInt("schemaVersion", 0) != CommunityPolicy.SCHEMA_VERSION) return null;
            String updatedAt = CommunityPolicy.sanitizeText(doc.optString("updatedAt", ""), 40);
            String rawBaseUrl = doc.optString("rawBaseUrl", "").trim();
            String assetBaseUrl = doc.optString("assetBaseUrl", "").trim();

            List<UpdatePolicy.Source> mirrors = new ArrayList<>();
            JSONArray mirrorsArr = doc.optJSONArray("mirrors");
            if (mirrorsArr != null) {
                for (int i = 0; i < mirrorsArr.length(); i++) {
                    JSONObject mo = mirrorsArr.optJSONObject(i);
                    if (mo == null) continue;
                    String mName = CommunityPolicy.sanitizeText(mo.optString("name", ""), 32);
                    String mPrefix = mo.optString("prefix", "").trim();
                    if (!mName.isEmpty() && UpdatePolicy.validMirrorPrefix(mPrefix)) {
                        mirrors.add(new UpdatePolicy.Source(mName, mPrefix, true));
                    }
                }
            }

            Map<String, String> styles = new LinkedHashMap<>();
            JSONObject stylesObj = doc.optJSONObject("styles");
            if (stylesObj != null) {
                JSONArray names = stylesObj.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String key = names.optString(i, "");
                        if (key.isEmpty()) continue;
                        String label = CommunityPolicy.sanitizeText(stylesObj.optString(key, key), 24);
                        styles.put(key, label.isEmpty() ? key : label);
                    }
                }
            }

            Map<String, Author> authors = new LinkedHashMap<>();
            JSONArray authorsArr = doc.optJSONArray("authors");
            if (authorsArr != null) {
                for (int i = 0; i < authorsArr.length(); i++) {
                    JSONObject o = authorsArr.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "").trim();
                    if (!CommunityPolicy.isValidAuthorId(id)) continue;
                    String name = CommunityPolicy.sanitizeAuthorName(o.optString("name", ""));
                    if (name.isEmpty()) name = id;
                    String avatar = o.optString("avatar", "").trim();
                    if (!CommunityPolicy.isSafeRelativeAssetPath(avatar)) avatar = "";
                    String bio = CommunityPolicy.sanitizeBio(o.optString("bio", ""));
                    String joinedAt = CommunityPolicy.sanitizeText(o.optString("joinedAt", ""), 32);
                    int featured = o.optInt("featuredCount", 0);
                    int pop = o.optInt("popularityScore", 0);
                    String avatarSha = o.optString("avatarSha256", "").trim().toLowerCase(Locale.ROOT);
                    if (!CommunityPolicy.isValidSha256(avatarSha)) avatarSha = "";
                    authors.put(id, new Author(id, name, avatar, bio, joinedAt, featured, pop, avatarSha));
                }
            }

            List<IconEntry> icons = new ArrayList<>();
            JSONArray iconsArr = doc.optJSONArray("icons");
            if (iconsArr != null) {
                for (int i = 0; i < iconsArr.length(); i++) {
                    JSONObject o = iconsArr.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "").trim();
                    String style = o.optString("style", "").trim();
                    String authorId = o.optString("authorId", "").trim();
                    String appName = CommunityPolicy.sanitizeAppName(o.optString("appName", ""));
                    String pkg = o.optString("packageName", "").trim();
                    String comp = o.optString("component", "").trim();
                    String iconPath = o.optString("iconPath", "").trim();
                    if (id.isEmpty() || style.isEmpty() || !CommunityPolicy.isSafeRelativeAssetPath(iconPath)) {
                        continue;
                    }
                    Author author = authors.get(authorId);
                    String authorName = CommunityPolicy.sanitizeAuthorName(
                            o.optString("authorName", author != null ? author.name : authorId));
                    if (authorName.isEmpty()) authorName = "创作者";
                    String authorAvatar = author != null ? author.avatarPath : "";
                    String styleLabel = styles.containsKey(style)
                            ? styles.get(style)
                            : CommunityPolicy.sanitizeText(o.optString("styleLabel", style), 24);
                    String approvedAt = CommunityPolicy.sanitizeText(o.optString("approvedAt", ""), 32);
                    int popularity = o.optInt("popularity", 0);
                    boolean featured = o.optBoolean("featured", false);
                    String note = CommunityPolicy.sanitizeNote(o.optString("note", ""));
                    String sha256 = o.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
                    if (!CommunityPolicy.isValidSha256(sha256)) sha256 = "";
                    icons.add(new IconEntry(
                            id, style, styleLabel, authorId, authorName, authorAvatar,
                            appName.isEmpty() ? pkg : appName, pkg, comp, iconPath,
                            approvedAt, popularity, featured, note, sha256));
                }
            }
            return new Catalog(
                    CommunityPolicy.SCHEMA_VERSION, updatedAt, rawBaseUrl, assetBaseUrl,
                    mirrors, styles, authors, icons, fromRemote);
        } catch (JSONException ignored) {
            return null;
        }
    }

    static List<CommunityPolicy.AuthorRank> buildLeaderboard(
            Catalog catalog, String styleFilterOrNull, CommunityPolicy.RankMode mode) {
        if (catalog == null || catalog.icons.isEmpty()) return Collections.emptyList();
        Map<String, List<IconEntry>> byAuthor = new LinkedHashMap<>();
        for (IconEntry icon : catalog.icons) {
            if (styleFilterOrNull != null && !styleFilterOrNull.equals(icon.style)) continue;
            byAuthor.computeIfAbsent(icon.authorId, k -> new ArrayList<>()).add(icon);
        }
        List<CommunityPolicy.AuthorRank> ranks = new ArrayList<>(byAuthor.size());
        for (Map.Entry<String, List<IconEntry>> e : byAuthor.entrySet()) {
            String authorId = e.getKey();
            List<IconEntry> list = e.getValue();
            Author meta = catalog.authors.get(authorId);
            String name = meta != null ? meta.name : list.get(0).authorName;
            String avatar = meta != null ? meta.avatarPath : list.get(0).authorAvatar;
            String bio = meta != null ? meta.bio : "";
            Set<String> styles = new HashSet<>();
            int pop = 0;
            int featured = 0;
            String latest = "";
            for (IconEntry icon : list) {
                styles.add(icon.style);
                pop += icon.popularity;
                if (icon.featured) featured++;
                if (icon.approvedAt.compareTo(latest) > 0) latest = icon.approvedAt;
            }
            if (styleFilterOrNull == null && meta != null && meta.popularityScore > pop) {
                pop = meta.popularityScore;
            }
            ranks.add(new CommunityPolicy.AuthorRank(
                    authorId, name, avatar, bio, list.size(), styles.size(), pop, featured, latest));
        }
        return CommunityPolicy.rankAuthors(ranks, mode);
    }

    static Bitmap loadBitmap(Context ctx, String relPath, int targetPx) {
        if (!CommunityPolicy.isSafeRelativeAssetPath(relPath)) return null;
        int clamped = Math.max(48, Math.min(384, targetPx));
        String cacheKey = relPath + "@" + clamped;
        Bitmap cached = BITMAP_CACHE.get(cacheKey);
        if (cached != null && !cached.isRecycled()) return cached;
        byte[] bytes = loadAssetBytes(ctx, relPath, true);
        if (bytes == null || bytes.length == 0) return null;
        Bitmap decoded = decodeScaled(bytes, clamped);
        if (decoded != null) {
            BITMAP_CACHE.put(cacheKey, decoded);
        }
        return decoded;
    }

    static Bitmap loadFullBitmap(Context ctx, String relPath) {
        if (!CommunityPolicy.isSafeRelativeAssetPath(relPath)) return null;
        byte[] bytes = loadAssetBytes(ctx, relPath, true);
        if (bytes == null || bytes.length == 0) return null;
        return decodeScaled(bytes, 384);
    }

    private static byte[] loadAssetBytes(Context ctx, String relPath, boolean allowRemote) {
        Catalog catalog = activeCatalog;
        String expectedSha = catalog.assetShaByPath.get(relPath);
        if (!CommunityPolicy.isValidSha256(expectedSha)) expectedSha = "";

        File disk = cachedAssetFile(ctx, relPath);
        if (disk.isFile() && disk.length() > 0 && disk.length() <= CommunityPolicy.MAX_REMOTE_IMAGE_BYTES) {
            try (InputStream in = new FileInputStream(disk)) {
                byte[] cached = readLimited(in, CommunityPolicy.MAX_REMOTE_IMAGE_BYTES);
                if (expectedSha.isEmpty() || matchesSha256(cached, expectedSha)) {
                    return cached;
                }
                disk.delete();
            } catch (IOException ignored) {}
        }
        try (InputStream in = ctx.getAssets().open("community/" + relPath)) {
            byte[] bundled = readLimited(in, CommunityPolicy.MAX_REMOTE_IMAGE_BYTES);
            if (expectedSha.isEmpty() || matchesSha256(bundled, expectedSha)) {
                return bundled;
            }
        } catch (IOException ignored) {}
        if (!allowRemote) return null;

        List<UpdatePolicy.Source> candidates = orderCandidates(
                CommunityPolicy.candidateAssetSources(
                        relPath, catalog.rawBaseUrl, catalog.assetBaseUrl, catalog.mirrors));
        for (UpdatePolicy.Source source : candidates) {
            String key = CommunityPolicy.mirrorKey(source);
            byte[] bytes = fetchSourceBytes(source);
            if (bytes != null
                    && bytes.length > 0
                    && decodeBoundsValid(bytes)
                    && (expectedSha.isEmpty() || matchesSha256(bytes, expectedSha))) {
                if (!key.isEmpty()) {
                    preferredMirrorKey = key;
                    BAD_MIRROR_UNTIL_MS.remove(key);
                }
                try {
                    writeAtomic(disk, bytes);
                } catch (IOException ignored) {}
                return bytes;
            }
            if (!key.isEmpty()) {
                BAD_MIRROR_UNTIL_MS.put(key, System.currentTimeMillis() + BAD_MIRROR_TTL_MS);
            }
        }
        return null;
    }

    private static List<UpdatePolicy.Source> orderCandidates(List<UpdatePolicy.Source> candidates) {
        if (candidates.size() <= 1) return candidates;
        long now = System.currentTimeMillis();
        String preferred = preferredMirrorKey;
        List<UpdatePolicy.Source> best = new ArrayList<>();
        List<UpdatePolicy.Source> healthy = new ArrayList<>();
        List<UpdatePolicy.Source> cooled = new ArrayList<>();
        for (UpdatePolicy.Source source : candidates) {
            String key = CommunityPolicy.mirrorKey(source);
            Long until = key.isEmpty() ? null : BAD_MIRROR_UNTIL_MS.get(key);
            if (until != null && until > now) {
                cooled.add(source);
            } else {
                if (until != null) BAD_MIRROR_UNTIL_MS.remove(key);
                if (!preferred.isEmpty() && preferred.equals(key)) {
                    best.add(source);
                } else {
                    healthy.add(source);
                }
            }
        }
        List<UpdatePolicy.Source> ordered = new ArrayList<>(candidates.size());
        ordered.addAll(best);
        ordered.addAll(healthy);
        ordered.addAll(cooled);
        return ordered;
    }

    private static byte[] fetchSourceBytes(UpdatePolicy.Source source) {
        String current = source.url;
        for (int hop = 0; hop <= 3; hop++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(current).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(6000);
                int status = conn.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    if (!source.allowRedirect || hop == 3) return null;
                    String next = UpdatePolicy.resolveSafeRedirect(current, conn.getHeaderField("Location"), false);
                    if (next == null) return null;
                    current = next;
                    continue;
                }
                if (status != 200) return null;
                String ct = conn.getContentType();
                if (ct != null && ct.toLowerCase(Locale.ROOT).contains("text/html")) return null;
                try (InputStream in = conn.getInputStream()) {
                    return readLimited(in, CommunityPolicy.MAX_REMOTE_IMAGE_BYTES);
                }
            } catch (Exception ignored) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static boolean matchesSha256(byte[] data, String expectedHex) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            char[] out = new char[digest.length * 2];
            final char[] hex = "0123456789abcdef".toCharArray();
            for (int i = 0; i < digest.length; i++) {
                int v = digest[i] & 0xFF;
                out[i * 2] = hex[v >>> 4];
                out[i * 2 + 1] = hex[v & 0x0F];
            }
            return expectedHex.equals(new String(out));
        } catch (NoSuchAlgorithmException e) {
            return false;
        }
    }

    private static void clearBadMirrors() {
        BAD_MIRROR_UNTIL_MS.clear();
    }

    private static boolean decodeBoundsValid(byte[] data) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        return opts.outWidth > 0 && opts.outHeight > 0 && opts.outWidth <= 2048 && opts.outHeight <= 2048;
    }

    private static Bitmap decodeScaled(byte[] data, int maxEdge) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap raw = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        if (raw == null) return null;
        int longest = Math.max(raw.getWidth(), raw.getHeight());
        if (longest > maxEdge) {
            float scale = (float) maxEdge / longest;
            int w = Math.max(1, Math.round(raw.getWidth() * scale));
            int h = Math.max(1, Math.round(raw.getHeight() * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(raw, w, h, true);
            if (scaled != raw) raw.recycle();
            return scaled;
        }
        return raw;
    }

    private static byte[] readLimited(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            if (out.size() + n > maxBytes) throw new IOException("数据超出上限");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static void writeAtomic(File target, byte[] data) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("无法创建缓存目录");
        }
        File tmp = new File(parent, target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
        }
        if (target.exists() && !target.delete()) {
            tmp.delete();
            throw new IOException("无法更新缓存文件");
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            throw new IOException("无法替换缓存文件");
        }
    }

    static void clearMemoryCache() {
        BITMAP_CACHE.evictAll();
    }
}
