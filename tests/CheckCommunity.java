package com.alice.toast;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

class CheckCommunity {
    public static void main(String[] args) {
        // Safe relative asset paths
        assert CommunityPolicy.isSafeRelativeAssetPath("icons/toast/abc123_deadbeef.webp");
        assert CommunityPolicy.isSafeRelativeAssetPath("avatars/a1b2c3_12345678.png");
        assert !CommunityPolicy.isSafeRelativeAssetPath("../secret.webp");
        assert !CommunityPolicy.isSafeRelativeAssetPath("icons/toast/../x.webp");
        assert !CommunityPolicy.isSafeRelativeAssetPath("/abs/path.png");
        assert !CommunityPolicy.isSafeRelativeAssetPath("icons\\win.png");
        assert !CommunityPolicy.isSafeRelativeAssetPath("icons//dup.webp");
        assert !CommunityPolicy.isSafeRelativeAssetPath("icons/file.jpg");
        assert !CommunityPolicy.isSafeRelativeAssetPath("");

        // Zip Slip protection
        assert CommunityPolicy.isSafeZipEntryName("icons/0001.png");
        assert CommunityPolicy.isSafeZipEntryName("community-submission.json");
        assert !CommunityPolicy.isSafeZipEntryName("../evil.png");
        assert !CommunityPolicy.isSafeZipEntryName("icons/../../evil.png");
        assert !CommunityPolicy.isSafeZipEntryName("/etc/passwd");
        assert !CommunityPolicy.isSafeZipEntryName("icons\\evil.png");

        // Package validation and filename inference
        assert CommunityPolicy.isValidPackageName("com.tencent.mm");
        assert CommunityPolicy.isValidPackageName("cn.gov.tax.its");
        assert !CommunityPolicy.isValidPackageName("notapkg");
        assert !CommunityPolicy.isValidPackageName("com..bad");
        assert "com.tencent.mm".equals(CommunityPolicy.inferPackageFromFilename("icons/com.tencent.mm.png"));
        assert "com.eg.android.AlipayGphone".equals(
                CommunityPolicy.inferPackageFromFilename("com.eg.android.AlipayGphone.webp"));
        assert CommunityPolicy.inferPackageFromFilename("wechat.png") == null;
        assert CommunityPolicy.inferPackageFromFilename("icons/bad.txt") == null;

        // Sanitization (including C1 and BiDi controls)
        assert "阿吐".equals(CommunityPolicy.sanitizeAuthorName("  阿吐\n\t "));
        assert "ab".equals(CommunityPolicy.sanitizeText("a\u0085\u202E\u2066\u200F\u061C\uFEFFb", 10));
        assert !CommunityPolicy.isSafeZipEntryName("icons/a\u202Eb.png");
        assert !CommunityPolicy.isSafeZipEntryName("icons/a\u009Bb.png");
        assert !CommunityPolicy.isSafeZipEntryName("icons/" + "a".repeat(260) + ".png");
        assert CommunityPolicy.sanitizeAuthorName("a".repeat(40)).length() == CommunityPolicy.MAX_AUTHOR_NAME_LEN;
        assert "creator".equals(CommunityPolicy.safeFileSlug("!!!"));
        assert "alice-123".equals(CommunityPolicy.safeFileSlug("Alice 123"));

        // SHA-256 and base URL validation
        assert CommunityPolicy.isValidSha256("a".repeat(64));
        assert !CommunityPolicy.isValidSha256("A".repeat(64));
        assert !CommunityPolicy.isValidSha256("a".repeat(63));
        assert !CommunityPolicy.isValidSha256("z".repeat(64));
        assert CommunityPolicy.isValidRawBaseUrl("https://raw.githubusercontent.com/Brhiza/tusi-community/main/");
        assert !CommunityPolicy.isValidRawBaseUrl("https://raw.githubusercontent.com/evil/repo/main/");
        assert !CommunityPolicy.isValidRawBaseUrl("https://raw.githubusercontent.com/Brhiza/tusi-community/main/../x/");
        assert !CommunityPolicy.isValidRawBaseUrl("http://raw.githubusercontent.com/Brhiza/tusi-community/main/");
        assert CommunityPolicy.isValidAssetBaseUrl("https://tusi.cc/community/");
        assert CommunityPolicy.isValidAssetBaseUrl("https://download.tusi.cc/community/");
        assert !CommunityPolicy.isValidAssetBaseUrl("https://evil.example/community/");

        // Unified mirror candidate expansion, filtering, deduplication, and fallback ordering
        List<UpdatePolicy.Source> mirrors = Arrays.asList(
                new UpdatePolicy.Source("GH-Proxy", "https://gh-proxy.com/", true),
                new UpdatePolicy.Source("GH-Proxy Dup", "https://gh-proxy.com/", true),
                new UpdatePolicy.Source("Local", "https://127.0.0.1/", true),
                new UpdatePolicy.Source("HttpBad", "http://gh-proxy.org/", true),
                new UpdatePolicy.Source("FastGit", "https://fastgit.cc/", true)
        );
        String rel = "icons/toast/abc123_deadbeef.webp";
        List<UpdatePolicy.Source> sources = CommunityPolicy.candidateAssetSources(
                rel,
                "https://evil.example/repo/main/",
                "https://evil.example/community/",
                mirrors);
        assert sources.size() == 4;
        assert "https://gh-proxy.com/https://raw.githubusercontent.com/Brhiza/tusi-community/main/icons/toast/abc123_deadbeef.webp"
                .equals(sources.get(0).url);
        assert "https://fastgit.cc/https://raw.githubusercontent.com/Brhiza/tusi-community/main/icons/toast/abc123_deadbeef.webp"
                .equals(sources.get(1).url);
        assert "https://tusi.cc/community/icons/toast/abc123_deadbeef.webp".equals(sources.get(2).url);
        assert !sources.get(2).allowRedirect;
        assert "https://raw.githubusercontent.com/Brhiza/tusi-community/main/icons/toast/abc123_deadbeef.webp"
                .equals(sources.get(3).url);
        assert CommunityPolicy.candidateAssetSources("../bad.webp", null, null, Collections.emptyList()).isEmpty();
        assert "https://gh-proxy.com/".equals(CommunityPolicy.mirrorKey(sources.get(0)));
        assert "https://tusi.cc/".equals(CommunityPolicy.mirrorKey(sources.get(2)));
        assert "https://raw.githubusercontent.com/".equals(CommunityPolicy.mirrorKey(sources.get(3)));

        // Dual leaderboard ranking determinism
        List<CommunityPolicy.AuthorRank> authors = Arrays.asList(
                new CommunityPolicy.AuthorRank("a2", "Beta", "", "", 5, 2, 10, 0, "2026-12-20T00:00:00Z"),
                new CommunityPolicy.AuthorRank("a1", "Alpha", "", "", 3, 1, 50, 2, "2026-12-22T00:00:00Z"),
                new CommunityPolicy.AuthorRank("a3", "Gamma", "", "", 5, 2, 10, 1, "2026-12-20T00:00:00Z"),
                new CommunityPolicy.AuthorRank("a4", "Delta", "", "", 5, 3, 5, 0, "2026-12-19T00:00:00Z")
        );

        List<CommunityPolicy.AuthorRank> byContrib =
                CommunityPolicy.rankAuthors(authors, CommunityPolicy.RankMode.CONTRIBUTION);
        assert "a4".equals(byContrib.get(0).authorId); // 5 icons, 3 styles
        assert "a2".equals(byContrib.get(1).authorId); // 5 icons, 2 styles, pop 10, id a2 < a3
        assert "a3".equals(byContrib.get(2).authorId);
        assert "a1".equals(byContrib.get(3).authorId); // 3 icons

        List<CommunityPolicy.AuthorRank> byPop =
                CommunityPolicy.rankAuthors(authors, CommunityPolicy.RankMode.POPULARITY);
        assert "a1".equals(byPop.get(0).authorId); // pop 50
        assert "a3".equals(byPop.get(1).authorId); // pop 10, featured 1
        assert "a2".equals(byPop.get(2).authorId); // pop 10, featured 0
        assert "a4".equals(byPop.get(3).authorId); // pop 5

        // Open-source attribution constants
        assert CommunityPolicy.REPO_URL.startsWith("https://github.com/");
        assert CommunityPolicy.COMMUNITY_REPO_URL.equals("https://github.com/Brhiza/tusi-community");
        assert !CommunityPolicy.COMMUNITY_LICENSE_ID.isEmpty();
        assert !CommunityPolicy.COMMUNITY_LICENSE_SUMMARY.isEmpty();

        System.out.println("CheckCommunity OK");
    }
}
