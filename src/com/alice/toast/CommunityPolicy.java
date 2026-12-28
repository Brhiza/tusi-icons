package com.alice.toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Pure JDK 11 validation, sanitization, path safety, and leaderboard ranking rules for community submissions. */
final class CommunityPolicy {
    static final String[] INDEX_ENDPOINTS = {
        "https://tusi.cc/community/index.json",
        "https://download.tusi.cc/community/index.json",
    };
    static final String ASSET_BASE_URL = "https://tusi.cc/community/";
    static final String REPO_URL = "https://github.com/Brhiza/tusi-icons";
    static final String COMMUNITY_LICENSE_ID = "TOAST-COMMUNITY-ATTRIBUTION-v1";
    static final String COMMUNITY_LICENSE_SUMMARY =
            "本人确认所投稿图标与头像均为原创或已获合法授权，同意作为开源项目 Brhiza/tusi-icons 的社区贡献在公开仓库、吐司图标包客户端与官网（tusi.cc）免费公开分发、署名展示并计入榜单；版权仍归原作者所有，随时可发邮件撤稿。";
    static final int SCHEMA_VERSION = 1;
    static final int MAX_AUTHOR_NAME_LEN = 24;
    static final int MAX_BIO_LEN = 60;
    static final int MAX_NOTE_LEN = 80;
    static final int MAX_APP_NAME_LEN = 40;
    static final int MAX_ZIP_ENTRIES = 100;
    static final int MAX_ICON_BYTES = 5 * 1024 * 1024;
    static final int MAX_ZIP_TOTAL_BYTES = 40 * 1024 * 1024;
    static final int MAX_INDEX_BYTES = 2 * 1024 * 1024;
    static final int MAX_REMOTE_IMAGE_BYTES = 512 * 1024;

    private static final Pattern SAFE_ASSET_PATH =
            Pattern.compile("^[a-z0-9][a-z0-9/_-]{0,120}\\.(webp|png)$");
    private static final Pattern VALID_PACKAGE =
            Pattern.compile("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$");
    private static final Pattern VALID_AUTHOR_ID =
            Pattern.compile("^[a-z0-9][a-z0-9_-]{1,31}$");

    enum RankMode {
        CONTRIBUTION("贡献榜"),
        POPULARITY("热门榜");

        final String label;

        RankMode(String label) {
            this.label = label;
        }
    }

    static final class AuthorRank {
        final String authorId;
        final String name;
        final String avatarPath;
        final String bio;
        final int iconCount;
        final int styleCount;
        final int popularityScore;
        final int featuredCount;
        final String latestApprovedAt;

        AuthorRank(
                String authorId,
                String name,
                String avatarPath,
                String bio,
                int iconCount,
                int styleCount,
                int popularityScore,
                int featuredCount,
                String latestApprovedAt) {
            this.authorId = authorId == null ? "" : authorId;
            this.name = name == null ? "" : name;
            this.avatarPath = avatarPath == null ? "" : avatarPath;
            this.bio = bio == null ? "" : bio;
            this.iconCount = Math.max(0, iconCount);
            this.styleCount = Math.max(0, styleCount);
            this.popularityScore = Math.max(0, popularityScore);
            this.featuredCount = Math.max(0, featuredCount);
            this.latestApprovedAt = latestApprovedAt == null ? "" : latestApprovedAt;
        }
    }

    private CommunityPolicy() {}

    static boolean isSafeRelativeAssetPath(String path) {
        if (path == null || path.isEmpty()) return false;
        if (path.startsWith("/") || path.contains("..") || path.contains("//") || path.contains("\\")) {
            return false;
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x20 || c == 0x7f) return false;
        }
        return SAFE_ASSET_PATH.matcher(path).matches();
    }

    static boolean isSafeZipEntryName(String name) {
        if (name == null || name.isEmpty()) return false;
        if (name.startsWith("/") || name.startsWith("\\") || name.contains("\\")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7f) return false;
        }
        String[] parts = name.split("/", -1);
        for (String part : parts) {
            if ("..".equals(part)) return false;
        }
        return true;
    }

    static boolean isValidPackageName(String pkg) {
        if (pkg == null || pkg.length() > 128) return false;
        return VALID_PACKAGE.matcher(pkg).matches();
    }

    static boolean isValidAuthorId(String id) {
        if (id == null) return false;
        return VALID_AUTHOR_ID.matcher(id).matches();
    }

    static String sanitizeText(String raw, int maxLen) {
        if (raw == null || maxLen <= 0) return "";
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), maxLen));
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                if (c == '\t' || c == '\n' || c == '\r') sb.append(' ');
                continue;
            }
            sb.append(c);
        }
        String trimmed = sb.toString().trim().replaceAll("\\s{2,}", " ");
        if (trimmed.length() <= maxLen) return trimmed;
        return trimmed.substring(0, maxLen).trim();
    }

    static String sanitizeAuthorName(String raw) {
        return sanitizeText(raw, MAX_AUTHOR_NAME_LEN);
    }

    static String sanitizeBio(String raw) {
        return sanitizeText(raw, MAX_BIO_LEN);
    }

    static String sanitizeNote(String raw) {
        return sanitizeText(raw, MAX_NOTE_LEN);
    }

    static String sanitizeAppName(String raw) {
        return sanitizeText(raw, MAX_APP_NAME_LEN);
    }

    static String safeFileSlug(String raw) {
        String cleaned = sanitizeAuthorName(raw).toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                sb.append(c);
            } else if (c == ' ' || c == '.') {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') sb.append('-');
            }
        }
        String out = sb.toString().replaceAll("^-+|-+$", "");
        if (out.isEmpty()) return "creator";
        return out.length() > 24 ? out.substring(0, 24) : out;
    }

    static String inferPackageFromFilename(String filename) {
        if (filename == null || filename.isEmpty()) return null;
        String base = filename.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        String lower = base.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            base = base.substring(0, base.length() - 4);
        } else if (lower.endsWith(".webp")) {
            base = base.substring(0, base.length() - 5);
        } else if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            int dot = base.lastIndexOf('.');
            base = dot > 0 ? base.substring(0, dot) : base;
        } else {
            return null;
        }
        base = base.trim();
        return isValidPackageName(base) ? base : null;
    }

    static List<AuthorRank> rankAuthors(List<AuthorRank> authors, RankMode mode) {
        if (authors == null || authors.isEmpty()) return Collections.emptyList();
        List<AuthorRank> copy = new ArrayList<>(authors);
        RankMode effective = mode == null ? RankMode.CONTRIBUTION : mode;
        Comparator<AuthorRank> cmp;
        if (effective == RankMode.POPULARITY) {
            cmp = Comparator
                    .comparingInt((AuthorRank a) -> a.popularityScore).reversed()
                    .thenComparing(Comparator.comparingInt((AuthorRank a) -> a.featuredCount).reversed())
                    .thenComparing(Comparator.comparingInt((AuthorRank a) -> a.iconCount).reversed())
                    .thenComparing(Comparator.comparing((AuthorRank a) -> a.latestApprovedAt).reversed())
                    .thenComparing(a -> a.authorId);
        } else {
            cmp = Comparator
                    .comparingInt((AuthorRank a) -> a.iconCount).reversed()
                    .thenComparing(Comparator.comparingInt((AuthorRank a) -> a.styleCount).reversed())
                    .thenComparing(Comparator.comparingInt((AuthorRank a) -> a.popularityScore).reversed())
                    .thenComparing(Comparator.comparing((AuthorRank a) -> a.latestApprovedAt).reversed())
                    .thenComparing(a -> a.authorId);
        }
        copy.sort(cmp);
        return Collections.unmodifiableList(copy);
    }
}
