import iconkit.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** JVM regression tests, no Android SDK or artwork required. */
class CheckThemes {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 255) | ((b[off + 1] & 255) << 8);
    }

    private static long u32(byte[] b, int off) {
        return ((long) u16(b, off)) | (((long) u16(b, off + 2)) << 16);
    }

    private static void checkZipBinary(byte[] data, String label) throws IOException {
        int eocd = -1;
        for (int i = data.length - 22; i >= Math.max(0, data.length - 65558); i--) {
            if (u32(data, i) == 0x06054b50L) {
                int comment = u16(data, i + 20);
                if (i + 22 + comment == data.length) {
                    eocd = i;
                    break;
                }
            }
        }
        check(eocd >= 0, label + " 缺少有效 EOCD");
        int count = u16(data, eocd + 10);
        int cdOffset = (int) u32(data, eocd + 16);
        int p = cdOffset;
        Set<String> names = new HashSet<>();
        Set<String> lower = new HashSet<>();
        List<String> all = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            check(u32(data, p) == 0x02014b50L, label + " CD 签名异常");
            int madeBy = u16(data, p + 4);
            check((madeBy >> 8) == 0, label + " 非 DOS/FAT 来源");
            int cdFlags = u16(data, p + 8);
            check((cdFlags & 0x08) == 0, label + " CD 含 Data Descriptor 标志");
            int method = u16(data, p + 10);
            long cdCrc = u32(data, p + 16);
            long cdCsize = u32(data, p + 20);
            long cdUsize = u32(data, p + 24);
            int nameLen = u16(data, p + 28);
            int extraLen = u16(data, p + 30);
            int commentLen = u16(data, p + 32);
            long extAttr = u32(data, p + 38);
            int localOff = (int) u32(data, p + 42);
            String name = new String(data, p + 46, nameLen, StandardCharsets.UTF_8);
            boolean isDir = name.endsWith("/");
            check(extAttr == (isDir ? 0x10L : 0x20L), label + " DOS 属性异常: " + name + " -> " + extAttr);
            check(lower.add(name.toLowerCase(Locale.ROOT)), label + " 存在大小写重名: " + name);
            names.add(name);
            all.add(name);

            // Verify corresponding Local File Header has real CRC & sizes and NO data descriptor.
            check(u32(data, localOff) == 0x04034b50L, label + " LFH 签名异常: " + name);
            int lFlags = u16(data, localOff + 6);
            check((lFlags & 0x08) == 0, label + " LFH 含 Data Descriptor 标志: " + name);
            check(u16(data, localOff + 8) == method, label + " LFH 压缩方法不一致: " + name);
            check(u32(data, localOff + 14) == cdCrc, label + " LFH CRC 不一致: " + name);
            check(u32(data, localOff + 18) == cdCsize, label + " LFH csize 不一致: " + name);
            check(u32(data, localOff + 22) == cdUsize, label + " LFH usize 不一致: " + name);
            if (isDir) {
                check(method == 0 && cdCsize == 0 && cdUsize == 0, label + " 目录条目非 STORED 空目录: " + name);
            } else if (cdUsize > 0) {
                check(cdCrc != 0 && cdCsize > 0, label + " 非空文件头校验或大小为空: " + name);
            }
            p += 46 + nameLen + extraLen + commentLen;
        }
        check(p == eocd, label + " CD 结束偏移不一致");
        // Verify every nested file has explicit parent directory entries.
        for (String name : all) {
            String trimmed = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            int slash = trimmed.indexOf('/');
            while (slash > 0) {
                String parent = trimmed.substring(0, slash + 1);
                check(names.contains(parent), label + " 缺少显式父目录: " + parent + " for " + name);
                slash = trimmed.indexOf('/', slash + 1);
            }
        }
    }

    static Map<String, byte[]> entries(byte[] data, String label) throws Exception {
        checkZipBinary(data, label);
        Map<String, byte[]> result = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry file;
            while ((file = zip.getNextEntry()) != null) {
                byte[] bytes = zip.readAllBytes();
                check(result.put(file.getName(), bytes) == null, "重复条目 " + file.getName());
                if (file.getName().endsWith(".xml")) {
                    DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
                }
            }
        }
        return result;
    }

    private static Document parseXml(byte[] bytes) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    private static String tagText(Element root, String tag) {
        NodeList nodes = root.getElementsByTagName(tag);
        return nodes.getLength() > 0 ? nodes.item(0).getTextContent() : "";
    }

    private static Map<String, String> xmlColorMap(Element root) {
        Map<String, String> out = new LinkedHashMap<>();
        NodeList nodes = root.getElementsByTagName("color");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            String n = el.getAttribute("name");
            if (n != null && !n.isEmpty()) out.put(n, el.getTextContent().trim().toUpperCase(Locale.ROOT));
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        String xml = "<resources><package name='a.b' drawable='first'/>"
                + "<item component='ComponentInfo{c.d/c.d.One}' drawable='one'/>"
                + "<item component='ComponentInfo{c.d/c.d.Two}' drawable='two'/>"
                + "<item component='ComponentInfo{e.f/e.f.DialerActivity}' drawable='dial'/>"
                + "<item component='ComponentInfo{e.f/e.f.ContactsActivity}' drawable='contacts'/></resources>";
        byte[] filter = xml.getBytes(StandardCharsets.UTF_8);
        Set<String> conflicts = new TreeSet<>();
        PackMapping rules = new PackMapping(new ByteArrayInputStream(filter), Map.of("first", "official"),
                Map.of("m.n/.New", "local"), Set.of());
        check(rules.themeIcons(null, conflicts).equals(Map.of("a.b", "official", "m.n", "local")), "themeIcons 行为异常");
        check(conflicts.equals(Set.of("c.d", "e.f")), "themeIcons 冲突集合异常");
        check(rules.themeIcons(Set.of("m.n/.New"), new HashSet<>()).equals(Map.of("m.n", "local")), "themeIcons visible 异常");

        // Verify activity-level rescue on multi-icon packages.
        Set<String> rescueConflicts = new TreeSet<>();
        Map<String, String> rescued = rules.themeEntries(null, true, rescueConflicts);
        check(rescueConflicts.isEmpty(), "支持 Activity 名时不应跳过有精确入口的包: " + rescueConflicts);
        check("one".equals(rescued.get("c.d.One")) && "two".equals(rescued.get("c.d.Two")), "多图包应产出完整 Activity 名");
        check("contacts".equals(rescued.get("e.f")), "多图包单槽兜底应避开拨号入口");
        check("dial".equals(rescued.get("e.f.DialerActivity")), "拨号入口应保留独立 Activity 映射");
        check("local".equals(rescued.get("m.n")) && !rescued.containsKey("m.n.New"),
                "手动自选单图入口只应输出包名、不输出多余启动类: " + rescued);

        // Verify device-only single-icon apps, hidden installed system packages, and shared SDK class protection.
        String devXml = "<resources>"
                + "<item component='ComponentInfo{com.demo.single/com.demo.single.MainActivity}' drawable='ico_single'/>"
                + "<item component='ComponentInfo{com.vivo.hidden/com.vivo.hidden.MainEmptyActivity}' drawable='ico_hidden'/>"
                + "<item component='ComponentInfo{com.game.a/com.unity3d.player.UnityPlayerActivity}' drawable='ico_game_a'/>"
                + "<item component='ComponentInfo{com.game.b/com.unity3d.player.UnityPlayerActivity}' drawable='ico_game_b'/>"
                + "</resources>";
        Set<String> devVisible = Set.of(
                "com.demo.single/com.demo.single.MainActivity",
                "com.game.a/com.unity3d.player.UnityPlayerActivity",
                "com.game.b/com.unity3d.player.UnityPlayerActivity");
        Set<String> devInstalled = Set.of(
                "com.demo.single",
                "com.vivo.hidden",
                "com.game.a",
                "com.game.b");
        PackMapping devRules = new PackMapping(
                new ByteArrayInputStream(devXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), devVisible);
        Map<String, String> devResolved = devRules.themeEntries(devVisible, devInstalled, true, new TreeSet<>());
        LinkedHashMap<String, String> devDeduped = ThemeVendorRules.deduplicateDeviceEntries(
                ThemeArchive.Format.ITZ, devResolved, devVisible, devInstalled);
        check("ico_single".equals(devDeduped.get("com.demo.single"))
                && !devDeduped.containsKey("com.demo.single.MainActivity"),
                "仅本机单图应用只应输出包名、不输出多余启动类: " + devDeduped);
        check("ico_hidden".equals(devDeduped.get("com.vivo.hidden"))
                && !devDeduped.containsKey("com.vivo.hidden.MainEmptyActivity"),
                "已安装的隐藏系统单图包只应输出包名、不输出多余启动类: " + devDeduped);
        check("ico_game_a".equals(devDeduped.get("com.game.a"))
                && "ico_game_b".equals(devDeduped.get("com.game.b"))
                && !devDeduped.containsKey("com.unity3d.player.UnityPlayerActivity"),
                "跨应用撞名的通用 SDK 启动类不应输出: " + devDeduped);

        Set<String> noRescueConflicts = new TreeSet<>();
        Map<String, String> pkgOnly = rules.themeEntries(null, false, noRescueConflicts);
        check(noRescueConflicts.equals(Set.of("c.d", "e.f")) && !pkgOnly.containsKey("c.d.One"), "不支持 Activity 名时应保持包级跳过");

        // Verify cross-package shared Activity rescue & dialer-package fallback preference.
        String sharedXml = "<resources>"
                + "<item component='ComponentInfo{com.android.contacts/com.android.contacts.activities.DialtactsActivity}' drawable='dial'/>"
                + "<item component='ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}' drawable='contacts'/>"
                + "<item component='ComponentInfo{com.huawei.contacts/com.android.contacts.activities.DialtactsActivity}' drawable='dial'/>"
                + "<item component='ComponentInfo{com.huawei.contacts/com.android.contacts.activities.PeopleActivity}' drawable='contacts'/>"
                + "<item component='ComponentInfo{com.hihonor.contacts/com.android.contacts.activities.DialtactsActivity}' drawable='dial'/>"
                + "<item component='ComponentInfo{com.hihonor.contacts/com.android.contacts.activities.PeopleActivity}' drawable='contacts'/>"
                + "<item component='ComponentInfo{com.android.dialer/com.android.dialer.DialtactsActivity}' drawable='dial'/>"
                + "<item component='ComponentInfo{com.android.dialer/com.android.contacts.activities.PeopleActivity}' drawable='contacts'/>"
                + "</resources>";
        PackMapping sharedRules = new PackMapping(
                new ByteArrayInputStream(sharedXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), Set.of());
        Set<String> sharedConflicts = new TreeSet<>();
        Map<String, String> sharedRescued = sharedRules.themeEntries(null, true, sharedConflicts);
        check(sharedConflicts.isEmpty(), "跨包共享 Activity 不应丢包: " + sharedConflicts);
        check("contacts".equals(sharedRescued.get("com.huawei.contacts")), "com.huawei.contacts 应保留联系人兜底");
        check("contacts".equals(sharedRescued.get("com.hihonor.contacts")), "com.hihonor.contacts 应保留联系人兜底");
        check("dial".equals(sharedRescued.get("com.android.dialer")), "拨号包兜底应优先电话图标");

        // Verify cross-package shared SplashActivity protection (even with manual override or unadapted siblings).
        String dragonXml = "<resources>"
                + "<item component='ComponentInfo{com.dragon.read/com.dragon.read.pages.splash.SplashActivity}' drawable='icon4d69d827'/>"
                + "<item component='ComponentInfo{com.phoenix.read/com.dragon.read.pages.splash.SplashActivity}' drawable='cn_hongguo'/>"
                + "<item component='ComponentInfo{com.kylin.read/com.dragon.read.pages.splash.SplashActivity}' drawable='toast_red_comic'/>"
                + "<item component='ComponentInfo{com.solo.app/com.solo.app.MainActivity}' drawable='ico_solo'/>"
                + "</resources>";
        Set<String> dragonVisible = Set.of(
                "com.dragon.read/com.dragon.read.pages.splash.SplashActivity",
                "com.phoenix.read/com.dragon.read.pages.splash.SplashActivity",
                "com.kylin.read/com.dragon.read.pages.splash.SplashActivity",
                "com.solo.app/com.solo.app.MainActivity");
        PackMapping dragonRules = new PackMapping(
                new ByteArrayInputStream(dragonXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(),
                Map.of("com.dragon.read/com.dragon.read.pages.splash.SplashActivity", "custom_fanqie"),
                dragonVisible);
        Map<String, String> dragonRes = dragonRules.themeEntries(dragonVisible, true, new TreeSet<>());
        check("custom_fanqie".equals(dragonRes.get("com.dragon.read"))
                && "cn_hongguo".equals(dragonRes.get("com.phoenix.read"))
                && "toast_red_comic".equals(dragonRes.get("com.kylin.read"))
                && !dragonRes.containsKey("com.dragon.read.pages.splash.SplashActivity"),
                "共享 SplashActivity 在手选覆盖时仍绝不能输出类名键: " + dragonRes);
        check("ico_solo".equals(dragonRes.get("com.solo.app"))
                && !dragonRes.containsKey("com.solo.app.MainActivity"),
                "普通单图应用只应输出包名、不输出多余启动类: " + dragonRes);
        check(dragonRules.isActivityClassUsedByOtherPackage("com.dragon.read", "com.dragon.read.pages.splash.SplashActivity")
                && dragonRules.isActivityClassUsedByOtherPackage("com.other.pkg", "com.dragon.read.pages.splash.SplashActivity")
                && !dragonRules.isActivityClassUsedByOtherPackage("com.solo.app", "com.solo.app.MainActivity"),
                "isActivityClassUsedByOtherPackage 判定异常");

        String sparseDragonXml = "<resources>"
                + "<item component='ComponentInfo{com.dragon.read/com.dragon.read.pages.splash.SplashActivity}' drawable='icon4d69d827'/>"
                + "</resources>";
        PackMapping sparseDragonRules = new PackMapping(
                new ByteArrayInputStream(sparseDragonXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), dragonVisible);
        Map<String, String> sparseDevRes = sparseDragonRules.themeEntries(dragonVisible, true, new TreeSet<>());
        Map<String, String> sparseFullRes = sparseDragonRules.themeEntries(null, true, new TreeSet<>());
        check("icon4d69d827".equals(sparseDevRes.get("com.dragon.read"))
                && !sparseDevRes.containsKey("com.dragon.read.pages.splash.SplashActivity"),
                "稀疏表本机模式不应输出与未适配兄弟包共享的启动类: " + sparseDevRes);
        check("icon4d69d827".equals(sparseFullRes.get("com.dragon.read"))
                && !sparseFullRes.containsKey("com.dragon.read.pages.splash.SplashActivity"),
                "稀疏表全量模式不应输出与 installed 未适配兄弟包共享的启动类: " + sparseFullRes);
        check(sparseDragonRules.isActivityClassUsedByOtherPackage("com.dragon.read", "com.dragon.read.pages.splash.SplashActivity")
                && sparseDragonRules.isActivityClassUsedByOtherPackage("com.phoenix.read", "com.dragon.read.pages.splash.SplashActivity"),
                "稀疏表应识别 installed 未适配兄弟包共享启动类");

        String multiConflictXml = "<resources>"
                + "<item component='ComponentInfo{com.demo.multi/com.dragon.read.pages.splash.SplashActivity}' drawable='ico_m1'/>"
                + "<item component='ComponentInfo{com.demo.multi/com.demo.multi.AltActivity}' drawable='ico_m2'/>"
                + "<item component='ComponentInfo{com.phoenix.read/com.dragon.read.pages.splash.SplashActivity}' drawable='cn_hongguo'/>"
                + "</resources>";
        PackMapping multiConflictRules = new PackMapping(
                new ByteArrayInputStream(multiConflictXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), Set.of());
        Map<String, String> multiConflictRes = multiConflictRules.themeEntries(null, true, new TreeSet<>());
        check(!multiConflictRes.containsKey("com.dragon.read.pages.splash.SplashActivity")
                && "ico_m2".equals(multiConflictRes.get("com.demo.multi.AltActivity"))
                && "ico_m1".equals(multiConflictRes.get("com.demo.multi"))
                && "cn_hongguo".equals(multiConflictRes.get("com.phoenix.read")),
                "多图包跨包冲突启动类不应输出，应保留包级兜底与独享启动类: " + multiConflictRes);

        // Verify cross-namespace hijack guard, short/obfuscated class filter, and sparse SDK prefix filter.
        String nsXml = "<resources>"
                + "<item component='ComponentInfo{com.dragon.read/com.dragon.read.pages.splash.SplashActivity}' drawable='icon4d69d827'/>"
                + "<item component='ComponentInfo{com.xs.fm.lite/com.dragon.read.pages.splash.MainFragmentActivityAliasV1}' drawable='toast_new02'/>"
                + "<item component='ComponentInfo{com.UCMobile/com.UCMobile.main.UCMobile}' drawable='icon34c816c3'/>"
                + "<item component='ComponentInfo{com.ucmobile.lite/com.UCMobile.main.Activity18thLaunch}' drawable='rank_b2eee66150'/>"
                + "<item component='ComponentInfo{org.telegram.messenger/org.telegram.messenger.DefaultIcon}' drawable='icon5bda38a0'/>"
                + "<item component='ComponentInfo{nu.gpu.nagram/org.telegram.messenger.BlueIcon}' drawable='os_nagram'/>"
                + "<item component='ComponentInfo{com.android.camera/com.android.camera.CameraActivity}' drawable='iconf7872952'/>"
                + "<item component='ComponentInfo{com.tencent.zebra/com.android.camera.splash.SplashActivity}' drawable='icone11a0c68'/>"
                + "<item component='ComponentInfo{com.topjohnwu.magisk/a.c}' drawable='icond7cdfaa1'/>"
                + "<item component='ComponentInfo{com.miui.newmidrive/wu}' drawable='icone5367e3b'/>"
                + "<item component='ComponentInfo{com.reddit.frontpage/launcher.default}' drawable='icon1d297775'/>"
                + "<item component='ComponentInfo{com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.LaunchActivity}' drawable='icondd7cdd81'/>"
                + "<item component='ComponentInfo{com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity}' drawable='icondd7cdd81'/>"
                + "</resources>";
        Set<String> nsVisible = Set.of(
                "com.dragon.read/com.dragon.read.pages.splash.SplashActivity",
                "com.xs.fm.lite/com.dragon.read.pages.splash.MainFragmentActivityAliasV1",
                "com.UCMobile/com.UCMobile.main.UCMobile",
                "com.ucmobile.lite/com.UCMobile.main.Activity18thLaunch",
                "org.telegram.messenger/org.telegram.messenger.DefaultIcon",
                "nu.gpu.nagram/org.telegram.messenger.BlueIcon",
                "com.android.camera/com.android.camera.CameraActivity",
                "com.tencent.zebra/com.android.camera.splash.SplashActivity",
                "com.topjohnwu.magisk/a.c",
                "com.miui.newmidrive/wu",
                "com.reddit.frontpage/launcher.default",
                "com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.LaunchActivity");
        PackMapping nsRules = new PackMapping(
                new ByteArrayInputStream(nsXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), nsVisible);
        Map<String, String> nsRes = nsRules.themeEntries(nsVisible, true, new TreeSet<>());
        check("toast_new02".equals(nsRes.get("com.xs.fm.lite"))
                && !nsRes.containsKey("com.dragon.read.pages.splash.MainFragmentActivityAliasV1")
                && "rank_b2eee66150".equals(nsRes.get("com.ucmobile.lite"))
                && !nsRes.containsKey("com.UCMobile.main.Activity18thLaunch")
                && "os_nagram".equals(nsRes.get("nu.gpu.nagram"))
                && !nsRes.containsKey("org.telegram.messenger.BlueIcon")
                && "icone11a0c68".equals(nsRes.get("com.tencent.zebra"))
                && !nsRes.containsKey("com.android.camera.splash.SplashActivity"),
                "跨命名空间劫持启动类不应输出，包级映射应保留: " + nsRes);
        check("icond7cdfaa1".equals(nsRes.get("com.topjohnwu.magisk"))
                && !nsRes.containsKey("a.c")
                && "icone5367e3b".equals(nsRes.get("com.miui.newmidrive"))
                && !nsRes.containsKey("wu")
                && "icon1d297775".equals(nsRes.get("com.reddit.frontpage"))
                && !nsRes.containsKey("launcher.default"),
                "短/混淆启动类不应输出为独立类名键: " + nsRes);
        check("icondd7cdd81".equals(nsRes.get("com.byd.aeri.caranywhere"))
                && !nsRes.containsKey("com.byd.aeri.splash.module_splash.activity.LaunchActivity")
                && !nsRes.containsKey("com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity"),
                "单图标多别名应用只应输出包名、不输出多余启动类: " + nsRes);
        check(nsRules.isActivityClassUsedByOtherPackage("com.ucmobile.lite", "com.UCMobile.main.Activity18thLaunch")
                && nsRules.isActivityClassUsedByOtherPackage("nu.gpu.nagram", "org.telegram.messenger.BlueIcon")
                && nsRules.isActivityClassUsedByOtherPackage("com.topjohnwu.magisk", "a.c")
                && nsRules.isActivityClassUsedByOtherPackage("com.solo.game", "com.unity3d.player.UnityPlayerActivity")
                && !nsRules.isActivityClassUsedByOtherPackage("com.byd.aeri.caranywhere", "com.byd.aeri.splash.module_splash.activity.LaunchActivity"),
                "isActivityClassUsedByOtherPackage 跨命名空间/短类名/SDK 判定异常");

        String singleSdkXml = "<resources>"
                + "<item component='ComponentInfo{com.game.a/com.unity3d.player.UnityPlayerActivity}' drawable='ico_ga'/>"
                + "<item component='ComponentInfo{com.dragon.read/com.dragon.read.pages.splash.SplashActivity}' drawable='icon4d69d827'/>"
                + "</resources>";
        Set<String> singleSdkVis = Set.of(
                "com.game.a/com.unity3d.player.UnityPlayerActivity",
                "com.dragon.read/com.dragon.read.pages.splash.SplashActivity");
        PackMapping singleSdkRules = new PackMapping(
                new ByteArrayInputStream(singleSdkXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), singleSdkVis);
        Map<String, String> singleSdkRes = singleSdkRules.themeEntries(singleSdkVis, true, new TreeSet<>());
        check("ico_ga".equals(singleSdkRes.get("com.game.a"))
                && !singleSdkRes.containsKey("com.unity3d.player.UnityPlayerActivity")
                && "icon4d69d827".equals(singleSdkRes.get("com.dragon.read"))
                && !singleSdkRes.containsKey("com.dragon.read.pages.splash.SplashActivity"),
                "稀疏单包共享 SDK/引擎前缀启动类不应输出: " + singleSdkRes);

        // Verify Douyin + DouShengSheng (aweme SplashActivity) stay isolated under manual override & sparse tables,
        // and verify ThemeArchive.write drops shared SDK activity keys as the final safety net.
        String awemeXml = "<resources>"
                + "<item component='ComponentInfo{com.ss.android.ugc.aweme/com.ss.android.ugc.aweme.splash.SplashActivity}' drawable='cn_douyin'/>"
                + "<item component='ComponentInfo{com.ss.android.ugc.lifeservices/com.ss.android.ugc.aweme.splash.SplashActivity}' drawable='icon5e408534'/>"
                + "</resources>";
        Set<String> awemeVis = Set.of(
                "com.ss.android.ugc.aweme/com.ss.android.ugc.aweme.splash.SplashActivity",
                "com.ss.android.ugc.lifeservices/com.ss.android.ugc.aweme.splash.SplashActivity");
        PackMapping awemeRules = new PackMapping(
                new ByteArrayInputStream(awemeXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(),
                Map.of("com.ss.android.ugc.aweme/com.ss.android.ugc.aweme.splash.SplashActivity", "custom_douyin"),
                awemeVis);
        Map<String, String> awemeRes = awemeRules.themeEntries(awemeVis, true, new TreeSet<>());
        check("custom_douyin".equals(awemeRes.get("com.ss.android.ugc.aweme"))
                && "icon5e408534".equals(awemeRes.get("com.ss.android.ugc.lifeservices"))
                && !awemeRes.containsKey("com.ss.android.ugc.aweme.splash.SplashActivity"),
                "抖音与抖省省共享 SplashActivity 在手选覆盖下仍绝不能输出类名键: " + awemeRes);

        Map<String, String> guardInput = new LinkedHashMap<>();
        guardInput.put("com.ss.android.ugc.aweme", "douyin");
        guardInput.put("com.ss.android.ugc.lifeservices", "dss");
        guardInput.put("io.legado.app.release", "legado");
        guardInput.put("io.legado.app.Archive", "legado");
        guardInput.put("com.alice.toast.sugar", "sugar");
        guardInput.put("com.follow.clash.dev", "clash");
        guardInput.put("com.sinyee.babybus.world", "babybus");
        guardInput.put("io.dcloud.H514D19D6", "dcloud");
        guardInput.put("org.chromium.webapk.a05fa3d75fbd3c674_v2", "webapk");
        guardInput.put("com.chaozh.iReader.dj", "ireader");
        guardInput.put("com.ss.android.ugc.aweme.splash.SplashActivity", "douyin");
        guardInput.put("com.dragon.read.pages.splash.SplashActivity", "fanqie");
        guardInput.put("com.unity3d.player.UnityPlayerActivity", "game");
        guardInput.put("io.legado.app.ui.welcome.WelcomeActivity", "legado");
        guardInput.put("com.alice.toast.MainActivity", "self");
        guardInput.put("io.dcloud.PandoraEntry", "dcloud");
        guardInput.put("org.chromium.webapk.shell_apk.MainActivity", "webapk");
        guardInput.put("com.chaozh.iReader.ui.activity.WelcomeActivity", "ireader");
        guardInput.put("android.app.AppDetailsActivity", "details");
        ThemeArchive.Renderer guardRenderer = new ThemeArchive.Renderer() {
            @Override public void icon(String key, OutputStream out) throws IOException {
                out.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
            }
            @Override public void preview(int offset, int cols, int rows, int w, int h, boolean png, OutputStream out) throws IOException {
                out.write(new byte[]{9, 10, 11, 12});
            }
        };
        ByteArrayOutputStream itzGuardOut = new ByteArrayOutputStream();
        ThemeArchive.write(itzGuardOut, ThemeArchive.Format.ITZ, "Guard", "Guard", "Brhiza", "1.0.0", guardInput, guardRenderer, null);
        Set<String> itzGuardNames = entries(itzGuardOut.toByteArray(), "ITZ_GUARD").keySet();
        for (String pkg : new String[]{
                "com.ss.android.ugc.aweme", "com.ss.android.ugc.lifeservices",
                "io.legado.app.release", "io.legado.app.Archive", "com.alice.toast.sugar",
                "com.follow.clash.dev", "com.sinyee.babybus.world", "io.dcloud.H514D19D6",
                "org.chromium.webapk.a05fa3d75fbd3c674_v2", "com.chaozh.iReader.dj"}) {
            check(itzGuardNames.contains("icons/" + pkg + ".png"), "ThemeArchive.write ITZ 误删包名: " + pkg);
        }
        for (String cls : new String[]{
                "com.ss.android.ugc.aweme.splash.SplashActivity",
                "com.dragon.read.pages.splash.SplashActivity",
                "com.unity3d.player.UnityPlayerActivity",
                "io.legado.app.ui.welcome.WelcomeActivity",
                "com.alice.toast.MainActivity",
                "io.dcloud.PandoraEntry",
                "org.chromium.webapk.shell_apk.MainActivity",
                "com.chaozh.iReader.ui.activity.WelcomeActivity",
                "android.app.AppDetailsActivity"}) {
            check(!itzGuardNames.contains("icons/" + cls + ".png"), "ThemeArchive.write ITZ 兜底未拦截共享 SDK/引擎类名: " + cls);
        }
        ByteArrayOutputStream mtzGuardOut = new ByteArrayOutputStream();
        ThemeArchive.write(mtzGuardOut, ThemeArchive.Format.MTZ, "Guard", "Guard", "Brhiza", "1.0.0", guardInput, guardRenderer, null);
        Map<String, byte[]> mtzGuardOuter = entries(mtzGuardOut.toByteArray(), "MTZ_GUARD_OUTER");
        check(mtzGuardOuter.containsKey("icons"), "MTZ 缺少 icons");
        Set<String> mtzGuardIcons = entries(mtzGuardOuter.get("icons"), "MTZ_GUARD_ICONS").keySet();
        for (String pkg : new String[]{
                "com.ss.android.ugc.aweme", "com.ss.android.ugc.lifeservices",
                "io.legado.app.release", "io.legado.app.Archive", "com.alice.toast.sugar",
                "com.follow.clash.dev", "com.sinyee.babybus.world", "io.dcloud.H514D19D6",
                "org.chromium.webapk.a05fa3d75fbd3c674_v2", "com.chaozh.iReader.dj"}) {
            check(mtzGuardIcons.contains("res/drawable-xxhdpi/" + pkg + ".png"), "ThemeArchive.write MTZ 误删包名: " + pkg);
        }
        for (String cls : new String[]{
                "com.ss.android.ugc.aweme.splash.SplashActivity",
                "com.dragon.read.pages.splash.SplashActivity",
                "com.unity3d.player.UnityPlayerActivity",
                "io.legado.app.ui.welcome.WelcomeActivity",
                "com.alice.toast.MainActivity",
                "io.dcloud.PandoraEntry",
                "org.chromium.webapk.shell_apk.MainActivity",
                "com.chaozh.iReader.ui.activity.WelcomeActivity",
                "android.app.AppDetailsActivity"}) {
            check(!mtzGuardIcons.contains("res/drawable-xxhdpi/" + cls + ".png"), "ThemeArchive.write MTZ 兜底未拦截共享 SDK/引擎类名: " + cls);
        }
        Map<String, String> protectedInput = new LinkedHashMap<>();
        protectedInput.put("com.unity3d.player.custompkg", "custom");
        protectedInput.put("com.unity3d.player.UnityPlayerActivity", "game");
        ByteArrayOutputStream protOut = new ByteArrayOutputStream();
        ThemeArchive.write(protOut, ThemeArchive.Format.ITZ, "Prot", "Prot", "Brhiza", "1.0.0",
                ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, protectedInput, guardRenderer, null,
                null, false, false, false, false, true, 17, Set.of("com.unity3d.player.custompkg"));
        Set<String> protNames = entries(protOut.toByteArray(), "ITZ_PROTECTED").keySet();
        check(protNames.contains("icons/com.unity3d.player.custompkg.png")
                && !protNames.contains("icons/com.unity3d.player.UnityPlayerActivity.png"),
                "protectedPackages 结构豁免异常: " + protNames);

        // Verify camera packet shortcut never steals package-level fallback from stock camera.
        String cameraPacketXml = "<resources>"
                + "<item component='ComponentInfo{com.android.camera/com.android.camera.packet.CameraPacketShortcutActivity}' drawable='app_vivo_camera_packet'/>"
                + "<item component='ComponentInfo{com.android.camera/com.android.camera.CameraActivity}' drawable='iconf7872952'/>"
                + "</resources>";
        PackMapping cameraRules = new PackMapping(
                new ByteArrayInputStream(cameraPacketXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), Set.of());
        Set<String> cameraConflicts = new TreeSet<>();
        Map<String, String> cameraRescued = cameraRules.themeEntries(null, true, cameraConflicts);
        check(cameraConflicts.isEmpty(), "com.android.camera 多入口救回不应丢包: " + cameraConflicts);
        check("iconf7872952".equals(cameraRescued.get("com.android.camera")),
                "com.android.camera 包级兜底应保持主相机而非镜头包: " + cameraRescued);
        check("app_vivo_camera_packet".equals(cameraRescued.get("com.android.camera.packet.CameraPacketShortcutActivity")),
                "CameraPacketShortcutActivity 应独立映射 app_vivo_camera_packet: " + cameraRescued);
        LinkedHashMap<String, String> vivoPacketSupp = ThemeArchive.supplementSystemSlots(
                ThemeArchive.Format.ITZ,
                Map.of("com.android.camera", "iconf7872952"),
                id -> ("app_vivo_camera_packet".equals(id) || "iconf7872952".equals(id)) ? id : null,
                Set.of("com.android.camera"));
        check("app_vivo_camera_packet".equals(vivoPacketSupp.get("com.android.camera.packet.CameraPacketActivity"))
                && "app_vivo_camera_packet".equals(vivoPacketSupp.get("com.android.camera.packet.CameraPacketShortcutActivity"))
                && "iconf7872952".equals(vivoPacketSupp.get("com.android.camera")),
                "ITZ 兜底应把镜头包映射到 app_vivo_camera_packet 且保留主相机: " + vivoPacketSupp);

        // Manual override compatibility.
        PackMapping manual = new PackMapping(new ByteArrayInputStream(filter), Map.of("first", "official"),
                Map.of("a.b/.A", "override", "c.d/.One", "x", "c.d/.Two", "y"), Set.of());
        check(manual.themeIcons(null, new HashSet<>()).equals(Map.of("a.b", "override")), "manual themeIcons 异常");

        ThemeArchive.Renderer renderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException {
                out.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
            }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException {
                out.write(new byte[]{9, 10, 11, 12});
            }
            public void wallpaper(int w, int h, boolean lock, boolean png, OutputStream out) throws IOException {
                out.write(new byte[]{13, 14, 15, 16});
            }
        };
        check(ThemeArchive.Format.ITZ.canvas() == 240 && ThemeArchive.Format.ITZ.inset() == 14, "ITZ 画布异常");
        check(ThemeArchive.Format.ITZ_COMPAT.canvas() == 192 && ThemeArchive.Format.ITZ_COMPAT.inset() == 0, "ITZ_COMPAT 画布异常");
        check(ThemeArchive.Format.MTZ.canvas() == 224 && ThemeArchive.Format.MTZ.supportsActivityNames(), "MTZ 参数异常");
        check(ThemeArchive.Format.MAGISK.canvas() == 224 && ThemeArchive.Format.MAGISK.inset() == 0
                && ThemeArchive.Format.MAGISK.magisk() && ThemeArchive.Format.MAGISK.supportsActivityNames(), "MAGISK 参数异常");
        check(ThemeArchive.Format.MAGISK_VIVO.canvas() == 240 && ThemeArchive.Format.MAGISK_VIVO.inset() == 14
                && ThemeArchive.Format.MAGISK_VIVO.magisk() && ThemeArchive.Format.MAGISK_VIVO.supportsActivityNames(), "MAGISK_VIVO 参数异常");
        check(iconkit.ThemeVendorRules.plateInset(ThemeArchive.Format.ITZ) == 8
                && iconkit.ThemeVendorRules.plateInset(ThemeArchive.Format.MAGISK_VIVO) == 8
                && iconkit.ThemeVendorRules.plateInset(ThemeArchive.Format.HNT) == 10
                && iconkit.ThemeVendorRules.plateInset(ThemeArchive.Format.HWT) == 0
                && iconkit.ThemeVendorRules.plateInset(ThemeArchive.Format.MTZ) == 0
                && iconkit.ThemeVendorRules.plateInset(ThemeArchive.Format.COLOR) == 0,
                "plateInset 异常");
        check(iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.ITZ, null) == 212
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.ITZ, "toast") == 218
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.ITZ, "sugar") == 218
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.ITZ, "glass") == 218
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.MAGISK_VIVO, "sugar") == 218
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.ITZ_COMPAT, null) == 182
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.ITZ_COMPAT, "toast") == 187
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.ITZ_COMPAT, "sugar") == 187
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.MTZ, null) == 212
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.MTZ, "toast") == 218
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.MTZ, "sugar") == 218
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.HNT, null) == 174
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.HNT, "toast") == 179
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.HNT, "sugar") == 179
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.HWT, null) == 182
                && iconkit.ThemeVendorRules.packDrawSide(ThemeArchive.Format.COLOR, "sugar") == 187,
                "packDrawSide 归一化尺寸异常");
        check(!ThemeArchive.Format.COLOR.supportsActivityNames() && !ThemeArchive.Format.ZIP.supportsActivityNames(),
                "COLOR/ZIP 不应启用 Activity 名导出");
        check(ThemeArchive.Format.HNT.maxBytes() == 96L * 1024 * 1024, "HNT 体积上限异常");
        check(ThemeArchive.Format.HWT.maxBytes() == 192L * 1024 * 1024, "HWT 体积上限异常");
        check(ThemeArchive.Format.ITZ.maxIcons() == 2000, "ITZ 数量上限异常");

        // Verify Huawei/Honor ASCII filenames (no hyphens or non-ASCII characters).
        check(ThemeArchive.suggestedFileName("toast-light", ThemeArchive.Format.HWT).matches("^[A-Za-z0-9_]+\\.hwt$"),
                "HWT 文件名须为纯 ASCII 下划线");
        check(ThemeArchive.suggestedFileName("吐司-玻璃", ThemeArchive.Format.HNT).matches("^[A-Za-z0-9_]+\\.hnt$"),
                "HNT 文件名须为纯 ASCII 下划线");
        check("toast-240.itz".equals(ThemeArchive.suggestedFileName("toast", ThemeArchive.Format.ITZ)), "ITZ 文件名异常");
        check("toast-192.itz".equals(ThemeArchive.suggestedFileName("toast", ThemeArchive.Format.ITZ_COMPAT)), "ITZ_COMPAT 文件名异常");
        check("toast-magisk.zip".equals(ThemeArchive.suggestedFileName("toast", ThemeArchive.Format.MAGISK)), "MAGISK 文件名异常");

        // Verify vendor alias expansion rules (HyperOS 18, Huawei/Honor, vivo, ColorOS).
        Map<String, String> hyperSrc = new LinkedHashMap<>();
        hyperSrc.put("com.android.contacts.activities.TwelveKeyDialer", "dial");
        hyperSrc.put("com.android.contacts", "contacts");
        hyperSrc.put("com.miui.weather2", "weather");
        hyperSrc.put("com.miui.gallery", "gallery");
        hyperSrc.put("com.android.gallery3d", "gallery3d");
        hyperSrc.put("com.xiaomi.market", "market");
        hyperSrc.put("com.wali.miui.networkassistant", "net");
        hyperSrc.put("com.xiaomi.scanner", "scan");
        hyperSrc.put("com.miui.calculator", "calc");
        hyperSrc.put("com.xiaomi.misettings", "settings");
        hyperSrc.put("com.miui.themestore", "theme");
        hyperSrc.put("com.miui.securitymanager", "sec");
        hyperSrc.put("com.android.browser", "browser");
        hyperSrc.put("com.android.providers.downloads.ui", "dl");
        hyperSrc.put("com.android.calendar", "cal");
        hyperSrc.put("com.miui.supermarket", "explicit_market");
        LinkedHashMap<String, String> mtzExpanded = ThemeArchive.expandAliases(ThemeArchive.Format.MTZ, hyperSrc);
        check(mtzExpanded.size() == 41, "HyperOS 应补齐 25 个缺失别名（含 com.xiaomi.calendar 与 OS4 v17/安全中心扫描别名）并保留显式映射，实际 " + mtzExpanded.size());
        check("explicit_market".equals(mtzExpanded.get("com.miui.supermarket")), "已有显式别名不应被覆盖");
        check("weather".equals(mtzExpanded.get("com.miui.weather"))
                && "sec".equals(mtzExpanded.get("com.miui.securitycenter"))
                && "sec".equals(mtzExpanded.get("com.miui.securitycenter.Main"))
                && "sec".equals(mtzExpanded.get("com.miui.securitycenter.MainActivity"))
                && "sec".equals(mtzExpanded.get("com.miui.securityscan.MainActivity"))
                && "theme".equals(mtzExpanded.get("com.miui.thememanagerstore.ThemeResourceTabActivity"))
                && "settings".equals(mtzExpanded.get("com.android.settings.wifi.WifiProvider"))
                && "dial".equals(mtzExpanded.get("com.android.phone"))
                && "dial".equals(mtzExpanded.get("com.android.providers.contacts.CallLogProvider"))
                && "contacts".equals(mtzExpanded.get("com.android.providers.contacts"))
                && "browser".equals(mtzExpanded.get("com.mi.globalbrowser"))
                && "browser".equals(mtzExpanded.get("com.miui.browser"))
                && "dl".equals(mtzExpanded.get("com.android.providers.downloads"))
                && "cal".equals(mtzExpanded.get("com.android.providers.calendar"))
                && "cal".equals(mtzExpanded.get("com.xiaomi.calendar")),
                "HyperOS 别名映射错误");
        LinkedHashMap<String, String> themeRev = ThemeArchive.expandAliases(
                ThemeArchive.Format.MTZ, Map.of("com.android.thememanager", "theme_fb"));
        check("theme_fb".equals(themeRev.get("com.miui.themestore")), "com.android.thememanager 应反向补齐 com.miui.themestore");
        check(ThemeArchive.expandAliases(ThemeArchive.Format.MTZ, mtzExpanded).equals(mtzExpanded), "HyperOS 别名扩展须幂等");
        check(ThemeArchive.expandAliases(ThemeArchive.Format.MAGISK, hyperSrc).size() == 41, "MAGISK 应扩展 HyperOS 别名");
        check(ThemeArchive.expandAliases(ThemeArchive.Format.MAGISK_VIVO, hyperSrc).size() == hyperSrc.size(),
                "MAGISK_VIVO 不应扩展 HyperOS 别名");
        check(ThemeArchive.expandAliases(ThemeArchive.Format.ZIP, hyperSrc).size() == hyperSrc.size(),
                "ZIP 不应扩展任何厂商别名");

        // Split Huawei (HWT) vs Honor (HNT) chained aliases
        LinkedHashMap<String, String> hwExpanded = ThemeArchive.expandAliases(
                ThemeArchive.Format.HWT,
                Map.of("com.android.contacts", "c", "com.huawei.himovie", "v", "com.huawei.gamebox", "g"));
        check("c".equals(hwExpanded.get("com.huawei.contacts"))
                && "v".equals(hwExpanded.get("com.huawei.himovie.overseas"))
                && "g".equals(hwExpanded.get("com.huawei.gamecenter"))
                && "g".equals(hwExpanded.get("com.huawei.gamebox.global"))
                && !hwExpanded.containsKey("com.hihonor.contacts"),
                "HWT 华为别名扩展异常: " + hwExpanded);
        LinkedHashMap<String, String> hnExpanded = ThemeArchive.expandAliases(
                ThemeArchive.Format.HNT,
                Map.ofEntries(
                        Map.entry("com.android.contacts", "c"),
                        Map.entry("com.huawei.browser", "b"),
                        Map.entry("com.huawei.himovie", "v"),
                        Map.entry("com.huawei.hicloud", "hc"),
                        Map.entry("com.huawei.camera", "cam"),
                        Map.entry("com.android.calendar", "cal"),
                        Map.entry("com.android.mms", "mms"),
                        Map.entry("com.android.deskclock", "clk"),
                        Map.entry("com.huawei.music", "mus"),
                        Map.entry("com.huawei.calculator", "calc"),
                        Map.entry("com.huawei.photos", "pho")));
        check("c".equals(hnExpanded.get("com.hihonor.contacts"))
                && "b".equals(hnExpanded.get("com.honor.browser"))
                && "b".equals(hnExpanded.get("com.hihonor.android.browser"))
                && "b".equals(hnExpanded.get("com.hihonor.baidu.browser"))
                && "v".equals(hnExpanded.get("com.hihonor.video"))
                && "v".equals(hnExpanded.get("com.hihonor.hnvideoplayer"))
                && "mus".equals(hnExpanded.get("com.hihonor.hnmusicplayer"))
                && "mms".equals(hnExpanded.get("com.hihonor.mms"))
                && "cam".equals(hnExpanded.get("com.hihonor.camera"))
                && "cam".equals(hnExpanded.get("com.honor.camera"))
                && "cal".equals(hnExpanded.get("com.hihonor.calendar"))
                && "clk".equals(hnExpanded.get("com.hihonor.deskclock"))
                && "calc".equals(hnExpanded.get("com.hihonor.calculator"))
                && "pho".equals(hnExpanded.get("com.hihonor.photos"))
                && "hc".equals(hnExpanded.get("com.hihonor.hncloud")),
                "HNT 荣耀别名扩展异常: " + hnExpanded);
        check(ThemeArchive.expandAliases(ThemeArchive.Format.HNT, hnExpanded).equals(hnExpanded), "HNT 别名扩展须幂等");

        // vivo aliases
        LinkedHashMap<String, String> vivoExpanded = ThemeArchive.expandAliases(
                ThemeArchive.Format.ITZ,
                Map.of("com.android.bbkcalculator", "calc", "com.android.notes", "notes", "com.android.dialer", "dial", "com.vivo.weather", "weather"));
        check("calc".equals(vivoExpanded.get("com.bbk.calculator"))
                && "notes".equals(vivoExpanded.get("com.vivo.notes"))
                && "dial".equals(vivoExpanded.get("com.android.dialer.BBKTwelveKeyDialer"))
                && "weather".equals(vivoExpanded.get("com.vivo.weather.WeatherMain")),
                "ITZ vivo 别名扩展异常: " + vivoExpanded);
        check(ThemeArchive.expandAliases(ThemeArchive.Format.MAGISK_VIVO, vivoExpanded).equals(vivoExpanded), "MAGISK_VIVO 别名扩展须幂等");

        // ColorOS aliases
        LinkedHashMap<String, String> colorExpanded = ThemeArchive.expandAliases(
                ThemeArchive.Format.COLOR, Map.of("com.heytap.themestore", "t", "com.oplus.games", "g"));
        check("t".equals(colorExpanded.get("com.nearme.themespace"))
                && "g".equals(colorExpanded.get("com.coloros.gamespace"))
                && "g".equals(colorExpanded.get("com.oplus.gamespace"))
                && "g".equals(colorExpanded.get("com.oneplus.gamespace")),
                "COLOR 别名扩展异常: " + colorExpanded);

        // Verify supplementSystemSlots in full & deviceOnly modes without overriding dedicated icons.
        LinkedHashMap<String, String> fullMtz = ThemeArchive.supplementSystemSlots(
                ThemeArchive.Format.MTZ,
                Map.of("com.miui.calculator", "dedicated_calc"),
                id -> "resolved_" + id,
                null);
        check("dedicated_calc".equals(fullMtz.get("com.miui.calculator")), "兜底绝不能覆盖已有专属图");
        check("resolved_icon8ac90cfc".equals(fullMtz.get("status_bar_toggle_lock"))
                && "resolved_icon8ac90cfc".equals(fullMtz.get("status_bar_toggle_lock_on"))
                && "resolved_icon9f79cdd9".equals(fullMtz.get("com.android.thememanager")),
                "MTZ 完整模式应补齐一键锁屏与主题商店兜底: " + fullMtz);

        LinkedHashMap<String, String> deviceMtz = ThemeArchive.supplementSystemSlots(
                ThemeArchive.Format.MTZ,
                Map.of(),
                id -> "resolved_" + id,
                Set.of("com.android.thememanager"));
        check("resolved_icon8ac90cfc".equals(deviceMtz.get("status_bar_toggle_lock"))
                && "resolved_icon8ac90cfc".equals(deviceMtz.get("status_bar_toggle_lock_on"))
                && "resolved_icon9f79cdd9".equals(deviceMtz.get("com.android.thememanager"))
                && !deviceMtz.containsKey("com.miui.calculator"),
                "MTZ 仅本机模式应必补一键锁屏并只补已装包: " + deviceMtz);

        LinkedHashMap<String, String> fullColor = ThemeArchive.supplementSystemSlots(
                ThemeArchive.Format.COLOR,
                Map.of(),
                id -> "resolved_" + id,
                null);
        check("resolved_icon051c2cc1".equals(fullColor.get("com.android.contacts"))
                && "resolved_iconf77dd4e4".equals(fullColor.get("com.coloros.soundrecorder"))
                && "resolved_iconfe909574".equals(fullColor.get("com.coloros.gamespaceui"))
                && "resolved_iconb9f239d6".equals(fullColor.get("com.coloros.findmyphone"))
                && "resolved_toast_app_market".equals(fullColor.get("com.oneplus.market")),
                "COLOR 应救回系统多图包与新兜底: " + fullColor);

        // Verify newly added HyperOS / Huawei-Honor / ColorOS aliases & cascaded fallbacks.
        LinkedHashMap<String, String> hyperNew = ThemeArchive.expandAliases(
                ThemeArchive.Format.MTZ,
                ThemeArchive.supplementSystemSlots(
                        ThemeArchive.Format.MTZ,
                        Map.of("com.miui.fm", "fm", "com.miui.findmy", "find", "com.miui.password", "pwd"),
                        id -> "resolved_" + id,
                        null));
        check("fm".equals(hyperNew.get("com.miui.fmradio"))
                && "find".equals(hyperNew.get("com.xiaomi.finddevice"))
                && "find".equals(hyperNew.get("com.xiaomi.xmsf.FindDevice"))
                && "pwd".equals(hyperNew.get("com.miui.passwords"))
                && "resolved_icon891a20f7".equals(hyperNew.get("com.miui.cloudservice"))
                && "resolved_icon891a20f7".equals(hyperNew.get("com.miui.micloudsync"))
                && "resolved_icon891a20f7".equals(hyperNew.get("com.xiaomi.xmsf.account.ui.MiCloudSettingsActivity"))
                && "resolved_iconfe909574".equals(hyperNew.get("com.xiaomi.gamecenter"))
                && "resolved_toast_mail_2b18067efe".equals(hyperNew.get("com.android.updater"))
                && "resolved_icon8a44bb5f".equals(hyperNew.get("com.mi.misupport"))
                && "resolved_icon5fe0b167".equals(hyperNew.get("com.miui.mishare.connectivity"))
                && "resolved_toast_moto_connect".equals(hyperNew.get("com.xiaomi.mirror")),
                "HyperOS 新增别名与级联兜底异常: " + hyperNew);

        LinkedHashMap<String, String> hwNew = ThemeArchive.expandAliases(
                ThemeArchive.Format.HWT,
                ThemeArchive.supplementSystemSlots(
                        ThemeArchive.Format.HWT,
                        Map.of(),
                        id -> "resolved_" + id,
                        null));
        check("resolved_icon9c1e1240".equals(hwNew.get("com.huawei.ar.measure"))
                && "resolved_iconfe909574".equals(hwNew.get("com.huawei.gamebox"))
                && "resolved_iconfe909574".equals(hwNew.get("com.huawei.gamecenter"))
                && "resolved_iconfe909574".equals(hwNew.get("com.huawei.gamebox.global"))
                && "resolved_icon891a20f7".equals(hwNew.get("com.huawei.hicloud"))
                && "resolved_app_databackup_foss".equals(hwNew.get("com.huawei.KoBackup"))
                && !hwNew.containsKey("com.hihonor.hncloud"),
                "HWT 新增别名与兜底异常: " + hwNew);
        LinkedHashMap<String, String> hnNew = ThemeArchive.expandAliases(
                ThemeArchive.Format.HNT,
                ThemeArchive.supplementSystemSlots(
                        ThemeArchive.Format.HNT,
                        Map.of("com.huawei.fans", "fans"),
                        id -> "resolved_" + id,
                        null));
        check("fans".equals(hnNew.get("com.honor.club"))
                && "resolved_icon9c1e1240".equals(hnNew.get("com.hihonor.ar.measure"))
                && "resolved_iconfe909574".equals(hnNew.get("com.hihonor.gamecenter"))
                && "resolved_icon891a20f7".equals(hnNew.get("com.hihonor.hncloud"))
                && "resolved_app_databackup_foss".equals(hnNew.get("com.hihonor.KoBackup")),
                "HNT 新增别名与兜底异常: " + hnNew);

        LinkedHashMap<String, String> colorNew = ThemeArchive.expandAliases(
                ThemeArchive.Format.COLOR,
                Map.of("com.oplus.games", "g", "com.android.dialer", "d", "com.android.contacts", "c",
                        "com.coloros.calendar", "cal", "com.coloros.weather2", "w", "com.coloros.alarmclock", "a"));
        check("g".equals(colorNew.get("com.coloros.gamespaceui"))
                && "d".equals(colorNew.get("com.android.phone"))
                && "c".equals(colorNew.get("com.android.providers.contacts"))
                && "cal".equals(colorNew.get("com.android.providers.calendar"))
                && "cal".equals(colorNew.get("com.oplus.calendar"))
                && "cal".equals(colorNew.get("com.oneplus.calendar"))
                && "w".equals(colorNew.get("net.oneplus.weather"))
                && "a".equals(colorNew.get("com.oneplus.deskclock")),
                "COLOR 新增别名异常: " + colorNew);

        // Verify vendor system package priority classification.
        check(ThemeArchive.isVendorSystemKey(ThemeArchive.Format.ITZ, "com.vivo.globalsearch")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.ITZ, "com.bbk.calculator")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.ITZ_COMPAT, "com.android.dialer")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.MAGISK_VIVO, "com.iqoo.secure")
                && !ThemeArchive.isVendorSystemKey(ThemeArchive.Format.ITZ, "com.tencent.mm"),
                "ITZ 厂商系统包优先级判定异常");
        check(ThemeArchive.isVendorSystemKey(ThemeArchive.Format.MTZ, "status_bar_toggle_lock")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.MTZ, "com.miui.calculator")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.MAGISK, "com.xiaomi.market")
                && !ThemeArchive.isVendorSystemKey(ThemeArchive.Format.MTZ, "com.vivo.globalsearch"),
                "MTZ/MAGISK 厂商系统包优先级判定异常");
        check(ThemeArchive.isVendorSystemKey(ThemeArchive.Format.HNT, "com.hihonor.contacts")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.HWT, "com.huawei.browser")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.HWT, "com.example.android.notepad")
                && !ThemeArchive.isVendorSystemKey(ThemeArchive.Format.HNT, "com.miui.calculator"),
                "HWT/HNT 厂商系统包优先级判定异常");
        check(ThemeArchive.isVendorSystemKey(ThemeArchive.Format.COLOR, "com.coloros.soundrecorder")
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.COLOR, "com.heytap.themestore")
                && !ThemeArchive.isVendorSystemKey(ThemeArchive.Format.ZIP, "com.android.contacts"),
                "COLOR/ZIP 厂商系统包优先级判定异常");

        // Test every format including case-insensitive deduplication.
        Map<String, String> sampleIcons = new LinkedHashMap<>();
        sampleIcons.put("com.synology.DSfile", "ds_upper");
        sampleIcons.put("com.synology.dsfile", "ds_lower");
        sampleIcons.put("a.b", "first");
        for (ThemeArchive.Format f : ThemeArchive.Format.values()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ThemeArchive.Result res = ThemeArchive.write(bytes, f, "吐司 & 测试", "Toast Test 1.0", "Brhiza", "1.9.8", sampleIcons, renderer, null);
            check(res.written == 2 && res.caseSkipped == 1 && res.limitSkipped == 0, f + " 去重结果异常: " + res.written + "/" + res.caseSkipped);
            Map<String, byte[]> outer = entries(bytes.toByteArray(), f.name());
            Map<String, byte[]> images = outer.containsKey("icons") ? entries(outer.get("icons"), f.name() + ":icons") : outer;
            if (f == ThemeArchive.Format.HWT) {
                Element root = parseXml(outer.get("description.xml")).getDocumentElement();
                check("HwTheme".equals(root.getTagName()), "HWT 根节点异常");
                check("HWTheme".equals(parseXml(outer.get("unlock/theme.xml")).getDocumentElement().getTagName()),
                        "HWT unlock/theme.xml 根节点异常");
                check("12.0.0".equals(tagText(root, "version")), "HWT 引擎版本异常");
                check("FHD".equals(tagText(root, "screen")), "HWT 缺少 <screen>FHD</screen>");
                check("2".equals(tagText(root, "formatType")), "纯图标 HWT 缺少 <formatType>2</formatType>");
                check(root.getElementsByTagName("briefInfo").getLength() == 0, "HWT 不应重复大写 <briefInfo>");
                check("Toast Test 1.0".equals(tagText(root, "title")), "HWT 英文标题不应写死");
                check(outer.containsKey("wallpaper/home_wallpaper_0.jpg") && outer.containsKey("wallpaper/unlock_wallpaper_0.jpg"), "HWT 缺少壁纸");
                check(outer.containsKey("unlock/theme.xml") && outer.containsKey("preview/cover.jpg")
                        && outer.containsKey("preview/preview_widget_1.jpg")
                        && outer.containsKey("preview-tablet/cover_land.jpg")
                        && outer.containsKey("preview-tablet/preview_land_icons_0.jpg")
                        && outer.containsKey("preview-tablet/preview_land_unlock_0.jpg")
                        && outer.containsKey("preview-tablet/preview_land_widget_0.jpg"), "HWT 缺少锁屏或平板横屏预览");
                check(images.containsKey("icon_stack_largefolder_background.png"), "HWT icons 缺少 icon_stack_largefolder_background.png");
            }
            if (f == ThemeArchive.Format.HNT) {
                Element root = parseXml(outer.get("description.xml")).getDocumentElement();
                check("HnTheme".equals(root.getTagName()), "HNT 根节点异常");
                check("HnTheme".equals(parseXml(outer.get("unlock/theme.xml")).getDocumentElement().getTagName()),
                        "HNT unlock/theme.xml 根节点异常");
                check("12.0.0".equals(tagText(root, "version")), "HNT 引擎版本异常");
                check(root.getElementsByTagName("screen").getLength() == 0, "HNT 不应包含 <screen> 标签");
                String extra = tagText(root, "extra");
                check(extra.contains("\"extraContentFlag\":\"0\"") && extra.contains("\"zh\"") && extra.contains("\"en\""), "HNT extra JSON 异常: " + extra);
                // Verify strict HnTheme child element order without <screen>.
                List<String> order = new ArrayList<>();
                NodeList kids = root.getChildNodes();
                for (int i = 0; i < kids.getLength(); i++) {
                    if (kids.item(i) instanceof Element) order.add(((Element) kids.item(i)).getTagName());
                }
                check(order.equals(List.of("title", "designer", "version", "briefInfo", "extra")), "HNT 标签顺序异常: " + order);
                check(outer.containsKey("wallpaper/home_wallpaper_0.jpg") && outer.containsKey("unlock/theme.xml")
                        && outer.containsKey("preview/cover.jpg")
                        && outer.containsKey("preview/preview_widget_1.jpg")
                        && outer.containsKey("preview/preview_land_unlock_0.jpg")
                        && outer.containsKey("preview/preview_land_widget_0.jpg"), "HNT 缺少完整主题壳文件");
            }
            if (f == ThemeArchive.Format.COLOR) {
                Element root = parseXml(outer.get("themeInfo.xml")).getDocumentElement();
                check("OplusSmartPhoneThemeInfo".equals(root.getTagName()), "COLOR 根节点异常");
                check("17000".equals(tagText(root, "EditorVersion")), "COLOR 默认 EditorVersion 异常: " + tagText(root, "EditorVersion"));
                check(root.getElementsByTagName("packageInfo").getLength() == 1, "COLOR 缺少 packageInfo");
                NodeList pkgNodes = ((Element) root.getElementsByTagName("packageInfo").item(0)).getElementsByTagName("package");
                Set<String> declared = new HashSet<>();
                for (int i = 0; i < pkgNodes.getLength(); i++) {
                    declared.add(((Element) pkgNodes.item(i)).getAttribute("name"));
                }
                check(declared.equals(Set.of("icons", "wallpaper")), "COLOR packageInfo 不应声明 picture 等幽灵模块: " + declared);
                check(root.getElementsByTagName("PackageName").getLength() == 1, "COLOR 缺少 PackageName");
                check(tagText(root, "LastModifyTime").matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"), "COLOR 时间格式异常");
                Map<String, byte[]> wall = entries(outer.get("wallpaper"), "COLOR:wallpaper");
                check(wall.containsKey("res/drawable-xxhdpi/oppo_default_wallpaper.jpg")
                        && wall.containsKey("res/drawable-xxhdpi/oppo_default_keyguard_wallpaper.jpg"),
                        "COLOR wallpaper 缺少 oppo_default 文件");
                check(outer.containsKey("picture/res/drawable-xxhdpi/preview_menu.png"), "COLOR 缺少预览图");
                String idx = new String(images.get("allApps.xml"), StandardCharsets.UTF_8);
                check(idx.contains("package=\"a.b\"") && idx.contains("package=\"com.synology.DSfile\"") && !idx.contains("dsfile"), "COLOR allApps.xml 异常");
            }
            if (f == ThemeArchive.Format.MTZ) {
                Element root = parseXml(outer.get("description.xml")).getDocumentElement();
                check("theme".equals(root.getTagName()), "MTZ 根节点应为 theme");
                check("15".equals(tagText(root, "uiVersion")) && !tagText(root, "miuiAdapterVersion").isEmpty(), "MTZ 版本标记异常");
                check(outer.containsKey("wallpaper/default_wallpaper.jpg")
                        && outer.containsKey("preview/preview_launcher_0.jpg")
                        && outer.containsKey("preview/en_US_icons_0.jpg")
                        && outer.containsKey("preview/en_US_launcher_0.jpg")
                        && outer.containsKey("preview/preview_lockscreen_0.jpg")
                        && outer.containsKey("com.miui.home"), "MTZ 缺少壁纸、预览或 com.miui.home");
                byte[] homeZip = outer.get("com.miui.home");
                check(homeZip.length == 22 && homeZip[0] == 'P' && homeZip[1] == 'K' && homeZip[2] == 5 && homeZip[3] == 6,
                        "MTZ com.miui.home 须为 22 字节最小合法空 ZIP");
                check(images.containsKey("transform_config.xml"), "MTZ icons 缺少 transform_config.xml");
                String mtzTc = new String(images.get("transform_config.xml"), StandardCharsets.UTF_8);
                check("IconTransform".equals(parseXml(images.get("transform_config.xml")).getDocumentElement().getTagName())
                        && mtzTc.contains("ConfigIconMask")
                        && !mtzTc.contains("<PointsMapping>")
                        && !mtzTc.contains("OverridedIrregularContentWidth")
                        && !mtzTc.contains("OverridedIrregularContentHeight"),
                        "MTZ 默认澎湃 OS transform_config.xml 应仅含标准 ConfigIconMask 且不含老版 PointsMapping/54dp");
            }
            if (f.vivo()) {
                String desc = new String(outer.get("description.xml"), StandardCharsets.UTF_8);
                Element root = parseXml(outer.get("description.xml")).getDocumentElement();
                check(!desc.contains("sysromver"), "ITZ 默认应省略 sysromver");
                String id = tagText(root, "id");
                check(id.matches("[1-9][0-9]{8}") && id.equals(tagText(root, "id3")) && id.equals(tagText(root, "uid")), "ITZ id/id3/uid 异常: " + id);
                check(outer.containsKey("wallpaper/default_wallpaper.jpg") && outer.containsKey("launcher/iconsize.xml")
                        && outer.containsKey("launcher/xxxhdpi/iconsize.xml")
                        && new String(outer.get("launcher/iconsize.xml"), StandardCharsets.UTF_8).contains("<originostheme>1</originostheme>")
                        && new String(outer.get("launcher/iconsize.xml"), StandardCharsets.UTF_8).contains("<iconsneedredraw>0</iconsneedredraw>")
                        && new String(outer.get("launcher/xxxhdpi/iconsize.xml"), StandardCharsets.UTF_8).contains("<iconsneedredraw>0</iconsneedredraw>")
                        && new String(outer.get("launcher/xxxhdpi/iconsize.xml"), StandardCharsets.UTF_8).contains("<shape>0</shape>")
                        && outer.containsKey("preview/preview_launcher_0.jpg") && outer.containsKey("preview/preview_lockscreen_0.jpg")
                        && outer.containsKey("preview/preview_launcher_1.png") && outer.containsKey("thumb/thumb_0.png")
                        && outer.containsKey("thumbnail.png"), "ITZ 缺少完整主题壳文件");
            }
            if (f.magisk()) {
                for (String req : new String[]{
                        "META-INF/com/google/android/updater-script",
                        "META-INF/com/google/android/update-binary",
                        "module.prop", "customize.sh", "post-fs-data.sh", "service.sh", "uninstall.sh", "icons"}) {
                    check(outer.containsKey(req), f + " 缺少 " + req);
                }
                String prop = new String(outer.get("module.prop"), StandardCharsets.UTF_8);
                check(prop.contains("id=toast_test_icons\n"), f + " module.prop id 异常: " + prop);
                check(prop.contains("versionCode=10908\n"), f + " module.prop versionCode 异常: " + prop);
                for (String script : new String[]{"META-INF/com/google/android/update-binary", "customize.sh", "post-fs-data.sh", "service.sh", "uninstall.sh"}) {
                    byte[] raw = outer.get(script);
                    check(!(raw.length >= 3 && (raw[0] & 255) == 0xEF && (raw[1] & 255) == 0xBB && (raw[2] & 255) == 0xBF),
                            f + " 脚本含 BOM: " + script);
                    String text = new String(raw, StandardCharsets.UTF_8);
                    check(!text.contains("\r"), f + " 脚本含 CRLF: " + script);
                    check(!text.contains("chattr"), f + " 脚本不应包含 chattr: " + script);
                }
                check(new String(outer.get("service.sh"), StandardCharsets.UTF_8).contains("com.xiaomi.market"),
                        f + " service.sh 缺少应用商店图标缓存清理");
                check(!new String(outer.get("post-fs-data.sh"), StandardCharsets.UTF_8).contains("/data/user/0"),
                        f + " post-fs-data.sh 不应访问 /data/user/0");
                if (f == ThemeArchive.Format.MAGISK_VIVO) {
                    check(!images.containsKey("transform_config.xml"), "MAGISK_VIVO 不应包含 transform_config.xml");
                } else {
                    check(images.containsKey("transform_config.xml"), f + " 内嵌 icons 缺少 transform_config.xml");
                    String magiskTc = new String(images.get("transform_config.xml"), StandardCharsets.UTF_8);
                    check("IconTransform".equals(parseXml(images.get("transform_config.xml")).getDocumentElement().getTagName())
                            && magiskTc.contains("ConfigIconMask")
                            && !magiskTc.contains("<PointsMapping>")
                            && !magiskTc.contains("OverridedIrregularContentWidth")
                            && !magiskTc.contains("OverridedIrregularContentHeight"),
                            f + " 默认澎湃 OS transform_config.xml 应仅含标准 ConfigIconMask 且不含老版 PointsMapping/54dp");
                }
                check(images.containsKey("res/drawable-xxhdpi/a.b.png")
                        && images.containsKey("res/drawable-xxhdpi/com.synology.DSfile.png")
                        && !images.containsKey("res/drawable-xxhdpi/com.synology.dsfile.png"),
                        f + " 内嵌 icons 异常");
                // Syntax-check extracted POSIX shell scripts when /bin/sh is available.
                for (String script : new String[]{"META-INF/com/google/android/update-binary", "customize.sh", "post-fs-data.sh", "service.sh", "uninstall.sh"}) {
                    File tmp = File.createTempFile("toast-sh-", ".sh");
                    try {
                        try (FileOutputStream fos = new FileOutputStream(tmp)) { fos.write(outer.get(script)); }
                        Process proc = new ProcessBuilder("sh", "-n", tmp.getAbsolutePath()).start();
                        check(proc.waitFor() == 0, f + " 脚本语法错误: " + script);
                    } finally {
                        tmp.delete();
                    }
                }
            }
            try {
                ThemeArchive.write(bytes, f, "Test", "Test", "1", Map.of("../bad", "first"), renderer);
                throw new AssertionError("Invalid package accepted");
            } catch (IOException expected) {
                check(expected.getMessage().contains("包名"), "非法包名提示异常");
            }
        }

        // Verify ColorOS shared-PNG deduplication.
        Map<String, String> sharedColorIcons = new LinkedHashMap<>();
        sharedColorIcons.put("a.one", "shared");
        sharedColorIcons.put("a.two", "shared");
        ByteArrayOutputStream colorDedupBytes = new ByteArrayOutputStream();
        ThemeArchive.Result colorDedupRes = ThemeArchive.write(
                colorDedupBytes, ThemeArchive.Format.COLOR, "Dedup", "Dedup", "Brhiza", "1.0",
                "16000", sharedColorIcons, renderer, null);
        check(colorDedupRes.written == 2, "COLOR 共享 PNG 去重 written 应为 2: " + colorDedupRes.written);
        Map<String, byte[]> colorDedupOuter = entries(colorDedupBytes.toByteArray(), "COLOR-DEDUP");
        Map<String, byte[]> colorDedupInner = entries(colorDedupOuter.get("icons"), "COLOR-DEDUP:icons");
        long dedupPngCount = colorDedupInner.keySet().stream()
                .filter(k -> k.startsWith("res/drawable-xxhdpi/") && k.endsWith(".png")).count();
        check(dedupPngCount == 1 && colorDedupInner.containsKey("res/drawable-xxhdpi/icon_1.png"),
                "COLOR 同 key 仅应写入 1 份 PNG，实际: " + dedupPngCount);
        NodeList dedupNodes = parseXml(colorDedupInner.get("allApps.xml")).getDocumentElement().getElementsByTagName("icon");
        check(dedupNodes.getLength() == 2
                && "icon_1.png".equals(((Element) dedupNodes.item(0)).getAttribute("name"))
                && "icon_1.png".equals(((Element) dedupNodes.item(1)).getAttribute("name")),
                "COLOR allApps.xml 应让两项共享 icon_1.png");

        // Verify ColorOS EditorVersion override and invalid-value fallback.
        ByteArrayOutputStream c15Bytes = new ByteArrayOutputStream();
        ThemeArchive.write(c15Bytes, ThemeArchive.Format.COLOR, "C15", "C15", "Brhiza", "1.0", "15000", sampleIcons, renderer, null);
        Element c15Root = parseXml(entries(c15Bytes.toByteArray(), "COLOR-15000").get("themeInfo.xml")).getDocumentElement();
        check("15000".equals(tagText(c15Root, "EditorVersion")), "COLOR 自定义 EditorVersion 异常");
        ByteArrayOutputStream badEdBytes = new ByteArrayOutputStream();
        ThemeArchive.write(badEdBytes, ThemeArchive.Format.COLOR, "BadEd", "BadEd", "Brhiza", "1.0", "bad", sampleIcons, renderer, null);
        Element badEdRoot = parseXml(entries(badEdBytes.toByteArray(), "COLOR-BAD").get("themeInfo.xml")).getDocumentElement();
        check("17000".equals(tagText(badEdRoot, "EditorVersion")), "COLOR 非法 EditorVersion 应回退 17000");

        // Verify ITZ 2000-icon hard cap protection.
        Map<String, String> many = new LinkedHashMap<>();
        for (int i = 0; i < 2050; i++) many.put("com.demo.app" + i, "k");
        ByteArrayOutputStream itzBytes = new ByteArrayOutputStream();
        ThemeArchive.Result capRes = ThemeArchive.write(itzBytes, ThemeArchive.Format.ITZ, "Cap", "Cap", "Brhiza", "1.0", many, renderer, null);
        check(capRes.written == 2000 && capRes.limitSkipped == 50, "ITZ 数量上限截断异常: " + capRes.written + "/" + capRes.limitSkipped);

        // Verify HNT 96 MiB byte limit protection using large incompressible payloads.
        byte[] blob = new byte[1024 * 1024];
        new Random(42).nextBytes(blob);
        ThemeArchive.Renderer bigRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(blob); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{1, 2}); }
            public void wallpaper(int w, int h, boolean lock, boolean png, OutputStream out) throws IOException { out.write(new byte[]{3, 4}); }
        };
        Map<String, String> bigMap = new LinkedHashMap<>();
        for (int i = 0; i < 105; i++) bigMap.put("com.big.app" + i, "b");
        ByteArrayOutputStream hntBytes = new ByteArrayOutputStream();
        ThemeArchive.Result byteRes = ThemeArchive.write(hntBytes, ThemeArchive.Format.HNT, "Big", "Big", "Brhiza", "1.0", bigMap, bigRenderer, null);
        check(byteRes.written > 90 && byteRes.written < 100 && byteRes.limitSkipped > 0
                && hntBytes.size() <= ThemeArchive.Format.HNT.maxBytes(),
                "HNT 容量上限截断异常: written=" + byteRes.written + " skipped=" + byteRes.limitSkipped + " bytes=" + hntBytes.size());

        // Verify dynamic icons: disabled emits nothing; enabled without assets safely skips.
        for (ThemeArchive.Format f : new ThemeArchive.Format[]{
                ThemeArchive.Format.MTZ, ThemeArchive.Format.HWT, ThemeArchive.Format.HNT,
                ThemeArchive.Format.ITZ, ThemeArchive.Format.COLOR, ThemeArchive.Format.MAGISK}) {
            ByteArrayOutputStream offOut = new ByteArrayOutputStream();
            ThemeArchive.Result offRes = ThemeArchive.write(offOut, f, "DynOff", "DynOff", "Brhiza", "1.0",
                    "16000", sampleIcons, renderer, null, null, false);
            check(offRes.dynamicWritten == 0, f + " 禁用动态时不应写入动态组");
            ByteArrayOutputStream emptyOut = new ByteArrayOutputStream();
            ThemeArchive.Result emptyRes = ThemeArchive.write(emptyOut, f, "DynEmpty", "DynEmpty", "Brhiza", "1.0",
                    "16000", sampleIcons, renderer, null, null, true);
            check(emptyRes.dynamicWritten == 0, f + " 无动态素材时不应写入空动态组");
            Map<String, byte[]> emptyOuter = entries(emptyOut.toByteArray(), f.name() + ":dyn-empty");
            Map<String, byte[]> emptyInner = emptyOuter.containsKey("icons")
                    ? entries(emptyOuter.get("icons"), f.name() + ":dyn-empty-icons") : emptyOuter;
            check(emptyInner.keySet().stream().noneMatch(k -> k.startsWith("fancy_icons/")
                    || k.startsWith("dynamic_icons/") || k.startsWith("icons/dynamic_icon/")),
                    f + " 无动态素材时不应写入空动态目录");
            if (f == ThemeArchive.Format.MTZ || f == ThemeArchive.Format.MAGISK) {
                check(new String(emptyInner.get("transform_config.xml"), StandardCharsets.UTF_8)
                        .contains("UseDynamicIcon\" value=\"false\""), f + " 无动态素材时 UseDynamicIcon 须为 false");
            }
        }

        // Verify 31-day calendar sprite mode (already available in toast/sugar/voxel).
        ThemeArchive.Renderer spriteRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return relPath.matches("calendar_d([1-9]|[12][0-9]|3[01])"); }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(new byte[]{7, 8, (byte) size}); }
        };
        ByteArrayOutputStream mtzSpriteOut = new ByteArrayOutputStream();
        ThemeArchive.Result mtzSpriteRes = ThemeArchive.write(mtzSpriteOut, ThemeArchive.Format.MTZ, "Sprite", "Sprite",
                "Brhiza", "1.0", "16000", sampleIcons, spriteRenderer, null, null, true);
        check(mtzSpriteRes.dynamicWritten == 1, "MTZ 31 天日历应写入 1 组动态图标");
        Map<String, byte[]> mtzSpriteInner = entries(entries(mtzSpriteOut.toByteArray(), "MTZ-SPR").get("icons"), "MTZ-SPR:icons");
        check(mtzSpriteInner.containsKey("fancy_icons/com.android.calendar/calendar_d_1.png")
                && mtzSpriteInner.containsKey("fancy_icons/com.android.calendar/calendar_d_31.png")
                && mtzSpriteInner.containsKey("fancy_icons/com.android.calendar/manifest.xml")
                && mtzSpriteInner.containsKey("fancy_icons/com.xiaomi.calendar/calendar_d_1.png")
                && mtzSpriteInner.containsKey("fancy_icons/com.xiaomi.calendar/manifest.xml")
                && new String(mtzSpriteInner.get("transform_config.xml"), StandardCharsets.UTF_8)
                        .contains("UseDynamicIcon\" value=\"true\""),
                "MTZ 31 天日历动态文件或 UseDynamicIcon 异常");

        ByteArrayOutputStream hntSpriteOut = new ByteArrayOutputStream();
        ThemeArchive.Result hntSpriteRes = ThemeArchive.write(hntSpriteOut, ThemeArchive.Format.HNT, "Sprite", "Sprite",
                "Brhiza", "1.0", "16000", sampleIcons, spriteRenderer, null, null, true);
        check(hntSpriteRes.dynamicWritten == 1, "HNT 31 天日历应写入 1 组动态图标");
        Map<String, byte[]> hntSpriteOuter = entries(hntSpriteOut.toByteArray(), "HNT-SPR");
        check(!hntSpriteOuter.containsKey("com.hihonor.android.launcher"), "HNT 31 天日历不应写入 launcher theme.xml");
        Map<String, byte[]> hntSpriteInner = entries(hntSpriteOuter.get("icons"), "HNT-SPR:icons");
        check(hntSpriteInner.containsKey("dynamic_icons/com.android.calendar/calendar1.png")
                && hntSpriteInner.containsKey("dynamic_icons/com.android.calendar/calendar31.png")
                && hntSpriteInner.containsKey("dynamic_icons/com.android.calendar/day1_ch.png")
                && hntSpriteInner.containsKey("dynamic_icons/com.android.calendar/day7_en.png")
                && hntSpriteInner.containsKey("dynamic_icons/com.hihonor.calendar/calendar1.png")
                && hntSpriteInner.containsKey("dynamic_icons/com.hihonor.calendar/calendar31.png")
                && hntSpriteInner.containsKey("dynamic_icons/com.hihonor.calendar/day1_ch.png")
                && !hntSpriteInner.containsKey("dynamic_icons/com.android.calendar/ic_calendar_background.png")
                && !hntSpriteInner.containsKey("dynamic_icons/com.android.calendar/calendar_background.png"),
                "HNT 31 天日历须双包名且互斥 omit 背景底图");

        ByteArrayOutputStream itzSpriteOut = new ByteArrayOutputStream();
        ThemeArchive.Result itzSpriteRes = ThemeArchive.write(itzSpriteOut, ThemeArchive.Format.ITZ, "Sprite", "Sprite",
                "Brhiza", "1.0", "16000", sampleIcons, spriteRenderer, null, null, true);
        check(itzSpriteRes.dynamicWritten == 1, "ITZ 31 天日历应写入 1 组动态图标");
        Map<String, byte[]> itzSpriteOuter = entries(itzSpriteOut.toByteArray(), "ITZ-SPR");
        check(itzSpriteOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/1.png")
                && itzSpriteOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/31.png")
                && new String(itzSpriteOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("<dateimage>true</dateimage>")
                && new String(itzSpriteOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("<calendartweek>false</calendartweek>")
                && new String(itzSpriteOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("<weektextsize>0</weektextsize>")
                && new String(itzSpriteOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("<weektopoffset>-300</weektopoffset>"),
                "ITZ 31 天日历动态文件或 manifest 异常");

        // Verify full dynamic assets (calendar_bg + digits + clock + weather + meta.json).
        Set<String> fullDynSet = new HashSet<>(Arrays.asList(
                "dynamic/calendar_bg.png", "dynamic/calendar_bg_dark.png",
                "dynamic/clock_bg.png", "dynamic/clock_dial.png", "dynamic/clock_hour.png",
                "dynamic/clock_minute.png", "dynamic/clock_second.png",
                "dynamic/weather_bg.png", "dynamic/weather_sunny.png", "dynamic/weather_cloudy.png",
                "dynamic/weather_overcast.png", "dynamic/weather_fog.png", "dynamic/weather_rain.png",
                "dynamic/weather_thunder.png", "dynamic/weather_snow.png", "dynamic/weather_night_clear.png"
        ));
        for (int d = 0; d <= 9; d++) fullDynSet.add("dynamic/calendar_digit_" + d + ".png");
        byte[] metaJson = "{\"calendarDateColor\":\"#112233\",\"calendarWeekdayColor\":\"#AA445566\",\"weatherTextColor\":\"#F0F0F0\"}"
                .getBytes(StandardCharsets.UTF_8);
        ThemeArchive.Renderer fullDynRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return fullDynSet.contains(relPath); }
            public byte[] readDynamicMeta() { return metaJson; }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(new byte[]{7, 8, (byte) size, (byte) inset}); }
        };

        ByteArrayOutputStream mtzFullOut = new ByteArrayOutputStream();
        ThemeArchive.Result mtzFullRes = ThemeArchive.write(mtzFullOut, ThemeArchive.Format.MTZ, "Full", "Full",
                "Brhiza", "1.0", "16000", sampleIcons, fullDynRenderer, null, null, true);
        check(mtzFullRes.dynamicWritten == 3, "MTZ 全套动态应写入 3 组，实际 " + mtzFullRes.dynamicWritten);
        Map<String, byte[]> mtzFullInner = entries(entries(mtzFullOut.toByteArray(), "MTZ-FULL").get("icons"), "MTZ-FULL:icons");
        check(mtzFullInner.containsKey("fancy_icons/com.android.calendar/date_0.png")
                && mtzFullInner.containsKey("fancy_icons/com.android.deskclock/clock_second.png")
                && mtzFullInner.containsKey("fancy_icons/com.miui.deskclock/clock_second.png")
                && mtzFullInner.containsKey("fancy_icons/com.miui.weather2/weather_9.png")
                && mtzFullInner.containsKey("fancy_icons/com.miui.weather/weather_9.png")
                && new String(mtzFullInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("#FFF0F0F0")
                && new String(mtzFullInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("uri=\"content://weather/actualWeatherData/4\"")
                && new String(mtzFullInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("name=\"weather_temp_local\" type=\"string\"")
                && new String(mtzFullInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("name=\"weather_temp_raw\" type=\"string\"")
                && new String(mtzFullInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("textExp=\"@weather_temp_clean+'°'\"")
                && new String(mtzFullInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("visibility=\"#has_weather_temp\"")
                && new String(mtzFullInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("eq(#weather_type,9),5"),
                "MTZ 全套动态条目或 meta 颜色异常");

        ByteArrayOutputStream hwtFullOut = new ByteArrayOutputStream();
        ThemeArchive.Result hwtFullRes = ThemeArchive.write(hwtFullOut, ThemeArchive.Format.HWT, "Full", "Full",
                "Brhiza", "1.0", "16000", sampleIcons, fullDynRenderer, null, null, true);
        check(hwtFullRes.dynamicWritten == 3, "HWT 全套动态应写入 3 组");
        Map<String, byte[]> hwtFullOuter = entries(hwtFullOut.toByteArray(), "HWT-FULL");
        Map<String, byte[]> hwtLauncher = entries(hwtFullOuter.get("com.huawei.android.launcher"), "HWT-LAUNCHER");
        String hwtThemeXml = new String(hwtLauncher.get("theme.xml"), StandardCharsets.UTF_8);
        check(hwtThemeXml.contains("<resources>") && hwtThemeXml.contains("#FF112233") && hwtThemeXml.contains("#AA445566"),
                "HWT launcher theme.xml 内容异常: " + hwtThemeXml);
        Map<String, byte[]> hwtFullInner = entries(hwtFullOuter.get("icons"), "HWT-FULL:icons");
        check(hwtFullInner.containsKey("dynamic_icons/com.huawei.deskclock/ic_deskclock_dial.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.deskclock/ic_deskclock_hour.png")
                && !hwtFullInner.containsKey("dynamic_icons/com.huawei.deskclock/ic_deskclock_background.png")
                && !hwtFullInner.containsKey("dynamic_icons/com.android.deskclock/ic_deskclock_dial.png")
                && !hwtFullInner.containsKey("dynamic_icons/com.android.deskclock/deskclock_bg.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.calendar/ic_calendar_background.png")
                && !hwtFullInner.containsKey("dynamic_icons/com.huawei.android.totemweather/ic_weather_background.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.android.totemweather/sunny.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.android.totemweather/rain.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.android.totemweather/mostlycloudy.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.android.totemweather/showers.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.android.totemweather/thundershowers.png")
                && hwtFullInner.containsKey("dynamic_icons/com.huawei.android.totemweather/unknown.png"),
                "HWT 全套动态文件缺失或包含非官方文件");
        check(hwtFullInner.get("dynamic_icons/com.huawei.calendar/ic_calendar_background.png")[3] == 2,
                "HWT 动态图标 hw_inset 应为 2");
        check(mtzFullInner.get("fancy_icons/com.android.calendar/icon_bg.png")[3] == 2,
                "MTZ 动态图标 inset 应为 2");

        ByteArrayOutputStream hntFullOut = new ByteArrayOutputStream();
        ThemeArchive.write(hntFullOut, ThemeArchive.Format.HNT, "Full", "Full",
                "Brhiza", "1.0", "16000", sampleIcons, fullDynRenderer, null, null, true);
        Map<String, byte[]> hntFullOuter = entries(hntFullOut.toByteArray(), "HNT-FULL");
        Map<String, byte[]> hntLauncher = entries(hntFullOuter.get("com.hihonor.android.launcher"), "HNT-LAUNCHER");
        check(new String(hntLauncher.get("theme.xml"), StandardCharsets.UTF_8).contains("<resources>")
                && hntLauncher.containsKey("night/theme.xml"), "HNT launcher 须含 <resources> 与 night/theme.xml");
        Map<String, byte[]> hntFullInner = entries(hntFullOuter.get("icons"), "HNT-FULL:icons");
        check(hntFullInner.containsKey("dynamic_icons/com.hihonor.deskclock/ic_deskclock_dial.png")
                && hntFullInner.containsKey("dynamic_icons/com.huawei.deskclock/ic_deskclock_dial.png")
                && hntFullInner.containsKey("dynamic_icons/com.hihonor.calendar/ic_calendar_background.png")
                && Arrays.equals(hntFullInner.get("dynamic_icons/com.hihonor.calendar/ic_calendar_background.png"),
                        new byte[]{7, 8, (byte) 192, (byte) 10}),
                "HNT 动态图标须使用 inset=10");

        ByteArrayOutputStream itzFullOut = new ByteArrayOutputStream();
        Map<String, Integer> rotatedAngles = new HashMap<>();
        ThemeArchive.Renderer itzAngleRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return fullDynSet.contains(relPath); }
            public byte[] readDynamicMeta() { return metaJson; }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(new byte[]{7, 8, (byte) size, (byte) inset}); }
            public void dynamicAsset(String relPath, int size, int inset, int rotateDegrees, OutputStream out) throws IOException {
                rotatedAngles.put(relPath, rotateDegrees);
                out.write(new byte[]{7, 8, (byte) size, (byte) inset, (byte) (rotateDegrees & 0xFF)});
            }
        };
        ThemeArchive.Result itzFullRes = ThemeArchive.write(itzFullOut, ThemeArchive.Format.ITZ, "Full", "Full",
                "Brhiza", "1.0", "16000", sampleIcons, itzAngleRenderer, null, null, true);
        check(itzFullRes.dynamicWritten == 3, "ITZ 全套动态应写入 3 组，实际 " + itzFullRes.dynamicWritten);
        check(Integer.valueOf(0).equals(rotatedAngles.get("dynamic/clock_dial.png"))
                && Integer.valueOf(180).equals(rotatedAngles.get("dynamic/clock_hour.png"))
                && Integer.valueOf(0).equals(rotatedAngles.get("dynamic/clock_minute.png"))
                && Integer.valueOf(0).equals(rotatedAngles.get("dynamic/clock_second.png")),
                "ITZ 末次渲染（OS7 2x2）须为 hour=180°, min=0°, sec=0°, dial=0°: " + rotatedAngles);
        Map<String, byte[]> itzFullOuter = entries(itzFullOut.toByteArray(), "ITZ-FULL");
        String itzCalManifest = new String(itzFullOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8);
        String itzClkManifest = new String(itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/manifest.xml"), StandardCharsets.UTF_8);
        String itzWeatherManifest = new String(itzFullOuter.get("icons/dynamic_icon/com.vivo.weather/manifest.xml"), StandardCharsets.UTF_8);
        check(itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/calendar_bg.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/calendar_bg_update.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/calendar_bg_0.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1.png")
                && itzFullOuter.get("icons/dynamic_icon/com.bbk.calendar/calendar_bg.png")[3] == 3
                && itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_1.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_0.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_1.png")
                && itzCalManifest.contains("<calendardate>true</calendardate>")
                && itzCalManifest.contains("<weektextcolor>" + 0x445566 + "</weektextcolor>")
                && itzCalManifest.contains("<datetextcolor>" + 0x112233 + "</datetextcolor>"),
                "ITZ 动态日历路径或十进制 RGB 色值异常: " + itzCalManifest);
        check(itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial_update.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial_0.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial_1.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_hour.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_minute.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial_center.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial_2x2_0.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial_2x2_1.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_hour_2x2.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_minute_2x2.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial_center_2x2.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/dark/clock_dial_2x2_0.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/dark/clock_dial_2x2_1.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/dark/clock_hour_2x2.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/dark/clock_minute_2x2.png")
                && itzFullOuter.containsKey("icons/dynamic_icon/com.android.BBKClock/dark/clock_dial_center_2x2.png")
                && (itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/clock_hour.png")[4] & 0xFF) == 180
                && (itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/clock_minute.png")[4] & 0xFF) == 180
                && (itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/clock_dial_center.png")[4] & 0xFF) == 180
                && (itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/clock_hour_2x2.png")[4] & 0xFF) == 180
                && (itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/clock_minute_2x2.png")[4] & 0xFF) == 0
                && (itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/clock_dial_center_2x2.png")[4] & 0xFF) == 0
                && (itzFullOuter.get("icons/dynamic_icon/com.android.BBKClock/dark/clock_minute_2x2.png")[4] & 0xFF) == 0
                && itzClkManifest.contains("<enableClock>true</enableClock>")
                && itzClkManifest.contains("<enableSecond>true</enableSecond>")
                && itzClkManifest.contains("<hourleftoffset>-120</hourleftoffset>")
                && itzClkManifest.contains("<minleftoffset>-120</minleftoffset>")
                && itzClkManifest.contains("<centerleftoffset>-120</centerleftoffset>"),
                "ITZ 动态时钟文件、OS7 2x2 角度或 manifest 异常");
        for (String wFile : new String[]{
                "dynamic_weather_sun.png", "dynamic_weather_cloudy.png", "dynamic_weather_overcast.png",
                "dynamic_weather_fog.png", "dynamic_weather_haze.png", "dynamic_weather_rain.png",
                "dynamic_weather_thunder.png", "dynamic_weather_snow.png",
                "dynamic_weather_sun_1x1.png", "dynamic_weather_cloudy_1x1.png", "dynamic_weather_overcast_1x1.png",
                "dynamic_weather_fog_1x1.png", "dynamic_weather_haze_1x1.png", "dynamic_weather_rain_1x1.png",
                "dynamic_weather_thunder_1x1.png", "dynamic_weather_snow_1x1.png",
                "dark/dynamic_weather_sun_1x1.png", "dark/dynamic_weather_snow_1x1.png",
                "dynamic_weather_bg.png", "dynamic_weather_degree.png", "dynamic_weather_minus.png"
        }) {
            check(itzFullOuter.containsKey("icons/dynamic_icon/com.vivo.weather/" + wFile),
                    "ITZ 动态天气文件缺失: " + wFile);
        }
        // Verify vivoLegacy1x1ClockHands=false flips 1x1 min/center to 0° while keeping hour at 180° & *_2x2* at 180/0/0.
        ByteArrayOutputStream itzOs7Out = new ByteArrayOutputStream();
        ThemeArchive.write(itzOs7Out, ThemeArchive.Format.ITZ, "OS7", "OS7",
                "Brhiza", "1.0", "16000", sampleIcons, itzAngleRenderer, null, null,
                true, false, false, false, false);
        Map<String, byte[]> itzOs7Map = entries(itzOs7Out.toByteArray(), "ITZ-OS7");
        String itzOs7ClkManifest = new String(itzOs7Map.get("icons/dynamic_icon/com.android.BBKClock/manifest.xml"), StandardCharsets.UTF_8);
        String itzOs7WeatherManifest = new String(itzOs7Map.get("icons/dynamic_icon/com.vivo.weather/manifest.xml"), StandardCharsets.UTF_8);
        check((itzOs7Map.get("icons/dynamic_icon/com.android.BBKClock/clock_hour.png")[4] & 0xFF) == 180
                && (itzOs7Map.get("icons/dynamic_icon/com.android.BBKClock/clock_minute.png")[4] & 0xFF) == 0
                && (itzOs7Map.get("icons/dynamic_icon/com.android.BBKClock/clock_dial_center.png")[4] & 0xFF) == 0
                && (itzOs7Map.get("icons/dynamic_icon/com.android.BBKClock/clock_minute_2x2.png")[4] & 0xFF) == 0
                && itzOs7ClkManifest.contains("<enableClock>false</enableClock>")
                && itzOs7WeatherManifest.contains("<weatherEnabled>false</weatherEnabled>"),
                "vivoLegacy1x1ClockHands=false 时 1x1 min/center 须为 0°、hour 为 180°、enableClock=false 且 weatherEnabled=false");
        // Verify OS7 calendar_bg_1x1 adaptation end-to-end via ThemeArchive.write on a 64x64 red-header/white-card PNG.
        java.awt.image.BufferedImage calImg = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 2; y < 62; y++) {
            for (int x = 2; x < 62; x++) {
                calImg.setRGB(x, y, y < 21 ? 0xFFC33732 : 0xFFF8F8FA);
            }
        }
        ByteArrayOutputStream calBuf = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(calImg, "PNG", calBuf);
        byte[] calTestPng = calBuf.toByteArray();
        Set<String> calOnlySet = Collections.singleton("dynamic/calendar_bg.png");
        ThemeArchive.Renderer calOnlyRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return calOnlySet.contains(relPath); }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(calTestPng); }
        };
        ByteArrayOutputStream calItzOut = new ByteArrayOutputStream();
        ThemeArchive.write(calItzOut, ThemeArchive.Format.ITZ, "CalAdapt", "CalAdapt",
                "Brhiza", "1.0", "16000", sampleIcons, calOnlyRenderer, null, null, true);
        Map<String, byte[]> calItzMap = entries(calItzOut.toByteArray(), "ITZ-CAL-ADAPT");
        check(Arrays.equals(calItzMap.get("icons/dynamic_icon/com.bbk.calendar/calendar_bg.png"), calTestPng),
                "OS4 calendar_bg.png 不应被 OS7 适配器改动");
        java.awt.image.BufferedImage adaptedLight = javax.imageio.ImageIO.read(
                new ByteArrayInputStream(calItzMap.get("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png")));
        java.awt.image.BufferedImage adaptedDark = javax.imageio.ImageIO.read(
                new ByteArrayInputStream(calItzMap.get("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_0.png")));
        check(adaptedLight != null && adaptedDark != null, "adaptOs7CalendarBgPng 输出解码失败");
        int lwRgb = adaptedLight.getRGB(32, 14);
        int lwR = (lwRgb >> 16) & 0xFF, lwG = (lwRgb >> 8) & 0xFF, lwB = lwRgb & 0xFF;
        double lightWeekLum = 0.2126 * lwR + 0.7152 * lwG + 0.0722 * lwB;
        int cornerRgb = adaptedLight.getRGB(0, 0);
        check(lightWeekLum >= 175.0
                && lwR > lwG + 50
                && lwR > lwB + 50
                && ((cornerRgb >>> 24) & 0xFF) == 255,
                "OS7 浅色日历适配异常：weekLum=" + lightWeekLum + ", rgb=" + lwR + "," + lwG + "," + lwB + ", cornerA=" + ((cornerRgb >>> 24) & 0xFF));
        java.awt.image.BufferedImage itzMask = javax.imageio.ImageIO.read(
                new ByteArrayInputStream(calItzMap.get("launcher/icon_mask.png")));
        check(itzMask != null && itzMask.getWidth() == 168 && itzMask.getHeight() == 168,
                "纯图标 ITZ 须携带 168x168 launcher/icon_mask.png");
        int maskMinX = 168, maskMaxX = -1;
        for (int mx = 0; mx < 168; mx++) {
            if (((itzMask.getRGB(mx, 84) >>> 24) & 0xFF) > 0) {
                if (mx < maskMinX) maskMinX = mx;
                if (mx > maskMaxX) maskMaxX = mx;
            }
        }
        check((maskMaxX - maskMinX + 1) >= 136,
                "launcher/icon_mask.png 占幅须 >= 80%，实际=" + (maskMaxX - maskMinX + 1) + "/168");
        int dwRgb = adaptedDark.getRGB(32, 14);
        int ddRgb = adaptedDark.getRGB(32, 36);
        double darkWeekLum = 0.2126 * ((dwRgb >> 16) & 0xFF) + 0.7152 * ((dwRgb >> 8) & 0xFF) + 0.0722 * (dwRgb & 0xFF);
        double darkDateLum = 0.2126 * ((ddRgb >> 16) & 0xFF) + 0.7152 * ((ddRgb >> 8) & 0xFF) + 0.0722 * (ddRgb & 0xFF);
        check(darkWeekLum <= 95.0 && darkDateLum <= 95.0,
                "OS7 深色日历适配异常：weekLum=" + darkWeekLum + ", dateLum=" + darkDateLum);
        // Verify explicit vendor-specific calendar_bg_vivo / calendar_bg_vivo_dark bypass adaptOs7CalendarBgPng verbatim.
        byte[] vivoCalLight = new byte[]{0x11, 0x22, 0x33, 0x44};
        byte[] vivoCalDark = new byte[]{0x55, 0x66, 0x77, 0x08};
        Set<String> vivoCalSet = new HashSet<>(Arrays.asList(
                "dynamic/calendar_bg.png", "dynamic/calendar_bg_vivo.png", "dynamic/calendar_bg_vivo_dark.png"));
        ThemeArchive.Renderer vivoCalRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return vivoCalSet.contains(relPath); }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException {
                if ("dynamic/calendar_bg_vivo.png".equals(relPath)) out.write(vivoCalLight);
                else if ("dynamic/calendar_bg_vivo_dark.png".equals(relPath)) out.write(vivoCalDark);
                else out.write(calTestPng);
            }
        };
        ByteArrayOutputStream vivoCalOut = new ByteArrayOutputStream();
        ThemeArchive.write(vivoCalOut, ThemeArchive.Format.ITZ, "VivoCal", "VivoCal",
                "Brhiza", "1.0", "16000", sampleIcons, vivoCalRenderer, null, null, true);
        Map<String, byte[]> vivoCalMap = entries(vivoCalOut.toByteArray(), "ITZ-VIVO-CAL");
        check(Arrays.equals(vivoCalMap.get("icons/dynamic_icon/com.bbk.calendar/calendar_bg.png"), calTestPng)
                && Arrays.equals(vivoCalMap.get("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_0.png"), vivoCalLight)
                && Arrays.equals(vivoCalMap.get("icons/dynamic_icon/com.bbk.calendar/calendar_bg_1x1_1.png"), vivoCalLight)
                && Arrays.equals(vivoCalMap.get("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_0.png"), vivoCalDark)
                && Arrays.equals(vivoCalMap.get("icons/dynamic_icon/com.bbk.calendar/dark/calendar_bg_1x1_1.png"), vivoCalDark),
                "calendar_bg_vivo/_dark 存在时 OS7 须原样使用且不串台 OS4 calendar_bg.png");
        // Verify !hasSecond still emits valid transparent PNG stubs for clock_dial_center*.
        Set<String> noSecSet = new HashSet<>(fullDynSet);
        noSecSet.remove("dynamic/clock_second.png");
        ThemeArchive.Renderer noSecRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return noSecSet.contains(relPath); }
            public byte[] readDynamicMeta() { return metaJson; }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(new byte[]{7, 8, (byte) size, (byte) inset}); }
        };
        ByteArrayOutputStream noSecOut = new ByteArrayOutputStream();
        ThemeArchive.write(noSecOut, ThemeArchive.Format.ITZ, "NoSec", "NoSec",
                "Brhiza", "1.0", "16000", sampleIcons, noSecRenderer, null, null, true);
        Map<String, byte[]> noSecMap = entries(noSecOut.toByteArray(), "ITZ-NOSEC");
        for (String ck : new String[]{
                "icons/dynamic_icon/com.android.BBKClock/clock_dial_center.png",
                "icons/dynamic_icon/com.android.BBKClock/clock_dial_center_2x2.png",
                "icons/dynamic_icon/com.android.BBKClock/dark/clock_dial_center_2x2.png"
        }) {
            byte[] stub = noSecMap.get(ck);
            check(stub != null && stub.length > 8 && (stub[0] & 0xFF) == 0x89 && stub[1] == 0x50,
                    "!hasSecond 时须输出透明 PNG 占位：" + ck);
        }
        check(itzWeatherManifest.contains("<weatherEnabled>true</weatherEnabled>")
                && itzWeatherManifest.contains("<version>3</version>")
                && !itzWeatherManifest.contains("<enableWeather>")
                && itzWeatherManifest.contains("<degreetextcolor>16777215</degreetextcolor>")
                && itzWeatherManifest.contains("<degreetextcolorcloudy>16777215</degreetextcolorcloudy>")
                && itzWeatherManifest.contains("<temperatureleftoffset>-23</temperatureleftoffset>")
                && itzWeatherManifest.contains("<temperaturetopoffset>-48</temperaturetopoffset>")
                && itzWeatherManifest.contains("<temperatureleftoffset_46>-21</temperatureleftoffset_46>")
                && itzWeatherManifest.contains("<temperaturetopoffset_46>-50</temperaturetopoffset_46>")
                && itzWeatherManifest.contains("<tempnumtextsize>54</tempnumtextsize>")
                && itzWeatherManifest.contains("<tempoctextsize>30</tempoctextsize>")
                && itzWeatherManifest.contains("<tempocfontweight>280</tempocfontweight>")
                && itzWeatherManifest.contains("<tempnumtextsize_46>55</tempnumtextsize_46>")
                && itzWeatherManifest.contains("<tempoctextsize_46>33</tempoctextsize_46>")
                && itzWeatherManifest.contains("<background>dynamic_weather_bg.png</background>"),
                "ITZ 动态天气 v3 manifest 异常: " + itzWeatherManifest);
        // Verify renderVivoWeatherSprite hook is called for the 8 state sprites and NOT for dynamic_weather_bg.png.
        List<String> capsuleCalls = new ArrayList<>();
        ThemeArchive.Renderer capsuleRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return fullDynSet.contains(relPath); }
            public byte[] readDynamicMeta() { return "{\"weatherTextColor\":\"#FF2C2623\",\"weatherPillFill\":\"#F7FDF8EE\"}".getBytes(StandardCharsets.UTF_8); }
            public boolean renderVivoWeatherSprite(String relPath, int targetSize, int targetInset, OutputStream out) throws IOException {
                capsuleCalls.add(relPath);
                out.write(new byte[]{9, 8, 7, (byte) targetSize});
                return true;
            }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(new byte[]{7, 8, (byte) size}); }
        };
        ByteArrayOutputStream capWeatherOut = new ByteArrayOutputStream();
        ThemeArchive.write(capWeatherOut, ThemeArchive.Format.ITZ, "CapW", "CapW",
                "Brhiza", "1.0", "16000", sampleIcons, capsuleRenderer, null, null, true);
        Map<String, byte[]> capWeatherMap = entries(capWeatherOut.toByteArray(), "ITZ-CAPW");
        check(capsuleCalls.size() == 8, "renderVivoWeatherSprite 应调用 8 次（态图），实际 " + capsuleCalls.size());
        check(Arrays.equals(capWeatherMap.get("icons/dynamic_icon/com.vivo.weather/dynamic_weather_sun.png"), new byte[]{9, 8, 7, (byte) 240}),
                "动态天气态图须写入 renderVivoWeatherSprite 结果");
        check(Arrays.equals(capWeatherMap.get("icons/dynamic_icon/com.vivo.weather/dynamic_weather_bg.png"), new byte[]{7, 8, (byte) 240}),
                "dynamic_weather_bg.png 不得调用胶囊叠加");

        // Verify icon-only ITZ honors theme.json folderCornerRadius & weatherBgTransparent emits transparent PNG.
        ThemeArchive.Renderer transAndRadiusRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return fullDynSet.contains(relPath); }
            public byte[] readDynamicMeta() {
                return "{\"weatherBgTransparent\":true,\"weatherTextColor\":\"#FFFFFFFF\"}".getBytes(StandardCharsets.UTF_8);
            }
            public byte[] readFullThemeMeta() {
                return "{\"launcher\":{\"folderCornerRadius\":4}}".getBytes(StandardCharsets.UTF_8);
            }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException {
                out.write(new byte[]{7, 8, (byte) size});
            }
        };
        ByteArrayOutputStream iconOnlyRadOut = new ByteArrayOutputStream();
        ThemeArchive.write(iconOnlyRadOut, ThemeArchive.Format.ITZ, "RadTrans", "RadTrans",
                "Brhiza", "1.0", "16000", sampleIcons, transAndRadiusRenderer, null, null, true, false);
        Map<String, byte[]> radTransMap = entries(iconOnlyRadOut.toByteArray(), "ITZ-RADTRANS");
        String radXml = new String(radTransMap.get("launcher/iconsize.xml"), StandardCharsets.UTF_8);
        String radXml3 = new String(radTransMap.get("launcher/xxxhdpi/iconsize.xml"), StandardCharsets.UTF_8);
        check(radXml.contains("<defaultvariableiconradius>14</defaultvariableiconradius>")
                && radXml3.contains("<defaultvariableiconradius>20</defaultvariableiconradius>"),
                "非完整主题 ITZ 应读取 theme.json folderCornerRadius=4 -> 14/20: " + radXml);
        byte[] transBgBytes = radTransMap.get("icons/dynamic_icon/com.vivo.weather/dynamic_weather_bg.png");
        check(transBgBytes != null && transBgBytes.length > 8 && !Arrays.equals(transBgBytes, new byte[]{7, 8, (byte) 240})
                && (transBgBytes[0] & 0xFF) == 0x89 && transBgBytes[1] == 0x50,
                "weatherBgTransparent=true 时 Vivo dynamic_weather_bg.png 应输出透明 PNG 而非素材图");

        ByteArrayOutputStream colorFullOut = new ByteArrayOutputStream();
        ThemeArchive.Result colorFullRes = ThemeArchive.write(colorFullOut, ThemeArchive.Format.COLOR, "Full", "Full",
                "Brhiza", "1.0", "16000", sampleIcons, fullDynRenderer, null, null, true);
        check(colorFullRes.dynamicWritten == 2, "COLOR 动态日历与时钟应写入 2 组");
        Map<String, byte[]> colorFullInner = entries(entries(colorFullOut.toByteArray(), "COLOR-FULL").get("icons"), "COLOR-FULL:icons");
        String colorClkXml = new String(colorFullInner.get("fancy_icons/ic_launcher_clock/manifest.xml"), StandardCharsets.UTF_8);
        String colorCalXml = new String(colorFullInner.get("fancy_icons/ic_launcher_calender/manifest.xml"), StandardCharsets.UTF_8);
        check(colorFullInner.containsKey("fancy_icons/ic_launcher_calender/manifest.xml")
                && !colorFullInner.containsKey("fancy_icons/ic_launcher_calendar/manifest.xml")
                && colorFullInner.containsKey("fancy_icons/ic_launcher_calender/images/drawable-xxhdpi/icon_bg.png")
                && colorCalXml.contains("width=\"190\"") && colorCalXml.contains("height=\"190\"")
                && colorCalXml.contains("screenWidth=\"1080\"") && colorCalXml.contains("DateTime.Hour")
                && !colorCalXml.contains("VariableBinders") && !colorCalXml.contains("BroadcastBinder")
                && colorFullInner.containsKey("fancy_icons/ic_launcher_clock/manifest.xml")
                && colorFullInner.containsKey("fancy_icons/ic_launcher_clock/images/drawable-xxhdpi/clock_day_bg.png")
                && colorFullInner.containsKey("fancy_icons/ic_launcher_clock/images/drawable-xxhdpi/clock_day_hour.png")
                && colorFullInner.containsKey("fancy_icons/ic_launcher_clock/images/drawable-xxhdpi/clock_day_minute.png")
                && colorClkXml.contains("angle=") && colorClkXml.contains("centerX=") && colorClkXml.contains("centerY=")
                && colorClkXml.contains("frameRate=\"0\"") && colorClkXml.contains("DateTime.Minute"),
                "COLOR fancy_icons 缺失或日历/时钟 manifest 协议异常: " + colorCalXml + " / " + colorClkXml);

        ByteArrayOutputStream mvOut = new ByteArrayOutputStream();
        ThemeArchive.Result mvRes = ThemeArchive.write(mvOut, ThemeArchive.Format.MAGISK_VIVO, "VivoM", "VivoM",
                "Brhiza", "1.0", "16000", sampleIcons, fullDynRenderer, null, null, true);
        check(mvRes.dynamicWritten == 3, "MAGISK_VIVO 动态图标应写入 3 组，实际 " + mvRes.dynamicWritten);
        Map<String, byte[]> mvInner = entries(entries(mvOut.toByteArray(), "MAGISK_VIVO").get("icons"), "MAGISK_VIVO:icons");
        check(mvInner.containsKey("dynamic_icon/com.android.BBKClock/clock_dial_update.png")
                && mvInner.containsKey("dynamic_icon/com.android.BBKClock/clock_dial_2x2_0.png")
                && mvInner.containsKey("dynamic_icon/com.android.BBKClock/dark/clock_dial_2x2_1.png")
                && mvInner.containsKey("dynamic_icon/com.bbk.calendar/calendar_bg_update.png")
                && mvInner.containsKey("dynamic_icon/com.vivo.weather/dynamic_weather_sun_1x1.png")
                && mvInner.containsKey("dynamic_icon/com.vivo.weather/dark/dynamic_weather_sun_1x1.png"),
                "MAGISK_VIVO OS4/OS7 dynamic_icon 缺失");

        // Verify styled digits.ttf font + calendarUseBg override + weather pill XML.
        byte[] fakeFont = new byte[]{0, 1, 0, 0, 9, 9, 9, 9};
        byte[] styledMeta = ("{\"calendarUseBg\":true,\"calendarDateColor\":\"#262320\","
                + "\"weatherTextColor\":\"#262320\",\"weatherPillFill\":\"#F0FBF8F2\","
                + "\"weatherPillBorder\":\"#C8BEB0\",\"weatherPillBorderWidth\":1.5,\"weatherPillRadius\":16}")
                .getBytes(StandardCharsets.UTF_8);
        Set<String> styledSet = new HashSet<>(fullDynSet);
        styledSet.add("dynamic/digits.ttf");
        List<Integer> styledDays = new ArrayList<>();
        ThemeArchive.Renderer styledRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) {
                return styledSet.contains(relPath) || relPath.matches("calendar_d([1-9]|[12][0-9]|3[01])");
            }
            public byte[] readDynamicMeta() { return styledMeta; }
            public byte[] readDynamicFont() { return fakeFont; }
            public boolean renderStyledCalendarDay(int day, int size, int inset, OutputStream out) throws IOException {
                styledDays.add(day);
                out.write(new byte[]{9, (byte) day, (byte) size});
                return true;
            }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(new byte[]{7, 8, (byte) size}); }
        };

        ByteArrayOutputStream mtzStyledOut = new ByteArrayOutputStream();
        ThemeArchive.Result mtzStyledRes = ThemeArchive.write(mtzStyledOut, ThemeArchive.Format.MTZ, "Styled", "Styled",
                "Brhiza", "1.0", "16000", sampleIcons, styledRenderer, null, null, true);
        check(mtzStyledRes.dynamicWritten == 3 && styledDays.size() == 31, "MTZ 定制字体日历应实时合成 31 张");
        Map<String, byte[]> mtzStyledInner = entries(entries(mtzStyledOut.toByteArray(), "MTZ-STYLED").get("icons"), "MTZ-STYLED:icons");
        String weatherXml = new String(mtzStyledInner.get("fancy_icons/com.miui.weather2/manifest.xml"), StandardCharsets.UTF_8);
        check(mtzStyledInner.containsKey("fancy_icons/com.miui.weather2/digits.ttf")
                && Arrays.equals(mtzStyledInner.get("fancy_icons/com.miui.weather2/digits.ttf"), fakeFont)
                && weatherXml.contains("fontPath=\"digits.ttf\"")
                && weatherXml.contains("<Rectangle ")
                && weatherXml.contains("fillColor=\"#F0FBF8F2\"")
                && weatherXml.contains("cornerRadius=\"16,16\""),
                "MTZ 天气定制字体或胶囊 XML 异常: " + weatherXml);
        check(Arrays.equals(mtzStyledInner.get("fancy_icons/com.android.calendar/calendar_d_25.png"), new byte[]{9, 25, (byte) 182}),
                "calendarUseBg=true 应覆盖旧版 calendar_d25");

        styledDays.clear();
        ByteArrayOutputStream hwtStyledOut = new ByteArrayOutputStream();
        ThemeArchive.write(hwtStyledOut, ThemeArchive.Format.HWT, "Styled", "Styled",
                "Brhiza", "1.0", "16000", sampleIcons, styledRenderer, null, null, true);
        Map<String, byte[]> hwtStyledOuter = entries(hwtStyledOut.toByteArray(), "HWT-STYLED");
        check(!hwtStyledOuter.containsKey("com.huawei.android.launcher") && styledDays.size() == 31,
                "HWT 定制字体日历应免除 launcher 模块并合成 31 张");

        styledDays.clear();
        ByteArrayOutputStream itzStyledOut = new ByteArrayOutputStream();
        ThemeArchive.write(itzStyledOut, ThemeArchive.Format.ITZ, "Styled", "Styled",
                "Brhiza", "1.0", "16000", sampleIcons, styledRenderer, null, null, true);
        Map<String, byte[]> itzStyledOuter = entries(itzStyledOut.toByteArray(), "ITZ-STYLED");
        check(styledDays.size() == 31
                && itzStyledOuter.containsKey("icons/dynamic_icon/com.bbk.calendar/25.png")
                && new String(itzStyledOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("<dateimage>true</dateimage>")
                && new String(itzStyledOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("<weektextsize>0</weektextsize>")
                && new String(itzStyledOuter.get("icons/dynamic_icon/com.bbk.calendar/manifest.xml"), StandardCharsets.UTF_8)
                        .contains("<weektopoffset>-300</weektopoffset>"),
                "ITZ 定制字体日历应输出 31 张并置 dateimage=true");

        // Verify full-theme mode fallback when assets/theme/theme.json is absent.
        ByteArrayOutputStream noFullOut = new ByteArrayOutputStream();
        ThemeArchive.Result noFullRes = ThemeArchive.write(noFullOut, ThemeArchive.Format.MTZ, "NoFull", "NoFull",
                "Brhiza", "1.0", "16000", sampleIcons, renderer, null, null, false, true);
        check(noFullRes.fullThemeModules == 0, "无 theme.json 时 fullThemeModules 应为 0");

        // Verify full-theme mode across all 5 vendor formats (+ HNT 96 MiB & ITZ 2000-icon caps).
        byte[] fullThemeMeta = ("{\"schemaVersion\":1,\"style\":\"toast\",\"displayName\":\"吐司拟物主题\","
                + "\"palette\":{\"accent\":\"#C86432\",\"qsActiveBg\":\"#C86432\",\"folderBgLight\":\"#CCFAF3E8\"},"
                + "\"lockscreen\":{\"clockColor\":\"#FFF8EE\",\"dateColor\":\"#E8D9C5\",\"unlockHint\":\"上滑解锁\",\"styleVariant\":\"skeuo\"},"
                + "\"launcher\":{\"folderCornerRadius\":22,\"indicatorActive\":\"#C86432\"}}")
                .getBytes(StandardCharsets.UTF_8);
        Set<String> fullThemeFiles = new HashSet<>(Arrays.asList(
                "theme/theme.json",
                "theme/wallpaper_home_light.webp", "theme/wallpaper_home_dark.webp",
                "theme/wallpaper_lock.webp", "theme/wallpaper_land.webp",
                "theme/folder_bg.png", "theme/folder_bg_dark.png",
                "theme/indicator_active.png", "theme/indicator_inactive.png",
                "theme/qs_tile_on.png", "theme/qs_tile_off.png", "theme/qs_tile_off_dark.png",
                "theme/status_battery_frame.png", "theme/lock_clock_frame.png", "theme/lock_badge.png",
                "theme/dial_btn.png", "theme/dial_btn_dark.png", "theme/dial_call.png",
                "theme/mms_bubble_out.png", "theme/mms_bubble_in.png",
                "theme/settings/wifi.png", "theme/settings/bt.png", "theme/settings/display.png",
                "theme/settings/sound.png", "theme/settings/battery.png", "theme/settings/storage.png",
                "theme/settings/security.png", "theme/settings/about.png",
                "theme/settings/fan.png", "theme/settings/jovi.png", "theme/settings/accessibility.png",
                "theme/camera_packet_icon.png"
        ));
        for (int i = 0; i <= 4; i++) {
            fullThemeFiles.add("theme/status_wifi_" + i + ".png");
            fullThemeFiles.add("theme/status_signal_" + i + ".png");
        }
        ThemeArchive.Renderer fullThemeRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasDynamicAsset(String relPath) { return fullDynSet.contains(relPath); }
            public byte[] readDynamicMeta() { return styledMeta; }
            public boolean hasFullThemeAsset(String relPath) { return fullThemeFiles.contains(relPath); }
            public byte[] readFullThemeMeta() { return fullThemeMeta; }
            public void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException {
                out.write(new byte[]{11, 22, 33, 44});
            }
            public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException {
                out.write(new byte[]{55, 66, 77, 88});
            }
            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException {
                out.write(new byte[]{7, 8, (byte) size});
            }
        };

        for (ThemeArchive.Format fmt : new ThemeArchive.Format[]{
                ThemeArchive.Format.ITZ, ThemeArchive.Format.HWT, ThemeArchive.Format.HNT,
                ThemeArchive.Format.MTZ, ThemeArchive.Format.COLOR}) {
            ByteArrayOutputStream fOut = new ByteArrayOutputStream();
            ThemeArchive.Result fRes = ThemeArchive.write(fOut, fmt, "完整主题测试", "Toast Full",
                    "Brhiza", "1.0", "16000", sampleIcons, fullThemeRenderer, null, null, true, true);
            int minMods = fmt == ThemeArchive.Format.HWT ? 9
                    : (fmt == ThemeArchive.Format.HNT ? 22
                    : (fmt == ThemeArchive.Format.MTZ ? 22
                    : (fmt == ThemeArchive.Format.COLOR ? 19 : 43)));
            check(fRes.fullThemeModules >= minMods, fmt + " fullThemeModules 过少: " + fRes.fullThemeModules);
            Map<String, byte[]> outerMap = entries(fOut.toByteArray(), fmt.name() + ":full");
            if (fmt == ThemeArchive.Format.HWT) {
                check(outerMap.containsKey("framework-res-hwext") && outerMap.containsKey("com.huawei.android.launcher")
                        && outerMap.containsKey("com.android.systemui") && outerMap.containsKey("com.android.contacts")
                        && outerMap.containsKey("com.android.mms") && outerMap.containsKey("com.android.incallui")
                        && outerMap.containsKey("com.android.phone") && outerMap.containsKey("com.android.server.telecom")
                        && outerMap.containsKey("com.huawei.phone.recorder")
                        && outerMap.containsKey("com.huawei.deskclock") && outerMap.containsKey("com.huawei.calendar")
                        && outerMap.containsKey("com.huawei.notepad") && outerMap.containsKey("com.huawei.filemanager")
                        && outerMap.containsKey("com.huawei.calculator") && outerMap.containsKey("com.huawei.photos")
                        && !outerMap.containsKey("com.huawei.contacts") && !outerMap.containsKey("com.android.settings"),
                        "HWT 完整 15 模块异常");
                check("HWTheme".equals(parseXml(outerMap.get("unlock/theme.xml")).getDocumentElement().getTagName())
                        && !outerMap.containsKey("unlock/lock_clock_frame.png"),
                        "HWT unlock 异常");
                Map<String, byte[]> hwFw = entries(outerMap.get("framework-res-hwext"), "HWT:fw");
                check("resources".equals(parseXml(hwFw.get("theme.xml")).getDocumentElement().getTagName())
                        && hwFw.keySet().stream().noneMatch(k -> k.startsWith("night/") || k.contains("/night/")),
                        "HWT framework-res-hwext 须为 <resources> 且无 night/");
            } else if (fmt == ThemeArchive.Format.HNT) {
                check(outerMap.containsKey("framework-res-hnext") && outerMap.containsKey("com.hihonor.android.launcher")
                        && outerMap.containsKey("com.android.systemui") && outerMap.containsKey("com.hihonor.contacts")
                        && outerMap.containsKey("com.hihonor.mms") && outerMap.containsKey("com.android.incallui")
                        && outerMap.containsKey("com.hihonor.filemanager") && outerMap.containsKey("com.hihonor.deskclock")
                        && outerMap.containsKey("com.hihonor.calendar") && outerMap.containsKey("com.android.phone")
                        && outerMap.containsKey("com.android.server.telecom") && outerMap.containsKey("com.hihonor.phone.recorder")
                        && outerMap.containsKey("com.hihonor.photos") && outerMap.containsKey("com.hihonor.systemmanager")
                        && outerMap.containsKey("com.hihonor.phoneservice") && outerMap.containsKey("com.hihonor.health")
                        && outerMap.containsKey("com.hihonor.magichome") && outerMap.containsKey("com.hihonor.parentcontrol")
                        && outerMap.containsKey("com.hihonor.assistant")
                        && outerMap.containsKey("com.android.systemui.status")
                        && outerMap.containsKey("com.hihonor.calculator") && outerMap.containsKey("com.hihonor.weather")
                        && outerMap.containsKey("com.hihonor.browser") && outerMap.containsKey("com.hihonor.music")
                        && !outerMap.containsKey("com.android.settings"),
                        "HNT 完整 26 模块异常");
                Map<String, byte[]> stMap = entries(outerMap.get("com.android.systemui.status"), "HNT:status");
                long stFileCount = stMap.keySet().stream().filter(k -> !k.endsWith("/")).count();
                check(stMap.containsKey("theme.xml") && stMap.containsKey("night/theme.xml")
                        && stMap.containsKey("res/drawable-xxhdpi/stat_sys_wifi_signal_4.png")
                        && stMap.containsKey("res/drawable-xxhdpi/stat_sys_wifi7_signal_4.png")
                        && stMap.containsKey("res/drawable-xxhdpi/ic_statusbar_battery_supercharge.png")
                        && stFileCount == 37,
                        "HNT com.android.systemui.status 文件数异常: " + stFileCount);
                check("HnTheme".equals(parseXml(outerMap.get("unlock/theme.xml")).getDocumentElement().getTagName())
                        && !outerMap.containsKey("unlock/lock_clock_frame.png"),
                        "HNT unlock 异常");
                check(!new String(outerMap.get("description.xml"), StandardCharsets.UTF_8).contains("<screen>"),
                        "HNT 完整主题不应含 <screen>");
                Map<String, byte[]> launcherMap = entries(outerMap.get("com.hihonor.android.launcher"), "HNT:launcher");
                check(new String(launcherMap.get("theme.xml"), StandardCharsets.UTF_8).contains("calendar_dynamic_date"),
                        "HNT 完整主题合并动态日历时应保留 calendar_dynamic_date");
            } else if (fmt == ThemeArchive.Format.MTZ) {
                check(outerMap.containsKey("lockscreen") && outerMap.containsKey("clock_2x4")
                        && outerMap.containsKey("clock_2x2") && outerMap.containsKey("clock_1x2")
                        && outerMap.containsKey("com.android.deskclock")
                        && outerMap.containsKey("com.miui.calculator") && outerMap.containsKey("com.android.calendar")
                        && outerMap.containsKey("com.miui.notes") && outerMap.containsKey("com.miui.weather2")
                        && outerMap.containsKey("com.android.soundrecorder") && outerMap.containsKey("com.miui.player")
                        && outerMap.containsKey("com.android.browser") && outerMap.containsKey("com.miui.compass")
                        && outerMap.containsKey("com.miui.packageinstaller")
                        && outerMap.containsKey("com.android.fileexplorer") && outerMap.containsKey("com.android.thememanager")
                        && outerMap.containsKey("com.miui.gallery") && outerMap.containsKey("com.miui.powerkeeper")
                        && outerMap.containsKey("com.android.incallui")
                        && outerMap.containsKey("miui.systemui.plugin") && outerMap.containsKey("com.android.systemui")
                        && outerMap.containsKey("com.android.settings") && outerMap.containsKey("com.android.contacts")
                        && outerMap.containsKey("com.android.mms") && outerMap.containsKey("com.miui.securitycenter")
                        && outerMap.containsKey("framework-res") && outerMap.containsKey("framework-miui-res")
                        && outerMap.get("com.miui.home").length > 22, "MTZ 完整官方 28 模块缺失");
                String mtzDesc = new String(outerMap.get("description.xml"), StandardCharsets.UTF_8);
                check(mtzDesc.contains("<miuiAdapterVersion>3.1</miuiAdapterVersion>"), "MTZ miuiAdapterVersion 须为 3.1");
                Map<String, byte[]> plugMap = entries(outerMap.get("miui.systemui.plugin"), "MTZ:plugin");
                String plugXml = new String(plugMap.get("theme_values.xml"), StandardCharsets.UTF_8);
                check(plugXml.contains("template=\"LightTemplate\"") && plugXml.contains("qs_card_enabled_color"),
                        "MTZ miui.systemui.plugin 模板或键值异常");
                Map<String, byte[]> mLs = entries(outerMap.get("lockscreen"), "MTZ:lockscreen");
                String mLsXml = new String(mLs.get("advance/manifest.xml"), StandardCharsets.UTF_8);
                check(mLsXml.contains("clock_mode") && mLsXml.contains("#battery_level"),
                        "MTZ v11 锁屏缺少 clock_mode 或 #battery_level");
                Map<String, byte[]> mClk = entries(outerMap.get("clock_2x4"), "MTZ:clock_2x4");
                check(new String(mClk.get("advance/manifest.xml"), StandardCharsets.UTF_8).contains("widget_mode"),
                        "MTZ v11 clock_2x4 缺少 widget_mode");
                Map<String, byte[]> mClk2 = entries(outerMap.get("clock_2x2"), "MTZ:clock_2x2");
                check(new String(mClk2.get("advance/manifest.xml"), StandardCharsets.UTF_8).contains("widget_mode"),
                        "MTZ v12 clock_2x2 缺少 widget_mode");
            } else if (fmt == ThemeArchive.Format.ITZ) {
                check(outerMap.containsKey("lockscreen") && outerMap.containsKey("com.android.systemui")
                        && outerMap.containsKey("com.vivo.systemuiplugin") && outerMap.containsKey("com.vivo.widget.gallery")
                        && outerMap.containsKey("vivo") && outerMap.containsKey("com.bbk.launcher2")
                        && outerMap.containsKey("com.android.dialer") && outerMap.containsKey("com.android.contacts")
                        && outerMap.containsKey("com.android.incallui") && outerMap.containsKey("com.android.mms")
                        && outerMap.containsKey("com.android.filemanager") && outerMap.containsKey("com.android.BBKClock")
                        && outerMap.containsKey("com.android.bbkcalculator") && outerMap.containsKey("com.android.packageinstaller")
                        && outerMap.containsKey("com.vivo.notes") && outerMap.containsKey("com.android.notes")
                        && outerMap.containsKey("com.vivo.gallery") && outerMap.containsKey("com.vivo.browser")
                        && outerMap.containsKey("com.android.bbkmusic") && outerMap.containsKey("com.bbk.calendar")
                        && outerMap.containsKey("com.vivo.soundrecorder") && outerMap.containsKey("com.android.bbksoundrecorder")
                        && outerMap.containsKey("com.iqoo.secure") && outerMap.containsKey("com.vivo.imanager")
                        && outerMap.containsKey("com.vivo.musicwidgetmix") && outerMap.containsKey("com.vivo.widgetweather")
                        && outerMap.containsKey("com.vivo.doubletimezoneclock") && outerMap.containsKey("com.vivo.widget.timemanager")
                        && outerMap.containsKey("com.vivo.wallet") && outerMap.containsKey("com.vivo.weather")
                        && outerMap.containsKey("com.vivo.compass")
                        && outerMap.containsKey("com.vivo.originui.aar") && outerMap.containsKey("com.vivo.originui")
                        && outerMap.containsKey("originui") && outerMap.containsKey("launcher/app_group_info.xml")
                        && outerMap.containsKey("com.vivo.puresearch") && outerMap.containsKey("framework-res"),
                        "ITZ 完整模块缺失");
                String fullIconSize = new String(outerMap.get("launcher/iconsize.xml"), StandardCharsets.UTF_8);
                String fullIconSize3x = new String(outerMap.get("launcher/xxxhdpi/iconsize.xml"), StandardCharsets.UTF_8);
                check(fullIconSize.contains("<iconsneedredraw>0</iconsneedredraw>")
                        && fullIconSize3x.contains("<iconsneedredraw>0</iconsneedredraw>")
                        && fullIconSize3x.contains("<shape>0</shape>"),
                        "ITZ 非方框风格 iconsize.xml 应禁用二次重绘并设 <shape>0</shape>");
                byte[] fangwuMeta = ("{\"schemaVersion\":1,\"style\":\"fangwu\",\"displayName\":\"吐司方物主题\"}")
                        .getBytes(StandardCharsets.UTF_8);
                ThemeArchive.FullThemeMeta parsedFangwu = ThemeArchive.FullThemeMeta.parse(fangwuMeta);
                // Confirm ThemeArchive keeps <shape>0</shape> for fangwu/ios6 xxxhdpi iconsize.xml so icons aren't re-clipped.
                ByteArrayOutputStream fwOut = new ByteArrayOutputStream();
                ThemeArchive.write(fwOut, ThemeArchive.Format.ITZ, "方物测试", "Fangwu Test",
                        "Brhiza", "1.0", "16000", sampleIcons, new ThemeArchive.Renderer() {
                            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
                            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
                            public boolean hasFullThemeAsset(String relPath) { return fullThemeFiles.contains(relPath); }
                            public byte[] readFullThemeMeta() { return fangwuMeta; }
                            public void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{11, 22, 33, 44}); }
                            public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{55, 66, 77, 88}); }
                        }, null, null, false, true);
                Map<String, byte[]> fwMap = entries(fwOut.toByteArray(), "ITZ:fangwu");
                String fw3x = new String(fwMap.get("launcher/xxxhdpi/iconsize.xml"), StandardCharsets.UTF_8);
                check(parsedFangwu.style.equals("fangwu")
                        && fw3x.contains("<iconsneedredraw>0</iconsneedredraw>")
                        && fw3x.contains("<shape>0</shape>"),
                        "ITZ fangwu xxxhdpi iconsize.xml 应设 <shape>0</shape> 且禁用二次重绘");
                byte[] ios6Meta = ("{\"schemaVersion\":1,\"style\":\"ios6\",\"displayName\":\"吐司水晶主题\"}")
                        .getBytes(StandardCharsets.UTF_8);
                ByteArrayOutputStream ios6Out = new ByteArrayOutputStream();
                ThemeArchive.write(ios6Out, ThemeArchive.Format.ITZ, "水晶测试", "Ios6 Test",
                        "Brhiza", "1.0", "16000", sampleIcons, new ThemeArchive.Renderer() {
                            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
                            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
                            public boolean hasFullThemeAsset(String relPath) { return fullThemeFiles.contains(relPath); }
                            public byte[] readFullThemeMeta() { return ios6Meta; }
                            public boolean allowDynamicSlot(String slot) { return !"calendar".equals(slot); }
                            public boolean hasDynamicAsset(String relPath) {
                                return "dynamic/calendar_bg.png".equals(relPath)
                                        || "dynamic/digits.ttf".equals(relPath)
                                        || "dynamic/clock_dial.png".equals(relPath)
                                        || "dynamic/clock_hour.png".equals(relPath)
                                        || "dynamic/clock_minute.png".equals(relPath);
                            }
                            public void dynamicAsset(String relPath, int size, int inset, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
                            public byte[] readDynamicFont() { return new byte[]{0, 1}; }
                            public void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{11, 22, 33, 44}); }
                            public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{55, 66, 77, 88}); }
                        }, null, null, true, true);
                Map<String, byte[]> ios6Map = entries(ios6Out.toByteArray(), "ITZ:ios6");
                String ios63x = new String(ios6Map.get("launcher/xxxhdpi/iconsize.xml"), StandardCharsets.UTF_8);
                check(ios63x.contains("<iconsneedredraw>0</iconsneedredraw>")
                        && ios63x.contains("<shape>0</shape>"),
                        "ITZ ios6 xxxhdpi iconsize.xml 应设 <shape>0</shape> 且禁用二次重绘");
                check(!ios6Map.keySet().stream().anyMatch(k -> k.startsWith("icons/dynamic_icon/com.bbk.calendar/")),
                        "allowDynamicSlot(calendar)=false 时不应写入动态日历");
                check(ios6Map.containsKey("icons/dynamic_icon/com.android.BBKClock/clock_dial.png"),
                        "allowDynamicSlot(clock)=true 时应保留动态时钟");
                Map<String, byte[]> lsMap = entries(outerMap.get("lockscreen"), "ITZ:lockscreen");
                check(lsMap.size() == 1 && lsMap.containsKey("lockscreen.itz"),
                        "ITZ lockscreen 外层须仅含 lockscreen.itz，实际：" + lsMap.keySet());
                Map<String, byte[]> lsItz = entries(lsMap.get("lockscreen.itz"), "ITZ:lockscreen.itz");
                check(lsItz.containsKey("preview/preview_lockscreen_0.jpg")
                        && lsItz.containsKey("preview/preview_lockscreen_1.jpg"),
                        "ITZ lockscreen.itz 缺少双预览图");
                String lsDesc = new String(lsItz.get("description.xml"), StandardCharsets.UTF_8);
                check(lsDesc.contains("<![CDATA[-12]]>") && lsDesc.contains("<![CDATA[1720772889149]]>"),
                        "ITZ lockscreen.itz description.xml 缺少 -12 引擎标识");
                Map<String, byte[]> lsInner = entries(lsItz.get("lockscreen/1720772889149.zip"), "ITZ:lockscreen-inner");
                String vLsXml = new String(lsInner.get("manifest.xml"), StandardCharsets.UTF_8);
                check(vLsXml.contains("clock_mode") && vLsXml.contains("#battery_level")
                        && vLsXml.contains("max(#screen_height,2400)")
                        && vLsXml.contains("cornerRadius=\"3,3\"")
                        && vLsXml.contains("正在充电") && vLsXml.contains("min(max(#battery_level,0),100)*4.8")
                        && !vLsXml.contains("#FFD4A259") && !vLsXml.contains("#FFE8C280"),
                        "ITZ v11 锁屏或实时充电胶囊校验失败");
                Map<String, byte[]> vivoMap = entries(outerMap.get("vivo"), "ITZ:vivo");
                check(vivoMap.containsKey("vigour_bool_btn_handleft_normal_light.png")
                        && vivoMap.containsKey("vigour_preference_unround_bg_light.9.png")
                        && vivoMap.containsKey("vigour_list_search_bg_normal_light.9.png")
                        && vivoMap.containsKey("vigour_list_search_bar_bg_light.9.png"),
                        "ITZ vivo 缺少深层控件资源");
                check(!vivoMap.containsKey("res/drawable-sw360dp-xxhdpi/vigour_preference_round_bg_light.9.png"),
                        "ITZ 默认 OS6/7 模式不应写入 res/drawable-sw360dp-xxhdpi 点九图");
                byte[] rootPref = vivoMap.get("vigour_preference_round_bg_light.9.png");
                check(rootPref != null && !new String(rootPref, StandardCharsets.ISO_8859_1).contains("npTc"),
                        "ITZ 根目录卡片不应含 npTc 块");
                byte[] dlgBotL = vivoMap.get("vigour_dialog_bottom_light.9.png");
                byte[] dlgBotD = vivoMap.get("vigour_dialog_bottom_dark.9.png");
                check(dlgBotL != null && !new String(dlgBotL, StandardCharsets.ISO_8859_1).contains("npTc")
                        && dlgBotD != null && !new String(dlgBotD, StandardCharsets.ISO_8859_1).contains("npTc"),
                        "ITZ vivo 缺少 0-npTc vigour_dialog_bottom_{light,dark}.9.png");
                check(vivoMap.containsKey("vigour_dialog_full_light_os2.9.png"), "ITZ vivo 缺少 os2 弹窗背景");
                String vivoXml = new String(vivoMap.get("theme_values.xml"), StandardCharsets.UTF_8);
                check(vivoXml.contains("name=\"originui_dialog_background\"")
                        && vivoXml.contains("name=\"originui_button_fill_color_rom13_0\""),
                        "ITZ vivo 缺少 OriginUI 总闸门色键");
                Map<String, byte[]> recMap = entries(outerMap.get("com.android.bbksoundrecorder"), "ITZ:recorder");
                String recXml = new String(recMap.get("theme_values.xml"), StandardCharsets.UTF_8);
                check(!recXml.contains("name=\"window_background\"")
                        && recXml.contains("name=\"white_window_background_color\"")
                        && recXml.contains("name=\"os4_main_color\""),
                        "ITZ bbksoundrecorder 误含 window_background 或缺实证键");
                Map<String, byte[]> fmMap = entries(outerMap.get("com.android.filemanager"), "ITZ:fm");
                String fmXml = new String(fmMap.get("theme_values.xml"), StandardCharsets.UTF_8);
                Element fmRoot = parseXml(fmMap.get("theme_values.xml")).getDocumentElement();
                Map<String, String> fmCols = xmlColorMap(fmRoot);
                check(fmCols.get("global_theme_color_black").equals(fmCols.get("text_color_primary"))
                        && fmCols.get("common_bottom_text_pressed").startsWith("#4D"),
                        "ITZ filemanager 语义修复异常: " + fmXml);
                Map<String, byte[]> dlMap = entries(outerMap.get("com.android.dialer"), "ITZ:dialer");
                String dlXml = new String(dlMap.get("theme_values.xml"), StandardCharsets.UTF_8);
                check(!dlXml.contains("name=\"theme_fab_bg_color\""), "ITZ dialer 不应覆写透明 theme_fab_bg_color");
                Map<String, byte[]> ctMap = entries(outerMap.get("com.android.contacts"), "ITZ:contacts");
                Map<String, String> ctCols = xmlColorMap(parseXml(ctMap.get("theme_values.xml")).getDocumentElement());
                check(!ctCols.get("dialer_call_bg").equals(ctCols.get("calllog_fragment_statusbar_color_withtitle")),
                        "ITZ contacts dialer_call_bg 误用浅背景色: " + ctCols.get("dialer_call_bg"));
                Map<String, byte[]> mmsMap = entries(outerMap.get("com.android.mms"), "ITZ:mms");
                Map<String, String> mmsCols = xmlColorMap(parseXml(mmsMap.get("theme_values.xml")).getDocumentElement());
                check(mmsCols.get("mms_title_text_color").equals(mmsCols.get("from_context_font_color"))
                        && !mmsCols.get("mms_title_text_color").equals(mmsCols.get("compose_send_text_color")),
                        "ITZ mms mms_title_text_color 误用强调色: " + mmsCols.get("mms_title_text_color"));
                Map<String, byte[]> plugMap = entries(outerMap.get("com.vivo.systemuiplugin"), "ITZ:plugin");
                String plugXml = new String(plugMap.get("theme_values.xml"), StandardCharsets.UTF_8);
                check(plugXml.contains("<bool name=\"new_style\">true</bool>")
                        && plugXml.contains("vigour_color_track_gradient_startcolor"),
                        "ITZ plugin 缺少 new_style 或音量轨道渐变配色");
                Map<String, byte[]> sysMap = entries(outerMap.get("com.android.systemui"), "ITZ:sysui");
                String sysXml = new String(sysMap.get("theme_values.xml"), StandardCharsets.UTF_8);
                for (String sKey : new String[]{
                        "btn_statusbar_clean_normal_text_color", "btn_statusbar_clean_press_text_color",
                        "btn_statusbar_shield_normal_text_color", "btn_statusbar_shield_press_text_color",
                        "vivo_upslide_divider_background"
                }) {
                    check(sysXml.contains("name=\"" + sKey + "\""), "ITZ sysui 缺少配色键: " + sKey);
                }
                check(sysMap.containsKey("vivo_battery_engine_charge_20_19_color.png"),
                        "ITZ systemui 缺少快充电量帧");
                check(outerMap.keySet().stream().noneMatch(k -> k.startsWith("fonts/")), "ITZ 完整主题禁止包含 fonts/");
            } else if (fmt == ThemeArchive.Format.COLOR) {
                Element root = parseXml(outerMap.get("themeInfo.xml")).getDocumentElement();
                check("1".equals(tagText(root, "IsGlobalTheme")), "COLOR 完整主题 IsGlobalTheme 应为 1");
                check(outerMap.containsKey("assets") && outerMap.containsKey("lockscreen")
                        && outerMap.containsKey("com.android.launcher") && !outerMap.containsKey("com.oppo.launcher")
                        && outerMap.containsKey("com.android.systemui") && outerMap.containsKey("com.android.incallui")
                        && outerMap.containsKey("com.coloros.alarmclock") && outerMap.containsKey("com.coloros.calculator")
                        && outerMap.containsKey("com.coloros.calendar") && outerMap.containsKey("com.coloros.filemanager")
                        && outerMap.containsKey("com.coloros.note") && outerMap.containsKey("com.coloros.weather2")
                        && outerMap.containsKey("com.coloros.soundrecorder") && outerMap.containsKey("com.heytap.music")
                        && outerMap.containsKey("com.heytap.browser") && outerMap.containsKey("com.coloros.compass2")
                        && outerMap.containsKey("com.coloros.phonemanager") && outerMap.containsKey("com.coloros.gallery3d")
                        && outerMap.containsKey("com.oplus.battery") && outerMap.containsKey("com.oplus.notificationmanager")
                        && !outerMap.containsKey("framework-res"),
                        "COLOR 完整官方 20 声明（19 子模块）异常");
                Map<String, byte[]> cAssets = entries(outerMap.get("assets"), "COLOR:assets");
                check(cAssets.containsKey("colors.xml") && !cAssets.containsKey("assets/colors.xml"),
                        "COLOR assets 模块 colors.xml 须位于子包根目录");
                Map<String, byte[]> cLs = entries(outerMap.get("lockscreen"), "COLOR:lockscreen");
                for (String rm : new String[]{
                        "advance/manifest.xml", "advance/19x9/manifest.xml", "advance/20x9/manifest.xml",
                        "advance/11x5/manifest.xml", "advance/2x1/manifest.xml", "advance/7x3/manifest.xml",
                        "advance/13x6/manifest.xml", "advance/67x30/manifest.xml", "advance/301x135/manifest.xml",
                        "advance/403x180/manifest.xml", "advance/693x310/manifest.xml"
                }) {
                    byte[] rawM = cLs.get(rm);
                    check(rawM != null, "COLOR 锁屏缺少比例清单: " + rm);
                    String txtM = new String(rawM, StandardCharsets.UTF_8);
                    check(txtM.contains("clock_mode") && txtM.contains("#battery_level"),
                            "COLOR 锁屏清单缺少 clock_mode 或 #battery_level: " + rm);
                }
            } else if (fmt == ThemeArchive.Format.MTZ) {
                Map<String, byte[]> mLs = entries(outerMap.get("lockscreen"), "MTZ:lockscreen");
                String mLsXml = new String(mLs.get("advance/manifest.xml"), StandardCharsets.UTF_8);
                check(mLsXml.contains("clock_mode") && mLsXml.contains("#battery_level"),
                        "MTZ v11 锁屏缺少 clock_mode 或 #battery_level");
                Map<String, byte[]> mClk = entries(outerMap.get("clock_2x4"), "MTZ:clock_2x4");
                String mClkXml = new String(mClk.get("advance/manifest.xml"), StandardCharsets.UTF_8);
                check(mClkXml.contains("widget_mode"), "MTZ v11 clock_2x4 缺少 widget_mode");
            } else if (fmt == ThemeArchive.Format.HWT || fmt == ThemeArchive.Format.HNT) {
                String uXml = new String(outerMap.get("unlock/theme.xml"), StandardCharsets.UTF_8);
                check(uXml.contains("dynamicPath=\"lockscreen\""), fmt + " v11 unlock/theme.xml 缺少 dynamicPath");
                byte[] dLs = outerMap.get("unlock/lockscreen/manifest.xml");
                check(dLs != null, fmt + " v11 缺少 unlock/lockscreen/manifest.xml");
                String dLsXml = new String(dLs, StandardCharsets.UTF_8);
                check(dLsXml.contains("clock_mode") && dLsXml.contains("#battery_level"),
                        fmt + " v11 动态锁屏缺少 clock_mode 或 #battery_level");
                if (fmt == ThemeArchive.Format.HNT) {
                    check(outerMap.containsKey("com.hihonor.notepad")
                            && outerMap.containsKey("com.android.systemui.notification"),
                            "HNT v11 缺少 notepad 或 notification 模块");
                    Map<String, byte[]> np = entries(outerMap.get("com.hihonor.notepad"), "HNT:notepad");
                    check(parseXml(np.get("theme.xml")).getElementsByTagName("color").getLength() == 15,
                            "HNT notepad 配色键应为 15");
                    Map<String, byte[]> nf = entries(outerMap.get("com.android.systemui.notification"), "HNT:notification");
                    String nfXml = new String(nf.get("theme.xml"), StandardCharsets.UTF_8);
                    check(nfXml.contains("hnnotification_center_theme_color"),
                            "HNT notification 缺少 hnnotification_center_theme_color");
                }
            }
        }

        // Verify HNT 96 MiB cap & ITZ 2000-icon cap still hold in full-theme mode.
        ByteArrayOutputStream fullItzCap = new ByteArrayOutputStream();
        ThemeArchive.Result fullItzRes = ThemeArchive.write(fullItzCap, ThemeArchive.Format.ITZ, "CapFull", "CapFull",
                "Brhiza", "1.0", "16000", many, fullThemeRenderer, null, null, false, true);
        check(fullItzRes.written == 2000 && fullItzRes.limitSkipped == 50,
                "ITZ 完整主题数量上限截断异常: " + fullItzRes.written + "/" + fullItzRes.limitSkipped);

        ThemeArchive.Renderer fullBigRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(blob); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{1, 2}); }
            public boolean hasFullThemeAsset(String relPath) { return fullThemeFiles.contains(relPath); }
            public byte[] readFullThemeMeta() { return fullThemeMeta; }
            public void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{1, 2}); }
            public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{3, 4}); }
        };
        ByteArrayOutputStream fullHntCap = new ByteArrayOutputStream();
        ThemeArchive.Result fullHntRes = ThemeArchive.write(fullHntCap, ThemeArchive.Format.HNT, "BigFull", "BigFull",
                "Brhiza", "1.0", "16000", bigMap, fullBigRenderer, null, null, false, true);
        check(fullHntRes.written > 85 && fullHntRes.limitSkipped > 0 && fullHntCap.size() <= ThemeArchive.Format.HNT.maxBytes(),
                "HNT 完整主题 96 MiB 上限截断异常: written=" + fullHntRes.written + " bytes=" + fullHntCap.size());

        // Verify v9.0 clean Control Center: NO QS/CC/focus switch overrides, 20 battery keys + harmonious derived palette, kept music/footer/vol/power/lockscreen assets.
        byte[] fakeWebpOn = new byte[]{'R', 'I', 'F', 'F', 10, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', 'X'};
        byte[] fakePngOff = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 0};
        byte[] fakeVolLight = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2, 3, 4};
        byte[] fakeMusicBg = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 6, 6, 6, 6};
        byte[] fakeFooterVol = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 7, 7, 7, 7};
        byte[] fakePower = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 8, 8, 8, 8};
        Map<String, byte[]> v9Assets = new HashMap<>();
        // Deliberately include legacy qs/cc/focus assets to prove engine strips/ignores them in v9.0.
        v9Assets.put("theme/qs/qs_wifi_on.webp", fakeWebpOn);
        v9Assets.put("theme/qs/qs_wifi_off.png", fakePngOff);
        v9Assets.put("theme/qs/qs_monster_off.png", fakePngOff);
        v9Assets.put("theme/focus/sleep_on.webp", fakeWebpOn);
        v9Assets.put("theme/focus/sleep_off.png", fakePngOff);
        v9Assets.put("theme/cc/cc_setting.png", fakePngOff);
        v9Assets.put("theme/cc/cc_music_play.png", fakePngOff);
        v9Assets.put("theme/cc/cc_volume_speaker.png", fakePngOff);
        v9Assets.put("theme/cc/cc_focus_guide.png", fakePngOff);
        // Kept v9.0 assets
        v9Assets.put("theme/qs_music_tile_bg.png", fakeMusicBg);
        v9Assets.put("theme/footer_volume_bg.png", fakeFooterVol);
        v9Assets.put("theme/vol/vol_media_light.png", fakeVolLight);
        v9Assets.put("theme/vol/vol_media_mute_light.png", fakeVolLight);
        for (String pk : new String[]{"reboot", "shutdown", "sos", "update"}) {
            v9Assets.put("theme/power/" + pk + ".png", fakePower);
        }
        ThemeArchive.Renderer v9Renderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasFullThemeAsset(String relPath) {
                return fullThemeFiles.contains(relPath) || v9Assets.containsKey(relPath);
            }
            public byte[] readFullThemeMeta() { return fullThemeMeta; }
            public byte[] readFullThemeAssetBytes(String relPath) { return v9Assets.get(relPath); }
            public void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException {
                out.write(new byte[]{11, 22, 33, 44});
            }
            public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException {
                out.write(new byte[]{55, 66, 77, 88});
            }
        };
        ByteArrayOutputStream v9Out = new ByteArrayOutputStream();
        ThemeArchive.write(v9Out, ThemeArchive.Format.ITZ, "V90", "Toast V90",
                "Brhiza", "1.0", "16000", sampleIcons, v9Renderer, null, null, false, true);
        Map<String, byte[]> v9Outer = entries(v9Out.toByteArray(), "ITZ-V90");
        Map<String, byte[]> v9Plug = entries(v9Outer.get("com.vivo.systemuiplugin"), "ITZ-V90:plugin");
        Map<String, byte[]> v9Sys = entries(v9Outer.get("com.android.systemui"), "ITZ-V90:sysui");
        String v9PlugXml = new String(v9Plug.get("theme_values.xml"), StandardCharsets.UTF_8);
        for (String bKey : new String[]{
                "vivo_qs_battery_default_color", "vivo_qs_battery_click_color",
                "vivo_qs_battery_default_theme_bg_color", "vivo_qs_battery_default_theme_fill_color",
                "vivo_qs_battery_default_theme_bg_active_color", "vivo_qs_battery_default_theme_fill_active_color",
                "vivo_qs_battery_black_theme_bg_color", "vivo_qs_battery_black_thme_fill_color",
                "vivo_qs_battery_black_theme_bg_active_color", "vivo_qs_battery_black_thme_fill_active_color",
                "vivo_qs_battery_spring_theme_bg_color", "vivo_qs_battery_spring_thme_fill_color",
                "vivo_qs_battery_spring_theme_bg_active_color", "vivo_qs_battery_spring_thme_fill_active_color",
                "vivo_qs_battery_merge_normal_bg_color", "vivo_qs_battery_merge_normal_fill_color",
                "vivo_qs_battery_merge_dark_bg_color", "vivo_qs_battery_merge_dark_fill_color",
                "vivo_qs_battery_merge_bg_active_color", "vivo_qs_battery_merge_fill_active_color"
        }) {
            check(v9PlugXml.contains("name=\"" + bKey + "\""), "v9.0 plugin 缺少电池配色键: " + bKey);
        }
        check(v9PlugXml.contains("name=\"vivo_qs_battery_default_color\">#FF8C4E2B</color>")
                && v9PlugXml.contains("name=\"vivo_qs_battery_click_color\">#FFFFFDF9</color>")
                && v9PlugXml.contains("name=\"vivo_qs_battery_default_theme_bg_color\">#38C85A2B</color>")
                && v9PlugXml.contains("name=\"vivo_qs_battery_default_theme_fill_color\">#FF8C4E2B</color>")
                && v9PlugXml.contains("name=\"vivo_qs_battery_default_theme_fill_active_color\">#FFC85A2B</color>"),
                "toast v9.0 电池鲜明配色异常");
        for (String fn : v9Plug.keySet()) {
            check(!fn.startsWith("vivo_super_qs_")
                    && !fn.startsWith("vivo_quick_settings_")
                    && !fn.startsWith("vivo_qs_focus_mode_")
                    && !fn.startsWith("qs_control_center_music_icon_"),
                    "v9.0 plugin 不应包含开关/按钮覆盖图: " + fn);
        }
        for (String fn : v9Sys.keySet()) {
            check(!fn.startsWith("vivo_qs_focus_mode_"),
                    "v9.0 sysui 不应包含专注模式图标覆盖: " + fn);
        }
        check(Arrays.equals(v9Plug.get("control_center_music_qs_tile_bg.png"), fakeMusicBg), "v9.0 plugin 缺少音乐卡底图");
        check(Arrays.equals(v9Plug.get("vivo_footer_volume_bg.png"), fakeFooterVol), "v9.0 plugin 缺少底部音量背景");
        check(Arrays.equals(v9Plug.get("vivo_volume_ic_audio_vol.png"), fakeVolLight), "v9.0 plugin 音量图标应保留 vol/*");
        check(Arrays.equals(v9Sys.get("vivo_volume_ic_audio_vol.png"), fakeVolLight), "v9.0 sysui 音量图标应保留 vol/*");
        for (String pwFn : new String[]{"vivo_reboot_image.png", "vivo_shutdown_image.png", "vivo_shutdown_sos_button.png", "vivo_shutdown_dialog_update.png"}) {
            check(Arrays.equals(v9Plug.get(pwFn), fakePower) && Arrays.equals(v9Sys.get(pwFn), fakePower),
                    "v9.0 电源菜单图标缺失: " + pwFn);
        }

        // Verify derived 20-key battery palette for non-toast/sugar/voxel styles (e.g. light/liuli/dotmatrix).
        byte[] lightMeta = ("{\"schemaVersion\":1,\"style\":\"liuli\",\"displayName\":\"吐司琉璃主题\","
                + "\"palette\":{\"accent\":\"#2E86AB\",\"accentSecondary\":\"#1B5E7A\","
                + "\"surfaceLight\":\"#F0F7FA\",\"surfaceCardLight\":\"#FFFFFF\",\"textPrimaryDark\":\"#EAF6FA\"}}")
                .getBytes(StandardCharsets.UTF_8);
        ThemeArchive.Renderer liuliRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasFullThemeAsset(String relPath) { return fullThemeFiles.contains(relPath); }
            public byte[] readFullThemeMeta() { return lightMeta; }
            public void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{11, 22, 33, 44}); }
            public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{55, 66, 77, 88}); }
        };
        ByteArrayOutputStream liuliOut = new ByteArrayOutputStream();
        ThemeArchive.write(liuliOut, ThemeArchive.Format.ITZ, "Liuli90", "Liuli V90",
                "Brhiza", "1.0", "16000", sampleIcons, liuliRenderer, null, null, false, true);
        Map<String, byte[]> liuliPlug = entries(entries(liuliOut.toByteArray(), "ITZ-LIULI").get("com.vivo.systemuiplugin"), "ITZ-LIULI:plugin");
        String liuliXml = new String(liuliPlug.get("theme_values.xml"), StandardCharsets.UTF_8);
        check(liuliXml.contains("name=\"vivo_qs_battery_default_color\">#FF1B5E7A</color>")
                && liuliXml.contains("name=\"vivo_qs_battery_default_theme_bg_color\">#382E86AB</color>")
                && liuliXml.contains("name=\"vivo_qs_battery_default_theme_fill_active_color\">#FF2E86AB</color>")
                && liuliXml.contains("name=\"vivo_qs_battery_black_thme_fill_color\">#FFA8CFDE</color>")
                && liuliXml.contains("name=\"vivo_qs_battery_merge_dark_fill_color\">#FFB5D7E4</color>"),
                "v9.0 派生电池配色异常: " + liuliXml);

        // Verify v12.2 accentDark / accentPressedDark parsing, fallback, and dark XML output (mac84 B/W high contrast).
        byte[] macMeta = ("{\"schemaVersion\":1,\"style\":\"mac84\",\"displayName\":\"Mac84\","
                + "\"palette\":{\"accent\":\"#000000\",\"accentPressed\":\"#222222\","
                + "\"accentDark\":\"#FFFFFF\",\"accentPressedDark\":\"#CCCCCC\","
                + "\"surfaceLight\":\"#FFFFFF\",\"surfaceDark\":\"#000000\","
                + "\"surfaceCardLight\":\"#FFFFFF\",\"surfaceCardDark\":\"#000000\","
                + "\"textPrimaryLight\":\"#000000\",\"textPrimaryDark\":\"#FFFFFF\","
                + "\"textSecondaryLight\":\"#000000\",\"textSecondaryDark\":\"#FFFFFF\","
                + "\"qsActiveBg\":\"#000000\",\"qsIconActive\":\"#FFFFFF\",\"mmsBubbleOut\":\"#000000\",\"mmsBubbleOutText\":\"#FFFFFF\"}}")
                .getBytes(StandardCharsets.UTF_8);
        ThemeArchive.FullThemeMeta macParsed = ThemeArchive.FullThemeMeta.parse(macMeta);
        check("#FF000000".equals(macParsed.accent) && "#FFFFFFFF".equals(macParsed.accentDark)
                && "#FFCCCCCC".equals(macParsed.accentPressedDark), "mac84 accentDark/accentPressedDark 解析异常");
        ThemeArchive.FullThemeMeta legacyParsed = ThemeArchive.FullThemeMeta.parse(lightMeta);
        check(legacyParsed.accent.equals(legacyParsed.accentDark)
                && legacyParsed.accentPressed.equals(legacyParsed.accentPressedDark),
                "缺省 accentDark/accentPressedDark 应回退到 accent/accentPressed");
        byte[] partialDarkMeta = ("{\"palette\":{\"accent\":\"#0284C7\",\"accentPressed\":\"#0369A1\",\"accentDark\":\"#38BDF8\"}}")
                .getBytes(StandardCharsets.UTF_8);
        ThemeArchive.FullThemeMeta partialParsed = ThemeArchive.FullThemeMeta.parse(partialDarkMeta);
        check("#FF38BDF8".equals(partialParsed.accentDark) && !partialParsed.accentPressedDark.equals(partialParsed.accentPressed),
                "仅提供 accentDark 时 accentPressedDark 应基于 accentDark 压暗");

        ThemeArchive.Renderer macRenderer = new ThemeArchive.Renderer() {
            public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4}); }
            public void preview(int i, int c, int r, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{5, 6}); }
            public boolean hasFullThemeAsset(String relPath) { return fullThemeFiles.contains(relPath); }
            public byte[] readFullThemeMeta() { return macMeta; }
            public void themeImage(String relPath, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{11, 22, 33, 44}); }
            public void renderFullPreview(String kind, int w, int h, boolean png, OutputStream out) throws IOException { out.write(new byte[]{55, 66, 77, 88}); }
        };
        ByteArrayOutputStream macItz = new ByteArrayOutputStream();
        ThemeArchive.write(macItz, ThemeArchive.Format.ITZ, "Mac84", "Mac84", "Brhiza", "1.0", "16000", sampleIcons, macRenderer, null, null, false, true);
        Map<String, byte[]> macItzOuter = entries(macItz.toByteArray(), "MAC84-ITZ");
        Map<String, String> macVivoCols = xmlColorMap(parseXml(entries(macItzOuter.get("vivo"), "MAC84:vivo").get("theme_values.xml")).getDocumentElement());
        check("#FF000000".equals(macVivoCols.get("dialog_btn_text_normal_light"))
                && "#FFFFFFFF".equals(macVivoCols.get("dialog_btn_text_normal_dark")),
                "mac84 ITZ 深浅弹窗按钮强调色异常");
        ByteArrayOutputStream macMtz = new ByteArrayOutputStream();
        ThemeArchive.write(macMtz, ThemeArchive.Format.MTZ, "Mac84", "Mac84", "Brhiza", "1.0", "16000", sampleIcons, macRenderer, null, null, false, true);
        Map<String, byte[]> macSet = entries(entries(macMtz.toByteArray(), "MAC84-MTZ").get("com.android.settings"), "MAC84:settings");
        Map<String, String> macSetDay = xmlColorMap(parseXml(macSet.get("theme_values.xml")).getDocumentElement());
        Map<String, String> macSetNight = xmlColorMap(parseXml(macSet.get("nightmode/theme_values.xml")).getDocumentElement());
        check("#FF000000".equals(macSetDay.get("miuix_color_blue_light_primary_default"))
                && "#FFFFFFFF".equals(macSetNight.get("miuix_color_blue_light_primary_default"))
                && "#FFCCCCCC".equals(macSetNight.get("miuix_color_blue_light_primary_pressed")),
                "mac84 MTZ 日夜 accentDark/accentPressedDark 异常");
        ByteArrayOutputStream macHnt = new ByteArrayOutputStream();
        ThemeArchive.write(macHnt, ThemeArchive.Format.HNT, "Mac84", "Mac84", "Brhiza", "1.0", "16000", sampleIcons, macRenderer, null, null, false, true);
        Map<String, byte[]> macHnCal = entries(entries(macHnt.toByteArray(), "MAC84-HNT").get("com.hihonor.calendar"), "MAC84:hn-cal");
        Map<String, String> macCalDay = xmlColorMap(parseXml(macHnCal.get("theme.xml")).getDocumentElement());
        Map<String, String> macCalNight = xmlColorMap(parseXml(macHnCal.get("night/theme.xml")).getDocumentElement());
        check("#FF000000".equals(macCalDay.get("magic_functional_blue_custom_theme"))
                && "#FFFFFFFF".equals(macCalNight.get("magic_functional_blue_custom_theme"))
                && "#FFFFFFFF".equals(macCalDay.get("magic_accent_dark_custom_theme"))
                && "#FFFFFFFF".equals(macCalNight.get("magic_accent_dark_custom_theme")),
                "mac84 HNT 日夜 magic_functional_blue_custom_theme/magic_accent_dark_custom_theme 异常");
        Map<String, byte[]> macHnCt = entries(entries(macHnt.toByteArray(), "MAC84-HNT").get("com.hihonor.contacts"), "MAC84:hn-ct");
        Map<String, String> macCtNight = xmlColorMap(parseXml(macHnCt.get("night/theme.xml")).getDocumentElement());
        check("#FFFFFFFF".equals(macCtNight.get("magic_fab_bg_normal"))
                && "#FFCCCCCC".equals(macCtNight.get("magic_fab_bg_pressed"))
                && "#FF000000".equals(macCtNight.get("magic_fab_icon_start")),
                "mac84 HNT 暗色 FAB 对比度反转异常");

        // v12.3 ThemeStatusBar compact 10dp (30px) & 5-family verification
        check("sleek".equals(iconkit.ThemeStatusBar.styleFamily("toast"))
                && "soft".equals(iconkit.ThemeStatusBar.styleFamily("sugar"))
                && "pixel".equals(iconkit.ThemeStatusBar.styleFamily("mac84"))
                && "braun".equals(iconkit.ThemeStatusBar.styleFamily("braun"))
                && "deco".equals(iconkit.ThemeStatusBar.styleFamily("blackgold")),
                "ThemeStatusBar 5 大家族映射异常");
        check(iconkit.ThemeStatusBar.batterySize("normal")[0] == 42 && iconkit.ThemeStatusBar.batterySize("normal")[1] == 30
                && iconkit.ThemeStatusBar.batterySize("charge")[0] == 42
                && iconkit.ThemeStatusBar.batterySize("engine")[0] == 46
                && iconkit.ThemeStatusBar.batterySize("flash")[0] == 46
                && iconkit.ThemeStatusBar.batterySize("percent_in")[0] == 64
                && iconkit.ThemeStatusBar.batterySize("percent_in_charge")[0] == 64,
                "ThemeStatusBar 紧凑电池尺寸异常");
        byte[] bToast = iconkit.ThemeStatusBar.renderBattery(12, false, "charge", "toast", "#FF261E18");
        byte[] bSugar = iconkit.ThemeStatusBar.renderBattery(12, false, "charge", "sugar", "#FF261E18");
        byte[] bPixel = iconkit.ThemeStatusBar.renderBattery(12, false, "charge", "dotmatrix", "#FF261E18");
        byte[] bBraun = iconkit.ThemeStatusBar.renderBattery(12, false, "charge", "braun", "#FF261E18");
        byte[] bGold = iconkit.ThemeStatusBar.renderBattery(12, false, "charge", "blackgold", "#FF261E18");
        check(!Arrays.equals(bToast, bSugar) && !Arrays.equals(bToast, bPixel)
                && !Arrays.equals(bToast, bBraun) && !Arrays.equals(bToast, bGold)
                && !Arrays.equals(bPixel, bBraun),
                "ThemeStatusBar 5 大家族电池渲染应具备显著差异");
        Map<String, byte[]> macSysUi = entries(entries(macItz.toByteArray(), "MAC84-ITZ-SB").get("com.android.systemui"), "MAC84:sysui-sb");
        check(macSysUi.containsKey("vivo_wifi_signal_3.png")
                && macSysUi.containsKey("vivo_double_wifi_signal_3.png")
                && macSysUi.containsKey("vivo_wifi_unavailable.png")
                && macSysUi.containsKey("vivo_wifi_activity_in.png")
                && macSysUi.containsKey("vivo_wifi_activity_out.png")
                && macSysUi.containsKey("vivo_wifi_activity_inout.png")
                && macSysUi.containsKey("vivo_wifi_6_white.png")
                && macSysUi.containsKey("vivo_signal_strength_4_combine.png")
                && macSysUi.containsKey("vivo_signal_flightmode_sim2.png")
                && macSysUi.containsKey("vivo_bluetooth_connected_dark.png")
                && macSysUi.containsKey("stat_sys_dnd.png")
                && macSysUi.containsKey("stat_sys_vpn_ic.png")
                && macSysUi.containsKey("stat_sys_headset_mic.png")
                && macSysUi.containsKey("vivo_hd_white.png")
                && macSysUi.containsKey("vivo_volte.png"),
                "Vivo com.android.systemui 缺少完整紧凑状态栏图标");
        for (String name : new String[]{"vivo_wifi_activity_in.png", "vivo_wifi_activity_out.png", "vivo_wifi_activity_inout.png"}) {
            byte[] png = macSysUi.get(name);
            check(png != null && png.length >= 24
                    && png[12] == 'I' && png[13] == 'H' && png[14] == 'D' && png[15] == 'R',
                    name + " PNG IHDR 无效");
            int pw = ((png[16] & 0xFF) << 24) | ((png[17] & 0xFF) << 16) | ((png[18] & 0xFF) << 8) | (png[19] & 0xFF);
            int ph = ((png[20] & 0xFF) << 24) | ((png[21] & 0xFF) << 16) | ((png[22] & 0xFF) << 8) | (png[23] & 0xFF);
            check(pw == 42 && ph == 30, name + " 尺寸应为 42x30，实际为 " + pw + "x" + ph);
        }
        check(macSysUi.keySet().stream().filter(k -> k.startsWith("vivo_battery_") || k.startsWith("vivo_save_mode_battery_")).count() == 320,
                "Vivo 电池精灵数量应为 320");

        // Xiaomi HyperOS vs legacy MIUI auto-detection & transform_config profile switch
        check(!ThemeArchive.isLegacyMiuiSystem("OS1.0", "1", "V816", "15"), "HyperOS 1.0 不应判定为经典 MIUI");
        check(!ThemeArchive.isLegacyMiuiSystem("OS2.0", "2", "V816", "15"), "HyperOS 2.0 不应判定为经典 MIUI");
        check(!ThemeArchive.isLegacyMiuiSystem("OS3.0", "3", "V816", "16"), "HyperOS 3.0 不应判定为经典 MIUI");
        check(!ThemeArchive.isLegacyMiuiSystem("OS1.0", "", "V140", "14"), "存在 ro.mi.os.version.name 时应优先判定为澎湃 OS");
        check(!ThemeArchive.isLegacyMiuiSystem("", "2", "V140", "14"), "存在 ro.mi.os.version.code 时应优先判定为澎湃 OS");
        check(!ThemeArchive.isLegacyMiuiSystem("", "", "V816", "14"), "V816 应优先判定为澎湃 OS");
        check(!ThemeArchive.isLegacyMiuiSystem("", "", "", "15"), "ui.version.code>=15 应判定为澎湃 OS");
        check(!ThemeArchive.isLegacyMiuiSystem("", "", "", ""), "非小米/空属性应默认走澎湃 OS 精简配置");
        check(ThemeArchive.isLegacyMiuiSystem("", "", "V140", "14"), "MIUI 14 应判定为经典 MIUI");
        check(ThemeArchive.isLegacyMiuiSystem("", "", "V130", "13"), "MIUI 13 应判定为经典 MIUI");
        check(ThemeArchive.isLegacyMiuiSystem("", "", "V125", "11"), "MIUI 12.5 应判定为经典 MIUI");
        check(ThemeArchive.isLegacyMiuiSystem("", "", "V12", "10"), "MIUI 12 应判定为经典 MIUI");

        ByteArrayOutputStream legacyMtzOut = new ByteArrayOutputStream();
        ThemeArchive.write(legacyMtzOut, ThemeArchive.Format.MTZ, "Legacy", "Legacy", "Brhiza", "1.0",
                "16000", sampleIcons, renderer, null, null, false, false, false, true);
        Map<String, byte[]> legacyMtzOuter = entries(legacyMtzOut.toByteArray(), "LEGACY-MTZ");
        Element legacyDesc = parseXml(legacyMtzOuter.get("description.xml")).getDocumentElement();
        check("14".equals(tagText(legacyDesc, "uiVersion"))
                && "2.0".equals(tagText(legacyDesc, "miuiAdapterVersion")),
                "经典 MIUI MTZ 应写入 uiVersion=14 与 miuiAdapterVersion=2.0");
        Map<String, byte[]> legacyMtzInner = entries(legacyMtzOuter.get("icons"), "LEGACY-MTZ:icons");
        String legacyMtzTc = new String(legacyMtzInner.get("transform_config.xml"), StandardCharsets.UTF_8);
        check(legacyMtzTc.contains("<PointsMapping>")
                && legacyMtzTc.contains("OverridedIrregularContentWidth value=\"54dp\"")
                && legacyMtzTc.contains("OverridedIrregularContentHeight value=\"54dp\""),
                "经典 MIUI MTZ transform_config.xml 应保留 PointsMapping 与 54dp 约束");

        ByteArrayOutputStream legacyMagiskOut = new ByteArrayOutputStream();
        ThemeArchive.write(legacyMagiskOut, ThemeArchive.Format.MAGISK, "Legacy", "Legacy", "Brhiza", "1.0",
                "16000", sampleIcons, renderer, null, null, false, false, false, true);
        Map<String, byte[]> legacyMagiskInner = entries(entries(legacyMagiskOut.toByteArray(), "LEGACY-MAGISK").get("icons"), "LEGACY-MAGISK:icons");
        String legacyMagiskTc = new String(legacyMagiskInner.get("transform_config.xml"), StandardCharsets.UTF_8);
        check(legacyMagiskTc.contains("<PointsMapping>")
                && legacyMagiskTc.contains("OverridedIrregularContentWidth value=\"54dp\"")
                && legacyMagiskTc.contains("OverridedIrregularContentHeight value=\"54dp\""),
                "经典 MIUI MAGISK transform_config.xml 应保留 PointsMapping 与 54dp 约束");

        // #46 editor-audit checks: miuiAdapterVersion, ColorOS blacklist & OS14 battery gate, Xiaomi <Aod> + v17 keys.
        check("2.0".equals(ThemeArchive.miuiAdapterVersion(14))
                && "3.1".equals(ThemeArchive.miuiAdapterVersion(15))
                && "3.1".equals(ThemeArchive.miuiAdapterVersion(16))
                && "3.3".equals(ThemeArchive.miuiAdapterVersion(17)),
                "miuiAdapterVersion 映射异常");
        check(!ThemeArchive.expandAliases(ThemeArchive.Format.COLOR,
                Map.of("com.google.android.apps.messaging", "sms", "a.b", "ab"))
                .containsKey("com.google.android.apps.messaging"),
                "ColorOS 应跳过黑名单包 com.google.android.apps.messaging");
        ByteArrayOutputStream color14Out = new ByteArrayOutputStream();
        ThemeArchive.write(color14Out, ThemeArchive.Format.COLOR, "C14", "C14", "Brhiza", "1.0",
                "14000", sampleIcons, fullThemeRenderer, null, null, false, true);
        Map<String, byte[]> color14Outer = entries(color14Out.toByteArray(), "COLOR-14");
        String color14Info = new String(color14Outer.get("themeInfo.xml"), StandardCharsets.UTF_8);
        check(color14Info.contains("name=\"com.android.mms\" version=\"006\"")
                && color14Info.contains("name=\"com.android.settings\" version=\"002\""),
                "ColorOS 14 packageInfo 版本异常: " + color14Info);
        String color14Colors = new String(entries(color14Outer.get("assets"), "COLOR-14:assets").get("colors.xml"), StandardCharsets.UTF_8);
        check(!color14Colors.contains("oplus_battery_theme_version"),
                "ColorOS 14 不应写入 OS15+ oplus_battery_theme_version");
        String color14Sysui = new String(entries(color14Outer.get("com.android.systemui"), "COLOR-14:sysui").get("assets/colors.xml"), StandardCharsets.UTF_8);
        check(!color14Sysui.contains("oplus_stat_horizontal_battery_frame_mode"),
                "ColorOS 14 不应写入 OS15+ 横向电池键");
        ByteArrayOutputStream color16Out = new ByteArrayOutputStream();
        ThemeArchive.write(color16Out, ThemeArchive.Format.COLOR, "C16", "C16", "Brhiza", "1.0",
                "16000", sampleIcons, fullThemeRenderer, null, null, false, true);
        Map<String, byte[]> color16Outer = entries(color16Out.toByteArray(), "COLOR-16");
        String color16Info = new String(color16Outer.get("themeInfo.xml"), StandardCharsets.UTF_8);
        check(color16Info.contains("name=\"com.android.mms\" version=\"007\""),
                "ColorOS 16 packageInfo mms 版本须为 007: " + color16Info);
        String color16Colors = new String(entries(color16Outer.get("assets"), "COLOR-16:assets").get("colors.xml"), StandardCharsets.UTF_8);
        check(!color16Colors.contains("oplus_battery_theme_version"),
                "ColorOS 16 无自定义电池图时不应写入 oplus_battery_theme_version");
        String color16Sysui = new String(entries(color16Outer.get("com.android.systemui"), "COLOR-16:sysui").get("assets/colors.xml"), StandardCharsets.UTF_8);
        check(color16Sysui.contains("name=\"oplus_stat_horizontal_battery_frame_mode\">0<")
                && !color16Sysui.contains("oplus_stat_horizontal_battery_out_bg_mode"),
                "ColorOS 16 systemui 须写入横向电池模式=0 且省略已废弃 out_bg_mode");

        ByteArrayOutputStream mtzV17Out = new ByteArrayOutputStream();
        ThemeArchive.write(mtzV17Out, ThemeArchive.Format.MTZ, "X17", "X17", "Brhiza", "1.0",
                "16000", sampleIcons, fullThemeRenderer, null, null, false, true);
        Map<String, byte[]> mtzV17Outer = entries(mtzV17Out.toByteArray(), "MTZ-V17");
        String fwV17Xml = new String(entries(mtzV17Outer.get("framework-res"), "MTZ-V17:fw").get("theme_values.xml"), StandardCharsets.UTF_8);
        for (String k : new String[]{"system_outline_light", "system_surface_container_light",
                "system_on_surface_variant_light", "system_surface_container_highest_light",
                "system_neutral1_200", "system_accent1_600", "materialColorOnSurface", "materialColorOnSurfaceVariant"}) {
            check(fwV17Xml.contains("name=\"" + k + "\" package=\"android\""), "MTZ framework-res 缺少 v17 键: " + k);
        }
        String homeV17Xml = new String(entries(mtzV17Outer.get("com.miui.home"), "MTZ-V17:home").get("theme_values.xml"), StandardCharsets.UTF_8);
        for (String k : new String[]{"grid_cell_activate",
                "miuix_appcompat_dialog_default_checkbox_btn_on_background_color_light",
                "miuix_appcompat_dialog_default_checkbox_btn_on_foreground_color_light"}) {
            check(homeV17Xml.contains("name=\"" + k + "\""), "MTZ com.miui.home 缺少 v17 键: " + k);
        }
        if (mtzV17Outer.containsKey("aod")) {
            String aodXml = new String(entries(mtzV17Outer.get("aod"), "MTZ-V17:aod").get("advance/manifest.xml"), StandardCharsets.UTF_8);
            check(aodXml.contains("<Aod ") && aodXml.contains("</Aod>") && !aodXml.contains("<AOD"),
                    "MTZ AOD 根节点须为 <Aod>: " + aodXml);
        }
        Map<String, byte[]> settingsV17 = entries(mtzV17Outer.get("com.android.settings"), "MTZ-V17:settings");
        for (String name : new String[]{
                "ic_my_device.png", "ic_settings_dualsim.png", "ic_hyper_ai.png",
                "ic_accessibility_function.png", "ic_cooling_fan.png",
                "device_description_cpu.png", "device_description_camera.png", "device_description_model.png"}) {
            check(settingsV17.containsKey("res/drawable-xxhdpi/" + name)
                    && settingsV17.containsKey("nightmode/res/drawable-xxhdpi/" + name),
                    "MTZ com.android.settings 缺少新增 HyperOS 设置图标: " + name);
        }

        // Single-icon multi-alias packages emit only the package name; multi-icon packages keep unambiguous activity classes.
        String aliasXml = "<resources>"
                + "<item component='ComponentInfo{com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.LaunchActivity}' drawable='icondd7cdd81'/>"
                + "<item component='ComponentInfo{com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity}' drawable='icondd7cdd81'/>"
                + "<item component='ComponentInfo{com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.SeaLaunchActivity}' drawable='icondd7cdd81'/>"
                + "<item component='ComponentInfo{a.b/a.b.Main}' drawable='ico_ab'/>"
                + "<item component='ComponentInfo{com.game.a/com.unity3d.player.UnityPlayerActivity}' drawable='ico_ga'/>"
                + "<item component='ComponentInfo{com.game.b/com.unity3d.player.UnityPlayerActivity}' drawable='ico_gb'/>"
                + "</resources>";
        PackMapping aliasRules = new PackMapping(
                new ByteArrayInputStream(aliasXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), Set.of());
        Map<String, String> fullAliasMap = aliasRules.themeEntries(null, true, new TreeSet<>());
        check("icondd7cdd81".equals(fullAliasMap.get("com.byd.aeri.caranywhere"))
                && !fullAliasMap.containsKey("com.byd.aeri.splash.module_splash.activity.LaunchActivity")
                && !fullAliasMap.containsKey("com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity")
                && !fullAliasMap.containsKey("com.byd.aeri.splash.module_splash.activity.SeaLaunchActivity")
                && !fullAliasMap.containsKey("a.b.Main")
                && !fullAliasMap.containsKey("com.unity3d.player.UnityPlayerActivity"),
                "单图标多别名包只应输出包名、不输出多余启动类: " + fullAliasMap);
        Set<String> bydVis = Set.of("com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.LaunchActivity");
        Set<String> bydInst = Set.of("com.byd.aeri.caranywhere");
        Map<String, String> devAliasMap = aliasRules.themeEntries(bydVis, bydInst, true, new TreeSet<>());
        check("icondd7cdd81".equals(devAliasMap.get("com.byd.aeri.caranywhere"))
                && !devAliasMap.containsKey("com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity")
                && !devAliasMap.containsKey("com.byd.aeri.splash.module_splash.activity.SeaLaunchActivity"),
                "仅本机模式下单图标多别名包也只应输出包名: " + devAliasMap);
        String bydMultiXml = "<resources>"
                + "<item component='ComponentInfo{com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity}' drawable='app_byd_dynasty'/>"
                + "<item component='ComponentInfo{com.byd.aeri.caranywhere/com.byd.aeri.splash.module_splash.activity.SeaLaunchActivity}' drawable='app_byd_sea'/>"
                + "</resources>";
        PackMapping bydMultiRules = new PackMapping(
                new ByteArrayInputStream(bydMultiXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), Set.of());
        Map<String, String> bydMultiMap = bydMultiRules.themeEntries(null, true, new TreeSet<>());
        check("app_byd_dynasty".equals(bydMultiMap.get("com.byd.aeri.caranywhere"))
                && "app_byd_dynasty".equals(bydMultiMap.get("com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity"))
                && "app_byd_sea".equals(bydMultiMap.get("com.byd.aeri.splash.module_splash.activity.SeaLaunchActivity")),
                "多图标比亚迪切换包应保留安全 Activity 类名: " + bydMultiMap);

        // #58 OS auto-detection helpers + explicit miuiUiVersion overload.
        check(ThemeArchive.detectVivoLegacy1x1ClockHands("OriginOS 5", "15.0.1.462", true, 35), "Vivo OS5 应返回 legacy=true");
        check(ThemeArchive.detectVivoLegacy1x1ClockHands("OriginOS 6", "16.0.0.734", true, 36), "Vivo OS6 应返回 legacy=true");
        check(!ThemeArchive.detectVivoLegacy1x1ClockHands("OriginOS 7", "17.0.0.474", true, 37), "Vivo OS7 应返回 legacy=false");
        check(!ThemeArchive.detectVivoLegacy1x1ClockHands("OriginOS 7", "", true, 36), "Vivo displayId=OriginOS 7 应返回 legacy=false");
        check(ThemeArchive.detectVivoLegacy1x1ClockHands("OriginOS 6", "", true, 37), "Vivo displayId=OriginOS 6 应返回 legacy=true");
        check(ThemeArchive.detectVivoLegacy1x1ClockHands("", "", true, 36), "Vivo SDK 36 兜底应返回 legacy=true");
        check(!ThemeArchive.detectVivoLegacy1x1ClockHands("", "", true, 37), "Vivo SDK 37 兜底应返回 legacy=false");
        check(ThemeArchive.detectVivoLegacy1x1ClockHands("", "", false, 37), "非 Vivo 默认应返回 legacy=true");

        check(ThemeArchive.detectMiuiUiVersion("OS4.0.5.0", "4", "V816", "15", 37) == 17, "HyperOS 4 应返回 uiVersion=17");
        check(ThemeArchive.detectMiuiMajorOs("OS4.0.5.0", "4", "V816", "15", 37) == 4, "HyperOS 4 majorOs 应为 4");
        check(ThemeArchive.detectMiuiUiVersion("HyperOS 4.0", "", "", "", 37) == 17, "HyperOS 4.0 应返回 uiVersion=17");
        check(ThemeArchive.detectMiuiMajorOs("HyperOS 4.0", "", "", "", 37) == 4, "HyperOS 4.0 majorOs 应为 4");
        check(ThemeArchive.detectMiuiUiVersion("", "", "V816", "15", 37) == 17, "V816 + SDK 37 应返回 uiVersion=17");
        check(ThemeArchive.detectMiuiMajorOs("", "", "V816", "15", 37) == 4, "V816 + SDK 37 majorOs 应为 4");
        check(ThemeArchive.detectMiuiUiVersion("OS3.0.1.0", "3", "V816", "15", 36) == 17, "HyperOS 3 应返回 uiVersion=17");
        check(ThemeArchive.detectMiuiMajorOs("OS3.0.1.0", "3", "V816", "15", 36) == 3, "HyperOS 3 majorOs 应为 3");
        check(ThemeArchive.detectMiuiUiVersion("HyperOS 3.1", "", "", "", 36) == 17, "HyperOS 3.1 应返回 uiVersion=17");
        check(ThemeArchive.detectMiuiUiVersion("OS2.0.10.0", "2", "V816", "15", 35) == 15, "HyperOS 2 应返回 uiVersion=15");
        check(ThemeArchive.detectMiuiMajorOs("OS2.0.10.0", "2", "V816", "15", 35) == 15, "HyperOS 2 majorOs 应为 15");
        check(ThemeArchive.detectMiuiUiVersion("OS1.0.3.0", "1", "V816", "15", 34) == 15, "HyperOS 1 应返回 uiVersion=15");
        check(ThemeArchive.detectMiuiUiVersion("", "", "V15.0", "", 34) == 15, "V15 应返回 uiVersion=15");
        check(ThemeArchive.detectMiuiUiVersion("", "", "V14.0.8", "14", 33) == 14, "MIUI 14 应返回 uiVersion=14");
        check(ThemeArchive.detectMiuiMajorOs("", "", "V14.0.8", "14", 33) == 14, "MIUI 14 majorOs 应为 14");
        check(ThemeArchive.detectMiuiUiVersion("", "", "V12.5", "11", 31) == 14, "MIUI 12.5 应返回 uiVersion=14");
        check(ThemeArchive.detectMiuiUiVersion("", "", "", "", 35) == 15, "空属性应默认返回 uiVersion=15");
        Map<String, String> h4AliasMap = ThemeArchive.expandAliases(ThemeArchive.Format.MTZ, Map.of(
                "com.miui.themestore", "ts",
                "com.android.camera", "cam",
                "com.miui.securitycenter", "sec"
        ));
        check("ts".equals(h4AliasMap.get("com.miui.thememanagerstore.ThemeResourceTabActivity"))
                && "cam".equals(h4AliasMap.get("com.mlab.cam"))
                && "sec".equals(h4AliasMap.get("com.miui.securitycenter.MainActivity")),
                "HyperOS 4 v17 系统别名应正确展开: " + h4AliasMap);

        check("15000".equals(ThemeArchive.detectColorOsEditorVersion("15000", "V14.0.0", "", true, 34)), "ColorOS themeVer 优先");
        check("15000".equals(ThemeArchive.detectColorOsEditorVersion("", "V15.0.0", "", true, 34)), "ColorOS oplusRom V15");
        check("16000".equals(ThemeArchive.detectColorOsEditorVersion("", "", "ColorOS 16", true, 34)), "ColorOS oppoRom 16");
        check("14000".equals(ThemeArchive.detectColorOsEditorVersion("", "", "", true, 34)), "ColorOS SDK 34 -> 14000");
        check("15000".equals(ThemeArchive.detectColorOsEditorVersion("", "", "", true, 35)), "ColorOS SDK 35 -> 15000");
        check("16000".equals(ThemeArchive.detectColorOsEditorVersion("", "", "", true, 36)), "ColorOS SDK 36 -> 16000");
        check("17000".equals(ThemeArchive.detectColorOsEditorVersion("", "", "", true, 37)), "ColorOS SDK 37 -> 17000");
        check("17000".equals(ThemeArchive.detectColorOsEditorVersion("", "", "", false, 34)), "非 Oplus 默认 17000");

        ByteArrayOutputStream mtzExplicit17Out = new ByteArrayOutputStream();
        ThemeArchive.write(mtzExplicit17Out, ThemeArchive.Format.MTZ, "H3", "H3", "Brhiza", "1.0",
                "16000", sampleIcons, renderer, null, null, false, false, false, false, true, 17);
        Element h3Desc = parseXml(entries(mtzExplicit17Out.toByteArray(), "MTZ-H3").get("description.xml")).getDocumentElement();
        check("17".equals(tagText(h3Desc, "uiVersion")) && "3.3".equals(tagText(h3Desc, "miuiAdapterVersion")),
                "显式 miuiUiVersion=17 应输出 uiVersion=17 与 miuiAdapterVersion=3.3");
        ByteArrayOutputStream mtzExplicit14Out = new ByteArrayOutputStream();
        ThemeArchive.write(mtzExplicit14Out, ThemeArchive.Format.MTZ, "M14", "M14", "Brhiza", "1.0",
                "16000", sampleIcons, renderer, null, null, false, false, false, false, true, 14);
        Map<String, byte[]> m14Outer = entries(mtzExplicit14Out.toByteArray(), "MTZ-M14");
        Element m14Desc = parseXml(m14Outer.get("description.xml")).getDocumentElement();
        check("14".equals(tagText(m14Desc, "uiVersion")) && "2.0".equals(tagText(m14Desc, "miuiAdapterVersion")),
                "显式 miuiUiVersion=14 应输出 uiVersion=14 与 miuiAdapterVersion=2.0");
        check(new String(entries(m14Outer.get("icons"), "MTZ-M14:icons").get("transform_config.xml"), StandardCharsets.UTF_8)
                .contains("<PointsMapping>"), "显式 miuiUiVersion=14 应启用经典 MIUI PointsMapping");

        // Verify unadapted static mask layers stay absent when disabled and emit cleanly per vendor when enabled.
        byte[] dummyMask = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 42};
        ThemeArchive.Renderer maskedRenderer = new ThemeArchive.Renderer() {
            @Override public void icon(String key, OutputStream out) throws IOException { out.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8}); }
            @Override public void preview(int o, int c, int r, int w, int h, boolean p, OutputStream out) throws IOException { out.write(new byte[]{9, 10, 11, 12}); }
            @Override public byte[] renderUnadaptedMaskAsset(String slot, int size) { return dummyMask; }
        };
        check(!entries(m14Outer.get("icons"), "MTZ-M14:no-mask").containsKey("res/drawable-xxhdpi/icon_mask.png"),
                "关闭遮罩时 MTZ 不应写入 icon_mask.png");
        ByteArrayOutputStream maskedMtz = new ByteArrayOutputStream();
        ThemeArchive.write(maskedMtz, ThemeArchive.Format.MTZ, "MM", "MM", "Brhiza", "1.0",
                "16000", sampleIcons, maskedRenderer, null);
        Map<String, byte[]> mmInner = entries(entries(maskedMtz.toByteArray(), "MM-out").get("icons"), "MM-in");
        check(mmInner.containsKey("res/drawable-xxhdpi/icon_mask.png")
                && mmInner.containsKey("res/drawable-xxhdpi/icon_background.png")
                && mmInner.containsKey("res/drawable-xxhdpi/icon_border.png"),
                "开启遮罩时 MTZ 应写入 mask/background/border");
        ByteArrayOutputStream maskedColor = new ByteArrayOutputStream();
        ThemeArchive.write(maskedColor, ThemeArchive.Format.COLOR, "MC", "MC", "Brhiza", "1.0",
                "16000", sampleIcons, maskedRenderer, null);
        Map<String, byte[]> mcInner = entries(entries(maskedColor.toByteArray(), "MC-out").get("icons"), "MC-in");
        check(mcInner.containsKey("res/drawable-xxhdpi/icon_mask.png")
                && mcInner.containsKey("res/drawable-xxhdpi/icon_bg.png")
                && mcInner.containsKey("res/drawable-xxhdpi/icon_border.png"),
                "开启遮罩时 ColorOS 应写入 mask/bg/border");
        String mcAppsXml = new String(mcInner.get("allApps.xml"), StandardCharsets.UTF_8);
        check(!mcAppsXml.contains("icon_mask") && !mcAppsXml.contains("icon_border") && !mcAppsXml.contains("icon_bg"),
                "ColorOS allApps.xml 不应混入遮罩文件名");
        ByteArrayOutputStream maskedHnt = new ByteArrayOutputStream();
        ThemeArchive.write(maskedHnt, ThemeArchive.Format.HNT, "MH", "MH", "Brhiza", "1.0",
                "16000", sampleIcons, maskedRenderer, null);
        Map<String, byte[]> mhInner = entries(entries(maskedHnt.toByteArray(), "MH-out").get("icons"), "MH-in");
        check(mhInner.containsKey("icon_mask.png")
                && mhInner.containsKey("icon_background.png")
                && mhInner.containsKey("icon_border.png"),
                "开启遮罩时 HNT 应写入根目录 mask/background/border");
        ByteArrayOutputStream maskedItz = new ByteArrayOutputStream();
        ThemeArchive.write(maskedItz, ThemeArchive.Format.ITZ, "MI", "MI", "Brhiza", "1.0",
                "16000", sampleIcons, maskedRenderer, null);
        Map<String, byte[]> miOuter = entries(maskedItz.toByteArray(), "MI-out");
        check(Arrays.equals(miOuter.get("launcher/icon_mask.png"), dummyMask)
                && Arrays.equals(miOuter.get("launcher/icon_bg_default.png"), dummyMask)
                && Arrays.equals(miOuter.get("launcher/icon_cover.png"), dummyMask),
                "开启遮罩时 ITZ 应写入 launcher/icon_mask、icon_bg_default、icon_cover");

        // Xiaomi HyperOS 3-4 (v17) deep audit regressions: resourceType, icon_pattern, v17 aliases/fallbacks,
        // v2 fancy_icons, Magisk hardening, com.miui.fliphome, v17 contacts/plugin/systemui/mms/home/lockscreen, statusbar.
        check("theme".equals(tagText(h3Desc, "resourceType"))
                && "theme".equals(tagText(m14Desc, "resourceType")),
                "MTZ description.xml 应写入 <resourceType>theme</resourceType>");
        check(mmInner.containsKey("res/drawable-xxhdpi/icon_pattern.png"),
                "开启遮罩时 MTZ 应同步写入官方背板 res/drawable-xxhdpi/icon_pattern.png");

        Map<String, String> v17AliasSrc = new LinkedHashMap<>();
        v17AliasSrc.put("com.miui.minors", "minors");
        v17AliasSrc.put("com.hipu.yidian", "yidian");
        v17AliasSrc.put("com.miui.findmy", "findmy");
        LinkedHashMap<String, String> v17AliasExp = ThemeArchive.expandAliases(ThemeArchive.Format.MTZ, v17AliasSrc);
        check("minors".equals(v17AliasExp.get("com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity"))
                && "yidian".equals(v17AliasExp.get("com.yidian.xiaomi"))
                && "findmy".equals(v17AliasExp.get("com.xiaomi.tag"))
                && ThemeArchive.expandAliases(ThemeArchive.Format.MTZ, v17AliasExp).equals(v17AliasExp),
                "HyperOS v17 新增系统别名展开及幂等性异常: " + v17AliasExp);

        LinkedHashMap<String, String> v17DeviceSlots = ThemeArchive.supplementSystemSlots(
                ThemeArchive.Format.MTZ, Map.of(), id -> "res_" + id, Set.of("android", "com.android.bluetooth", "com.miui.hybrid", "com.xiaomi.tag", "com.yidian.xiaomi"));
        for (String toggle : new String[]{
                "status_bar_toggle_lock", "status_bar_toggle_lock_on",
                "status_bar_toggle_torch_off", "status_bar_toggle_torch_on",
                "status_bar_toggle_flight_mode_off", "status_bar_toggle_flight_mode_on",
                "status_bar_toggle_wifi_off", "status_bar_toggle_wifi_on",
                "status_bar_toggle_wifi_ap_off", "status_bar_toggle_wifi_ap_on",
                "status_bar_toggle_data_off", "status_bar_toggle_data_on",
                "status_bar_toggle_bluetooth_off", "status_bar_toggle_bluetooth_on"}) {
            check(v17DeviceSlots.containsKey(toggle), "MTZ 仅本机模式应必补桌面开关: " + toggle);
        }
        for (String sysPkg : new String[]{"android", "com.android.bluetooth", "com.miui.hybrid", "com.xiaomi.tag", "com.yidian.xiaomi"}) {
            check(v17DeviceSlots.containsKey(sysPkg), "MTZ 应支持 v17 系统包兜底: " + sysPkg);
        }

        // v2 fancy_icons manifests (calendar / clock / weather + alias packages)
        for (String calPkg : new String[]{"com.android.calendar", "com.xiaomi.calendar"}) {
            String calMan = new String(mtzFullInner.get("fancy_icons/" + calPkg + "/manifest.xml"), StandardCharsets.UTF_8);
            check(calMan.contains("version=\"2\"") && calMan.contains("screenWidth=\"1080\"")
                    && calMan.contains("resDensity=\"480\"")
                    && calMan.contains("android.intent.action.TIMEZONE_CHANGED"),
                    "MTZ 动态日历 manifest 须升级 v2 并绑定 TIMEZONE_CHANGED: " + calPkg);
        }
        for (String clkPkg : new String[]{"com.android.deskclock", "com.miui.deskclock"}) {
            String clkMan = new String(mtzFullInner.get("fancy_icons/" + clkPkg + "/manifest.xml"), StandardCharsets.UTF_8);
            check(clkMan.contains("version=\"2\"") && clkMan.contains("screenWidth=\"1080\"")
                    && clkMan.contains("android.intent.action.TIME_SET")
                    && clkMan.contains("android.intent.action.TIMEZONE_CHANGED"),
                    "MTZ 动态时钟 manifest 须升级 v2 并绑定 TIME_SET/TIMEZONE_CHANGED: " + clkPkg);
        }
        for (String wPkg : new String[]{"com.miui.weather2", "com.miui.weather"}) {
            String wMan = new String(mtzFullInner.get("fancy_icons/" + wPkg + "/manifest.xml"), StandardCharsets.UTF_8);
            check(wMan.contains("version=\"2\"") && wMan.contains("screenWidth=\"1080\"") && wMan.contains("resDensity=\"480\""),
                    "MTZ 动态天气 manifest 须升级 v2: " + wPkg);
        }

        // Magisk HyperOS 3-4 hardening script checks
        Map<String, byte[]> magiskOuter = entries(legacyMagiskOut.toByteArray(), "MAGISK-H4");
        String mCust = new String(magiskOuter.get("customize.sh"), StandardCharsets.UTF_8);
        String mPost = new String(magiskOuter.get("post-fs-data.sh"), StandardCharsets.UTF_8);
        String mSvc = new String(magiskOuter.get("service.sh"), StandardCharsets.UTF_8);
        String mUninst = new String(magiskOuter.get("uninstall.sh"), StandardCharsets.UTF_8);
        check(mCust.contains("ro.mi.os.version.code") && mCust.contains("/system_ext/media/theme/default")
                && mCust.contains("/odm/media/theme/default") && mCust.contains(".skip_seed")
                && mCust.contains("customized_icons_dark") && mCust.contains("com.miui.home/cache/icons")
                && mCust.contains("chcon -R u:object_r:system_file:s0"),
                "Magisk customize.sh 缺少 HyperOS 3-4 加固逻辑");
        check(mPost.contains(".skip_seed") && mPost.contains("fix_secontext") && !mPost.contains("/data/user/0"),
                "Magisk post-fs-data.sh 须含 .skip_seed/fix_secontext 且不访问 /data/user/0");
        check(mSvc.contains(".cache_cleared") && mSvc.contains("com.xiaomi.market") && mSvc.contains("-lt 90"),
                "Magisk service.sh 缺少云图标/首次缓存清理或 180s 等待上限");
        check(mUninst.contains("customized_icons_dark") && mUninst.contains("com.miui.home/cache/icons"),
                "Magisk uninstall.sh 缺少 HyperOS 3-4 图标缓存清理");

        // Xiaomi dedicated statusbar renderer (166 PNGs, null-safe) + full-theme v17 module assertions
        LinkedHashMap<String, byte[]> xiSbNull = ThemeStatusBar.renderXiaomiStatusBarIcons(null);
        check(xiSbNull.size() == 166, "小米专用状态栏图标数量须为 166，实际 " + xiSbNull.size());
        check(mtzV17Outer.containsKey("com.miui.fliphome"), "MTZ 完整主题缺少 com.miui.fliphome 模块");
        Map<String, byte[]> flipV17 = entries(mtzV17Outer.get("com.miui.fliphome"), "MTZ-V17:fliphome");
        check(flipV17.containsKey("theme_values.xml") && flipV17.containsKey("nightmode/theme_values.xml")
                && flipV17.containsKey("res/drawable-xxhdpi/fliphome_card_bg.9.png")
                && flipV17.containsKey("nightmode/res/drawable-xxhdpi/fliphome_card_bg.9.png"),
                "MTZ com.miui.fliphome 缺少必备 XML 或卡片 9-patch");

        Map<String, byte[]> sysuiV17 = entries(mtzV17Outer.get("com.android.systemui"), "MTZ-V17:systemui");
        String sysuiDayXml = new String(sysuiV17.get("theme_values.xml"), StandardCharsets.UTF_8);
        check(sysuiDayXml.contains("name=\"use_status_bar_tint\">true<")
                && !sysuiDayXml.contains("notification_element_blend")
                && !sysuiDayXml.contains("clear_all_notifications_button_color"),
                "MTZ com.android.systemui 须声明 use_status_bar_tint=true 且不覆盖高级混色键");
        for (String reqSb : new String[]{
                "hollow_battery_meter_radius.png", "hollow_battery_meter_normal_dark.png",
                "hollow_battery_meter_normal_tint.png", "hollow_battery_meter_charging.png",
                "stat_sys_signal_vonr_vo5g_darkmode.png", "stat_sys_signal_vonr_hd_plus_tint.png",
                "stat_sys_satellite_connected.png", "notification_dismiss_normal_bg.png", "btn_clear_all.png"}) {
            check(sysuiV17.containsKey("res/drawable-xxhdpi/" + reqSb)
                    && sysuiV17.containsKey("nightmode/res/drawable-xxhdpi/" + reqSb),
                    "MTZ com.android.systemui 缺少 v17 状态栏/通知资源: " + reqSb);
        }

        Map<String, byte[]> pluginV17 = entries(mtzV17Outer.get("miui.systemui.plugin"), "MTZ-V17:plugin");
        for (String reqPlg : new String[]{
                "qs_background_restricted.png", "qs_background_unavailable.png",
                "ic_qs_tile_mark_add.png", "ic_qs_tile_mark_remove.png",
                "qs_customize_button_background.png", "qs_card_cell_background_enabled.9.png"}) {
            check(pluginV17.containsKey("res/drawable-xxhdpi/" + reqPlg)
                    && pluginV17.containsKey("nightmode/res/drawable-xxhdpi/" + reqPlg),
                    "MTZ miui.systemui.plugin 缺少 v17 控制中心资源: " + reqPlg);
        }

        Map<String, byte[]> contactsV17 = entries(mtzV17Outer.get("com.android.contacts"), "MTZ-V17:contacts");
        String contactsDayXml = new String(contactsV17.get("theme_values.xml"), StandardCharsets.UTF_8);
        check(contactsDayXml.contains("miuix_navigator_default_color_mode"),
                "MTZ com.android.contacts 缺少 miuix_navigator_default_color_mode");
        for (String reqCt : new String[]{
                "dialer_btn_call_bg.png", "dialerpad_background.9.png", "dialer_background_new.9.png",
                "btn_call_sim2_normal.9.png", "sim_1.png", "sim_2.png", "sim1_new.png", "sim2_new.png"}) {
            check(contactsV17.containsKey("res/drawable-xxhdpi/" + reqCt)
                    && contactsV17.containsKey("nightmode/res/drawable-xxhdpi/" + reqCt),
                    "MTZ com.android.contacts 缺少 v17 拨号资源: " + reqCt);
        }

        Map<String, byte[]> homeV17Map = entries(mtzV17Outer.get("com.miui.home"), "MTZ-V17:home");
        check(!homeV17Map.containsKey("res/drawable-xxhdpi/folder_background.png")
                && !homeV17Map.containsKey("res/drawable-xxhdpi/folder_icon_cover.png"),
                "MTZ com.miui.home 不应覆盖毛玻璃文件夹位图");

        Map<String, byte[]> mmsV17 = entries(mtzV17Outer.get("com.android.mms"), "MTZ-V17:mms");
        String mmsDayXml = new String(mmsV17.get("theme_values.xml"), StandardCharsets.UTF_8);
        check(mmsDayXml.contains("recent_recipient_text_bg_color")
                && mmsDayXml.contains("miuix_navigator_default_color_mode"),
                "MTZ com.android.mms 缺少 OS4 导航栏或收件人配色键");

        Map<String, byte[]> lockV17 = entries(mtzV17Outer.get("lockscreen"), "MTZ-V17:lockscreen");
        String lockManV17 = new String(lockV17.get("advance/manifest.xml"), StandardCharsets.UTF_8);
        check(lockManV17.contains("frameRate=\"60\""), "MTZ lockscreen 应使用 frameRate=\"60\"");

        // Round 2 all-vendor latest OS checks: ColorOS 17, HarmonyOS 5-6 / MagicOS 10-11, OriginOS 7.
        check("17000".equals(ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION), "默认 ColorOS EditorVersion 应为 17000");
        check("MagicOS 10".equals(ThemeArchive.detectHonorOsLabel("MagicOS 10.0.0.120"))
                && "MagicOS 11".equals(ThemeArchive.detectHonorOsLabel("11.0.0"))
                && "".equals(ThemeArchive.detectHonorOsLabel("")),
                "Honor OS 标签解析异常");
        check("鸿蒙 6".equals(ThemeArchive.detectHuaweiOsLabel("6.0.0", ""))
                && "鸿蒙 4".equals(ThemeArchive.detectHuaweiOsLabel("HarmonyOS 4.2.0", "EMUI 14"))
                && "EMUI 12".equals(ThemeArchive.detectHuaweiOsLabel("", "EmotionUI_12.0.0"))
                && "".equals(ThemeArchive.detectHuaweiOsLabel("", "")),
                "Huawei OS 标签解析异常");

        // ColorOS 17 full theme
        ByteArrayOutputStream color17Out = new ByteArrayOutputStream();
        ThemeArchive.write(color17Out, ThemeArchive.Format.COLOR, "C17", "C17", "Brhiza", "1.0",
                "17000", sampleIcons, fullThemeRenderer, null, null, false, true);
        Map<String, byte[]> color17Outer = entries(color17Out.toByteArray(), "COLOR-17");
        String c17Contacts = new String(entries(color17Outer.get("com.android.contacts"), "C17:contacts").get("assets/colors.xml"), StandardCharsets.UTF_8);
        check(c17Contacts.contains("<integer name=\"contact_theme_version\">0</integer>"),
                "ColorOS 17 contacts 须写入 contact_theme_version=0");
        String c17Sysui = new String(entries(color17Outer.get("com.android.systemui"), "C17:sysui").get("assets/colors.xml"), StandardCharsets.UTF_8);
        check(c17Sysui.contains("name=\"status_bar_qs_icon_tint_color\">true<")
                && c17Sysui.contains("name=\"status_bar_qs_icon_bg_drawable_global_theme\">false<")
                && c17Sysui.contains("name=\"aod_clock_global_theme\">false<")
                && c17Sysui.contains("name=\"keyguard_clock_global_theme_enable\">false<")
                && !c17Sysui.contains("keyguard_fp_global_theme_enable")
                && !c17Sysui.contains("notification_scrim_bg_mask_color"),
                "ColorOS 17 systemui 开关与凝光保护校验失败");
        String c17Lock = new String(entries(color17Outer.get("lockscreen"), "C17:lock").get("advance/manifest.xml"), StandardCharsets.UTF_8);
        check(c17Lock.contains("#screen_height-640") && c17Lock.contains("#screen_height-124"),
                "ColorOS 17 锁屏底部规避区坐标异常");
        check(entries(color17Outer.get("com.android.systemui"), "C17:sysui-sb").containsKey("res/drawable-xxhdpi/stat_sys_location.png"),
                "ColorOS 17 systemui 状态栏应包含 stat_sys_location.png");

        // Huawei HarmonyOS 5/6 aliases + full theme HWT + Honor MagicOS 10/11 full theme HNT
        LinkedHashMap<String, String> hmosAlias = ThemeArchive.expandAliases(
                ThemeArchive.Format.HWT, Map.of("com.android.contacts", "c", "com.android.settings", "s", "com.huawei.appmarket", "m"));
        check("c".equals(hmosAlias.get("com.ohos.contacts"))
                && "s".equals(hmosAlias.get("com.huawei.hmos.settings"))
                && "m".equals(hmosAlias.get("com.huawei.hmsapp.appgallery"))
                && ThemeArchive.isVendorSystemKey(ThemeArchive.Format.HWT, "com.ohos.contacts"),
                "华为鸿蒙 5/6 系统别名与前缀识别异常");
        ByteArrayOutputStream r2HwtOut = new ByteArrayOutputStream();
        ThemeArchive.write(r2HwtOut, ThemeArchive.Format.HWT, "HF", "HF", "Brhiza", "1.0",
                "17000", sampleIcons, fullThemeRenderer, null, null, false, true);
        Map<String, byte[]> r2HwtOuter = entries(r2HwtOut.toByteArray(), "HWT-R2");
        check(r2HwtOuter.containsKey("com.huawei.mediacontroller")
                && r2HwtOuter.containsKey("preview-foldable/cover.jpg")
                && r2HwtOuter.containsKey("preview-tablet/cover.jpg"),
                "HWT 完整主题缺少播控中心或折叠屏/平板预览");
        check(entries(r2HwtOuter.get("com.android.mms"), "HWT-R2:mms").containsKey("res/drawable-xxhdpi/v_bg_4.9.png"),
                "HWT com.android.mms 缺少 v_bg_4.9.png");

        ByteArrayOutputStream r2HntOut = new ByteArrayOutputStream();
        ThemeArchive.write(r2HntOut, ThemeArchive.Format.HNT, "HNF", "HNF", "Brhiza", "1.0",
                "17000", sampleIcons, fullThemeRenderer, null, null, false, true);
        Map<String, byte[]> r2HntOuter = entries(r2HntOut.toByteArray(), "HNT-R2");
        String hntFullExtra = tagText(parseXml(r2HntOuter.get("description.xml")).getDocumentElement(), "extra");
        check(hntFullExtra.contains("\"extraContentFlag\":\"1\""),
                "HNT 完整主题 extraContentFlag 须为 1: " + hntFullExtra);
        Map<String, byte[]> hntStatus = entries(r2HntOuter.get("com.android.systemui.status"), "HNT-R2:status");
        for (int i = 0; i <= 4; i++) {
            check(hntStatus.containsKey("res/drawable-xxhdpi/stat_sys_wifi7_signal_" + i + ".png"),
                    "HNT 状态栏缺少 MagicOS 10/11 Wi-Fi 7 槽位: " + i);
        }
        String hntNotif = new String(entries(r2HntOuter.get("com.android.systemui.notification"), "HNT-R2:notif").get("theme.xml"), StandardCharsets.UTF_8);
        check(hntNotif.contains("hnnotification_center_theme_color") && hntNotif.contains("magic_color_text_primary"),
                "HNT 通知中心缺少官方配色键");

        // vivo OriginOS 7: icon-only clone flags, full-theme ROM 17 settings + responsive lockscreen + OS7 statusbar + Magisk
        ByteArrayOutputStream itzIconOnlyOut = new ByteArrayOutputStream();
        ThemeArchive.write(itzIconOnlyOut, ThemeArchive.Format.ITZ, "VIcon", "VIcon", "Brhiza", "1.0",
                "17000", sampleIcons, renderer, null, null, false, false);
        Map<String, byte[]> itzIconOuter = entries(itzIconOnlyOut.toByteArray(), "ITZ-ICON");
        for (String cf : new String[]{
                "launcher/clone_flag_normal.png", "launcher/clone_flag_normal_1_2_b_s0_1x2.png",
                "launcher/clone_flag_normal_2_1_b_s0_2x1.png", "launcher/clone_flag_normal_2_2_b_s0_2x2.png"}) {
            check(itzIconOuter.containsKey(cf) && !new String(itzIconOuter.get(cf), StandardCharsets.ISO_8859_1).contains("npTc"),
                    "仅图标 ITZ 须包含 0-npTc 分身角标: " + cf);
        }
        ByteArrayOutputStream r2ItzOut = new ByteArrayOutputStream();
        ThemeArchive.write(r2ItzOut, ThemeArchive.Format.ITZ, "VFull", "VFull", "Brhiza", "1.0",
                "17000", sampleIcons, fullThemeRenderer, null, null, false, true);
        Map<String, byte[]> r2ItzOuter = entries(r2ItzOut.toByteArray(), "ITZ-R2");
        String vivoSetXml = new String(entries(r2ItzOuter.get("com.android.settings"), "ITZ-R2:settings").get("theme_values.xml"), StandardCharsets.UTF_8);
        check(vivoSetXml.contains("origin_settings_bg_rom17") && vivoSetXml.contains("preference_card_background_rom17_0"),
                "ITZ com.android.settings 缺少 OriginOS 7 (ROM 17) 设置键");
        Map<String, byte[]> vivoLockOuter = entries(r2ItzOuter.get("lockscreen"), "ITZ-R2:lock");
        Map<String, byte[]> vivoLockItz = entries(vivoLockOuter.get("lockscreen.itz"), "ITZ-R2:lock-itz");
        byte[] vivoLockInnerZip = null;
        for (Map.Entry<String, byte[]> e : vivoLockItz.entrySet()) {
            if (e.getKey().startsWith("lockscreen/") && e.getKey().endsWith(".zip")) {
                vivoLockInnerZip = e.getValue();
                break;
            }
        }
        check(vivoLockInnerZip != null, "ITZ 锁屏 lockscreen.itz 缺少内嵌 lockscreen/*.zip");
        String vivoLockXml = new String(entries(vivoLockInnerZip, "ITZ-R2:lock-inner").get("manifest.xml"), StandardCharsets.UTF_8);
        check(vivoLockXml.contains("#screen_height") && !vivoLockXml.contains("y=\"1848\"") && !vivoLockXml.contains("y=\"2120\""),
                "ITZ 锁屏底部须使用 #screen_height 响应式锚定以兼容折叠屏");
        Map<String, byte[]> vivoSysui = entries(r2ItzOuter.get("com.android.systemui"), "ITZ-R2:sysui");
        for (String reqVsb : new String[]{
                "vivo_deputy_wifi_signal_3.png", "vivo_triple_wifi_signal_3.png",
                "vivo_unavailable_wifi_signal.png", "vivo_vowifi_white.png"}) {
            check(vivoSysui.containsKey(reqVsb), "ITZ com.android.systemui 缺少 OriginOS 7 状态栏图标: " + reqVsb);
        }
        check(mCust.contains("ro.vivo.os.version") && mCust.contains("/vgc/etc/theme/style/1/icons"),
                "Magisk customize.sh 缺少 OriginOS 7 版本与多分区探测");

        // Package-level fallback for randomized ActivityAlias apps (e.g., SukiSU Nova).
        String sukisuXml = "<resources>"
                + "<package name='com.sukisu.nova' drawable='toast_root_sukisu_nova'/>"
                + "<item component='ComponentInfo{com.sukisu.nova/com.sukisu.nova.ui.MainActivityAliasDefaultStatic}' drawable='toast_root_sukisu_nova'/>"
                + "</resources>";
        PackMapping sukisuRules = new PackMapping(
                new ByteArrayInputStream(sukisuXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), Map.of(), Set.of());
        check("toast_root_sukisu_nova".equals(sukisuRules.themeEntries(
                Set.of("com.sukisu.nova/com.sukisu.nova.ui.zzrandom1234ActivityAliasDefaultStatic"),
                true, new TreeSet<>()).get("com.sukisu.nova")),
                "com.sukisu.nova 随机别名应通过包级兜底命中 toast_root_sukisu_nova");

        // Partial manual override on single-icon multi-entry packages must not overwrite sibling entries.
        String dualXml = "<resources>"
                + "<item component='ComponentInfo{com.demo.dual/com.demo.dual.A}' drawable='ico_orig'/>"
                + "<item component='ComponentInfo{com.demo.dual/com.demo.dual.B}' drawable='ico_orig'/>"
                + "<item component='ComponentInfo{com.demo.dual2/com.demo.dual2.A}' drawable='ico_orig'/>"
                + "</resources>";
        Set<String> dualVis = Set.of(
                "com.demo.dual/com.demo.dual.A",
                "com.demo.dual/com.demo.dual.B",
                "com.demo.dual2/com.demo.dual2.A",
                "com.demo.dual2/com.demo.dual2.B",
                "com.demo.dual3/com.demo.dual3.A",
                "com.demo.dual3/com.demo.dual3.B");
        Map<String, String> dualChoices = Map.of(
                "com.demo.dual/com.demo.dual.A", "ico_custom",
                "com.demo.dual2/com.demo.dual2.A", "ico_custom",
                "com.demo.dual3/com.demo.dual3.A", "ico_custom");
        PackMapping dualRules = new PackMapping(
                new ByteArrayInputStream(dualXml.getBytes(StandardCharsets.UTF_8)),
                Map.of(), dualChoices, dualVis);
        Map<String, String> dualFull = dualRules.themeEntries(null, true, new TreeSet<>());
        check("ico_orig".equals(dualFull.get("com.demo.dual"))
                && "ico_custom".equals(dualFull.get("com.demo.dual.A"))
                && "ico_orig".equals(dualFull.get("com.demo.dual.B")),
                "全量模式单图双入口只手选1枚不应覆盖兄弟入口: " + dualFull);
        Map<String, String> dualDev = dualRules.themeEntries(dualVis, true, new TreeSet<>());
        check("ico_orig".equals(dualDev.get("com.demo.dual"))
                && "ico_custom".equals(dualDev.get("com.demo.dual.A"))
                && "ico_orig".equals(dualDev.get("com.demo.dual.B")),
                "本机模式单图双入口只手选1枚不应覆盖兄弟入口: " + dualDev);
        check("ico_orig".equals(dualDev.get("com.demo.dual2"))
                && "ico_custom".equals(dualDev.get("com.demo.dual2.A")),
                "含未适配兄弟入口时包级兜底应保留原图且仅手选类名输出新图: " + dualDev);
        check(!dualDev.containsKey("com.demo.dual3")
                && "ico_custom".equals(dualDev.get("com.demo.dual3.A")),
                "原本未适配双入口仅手选1枚不应输出包级槽位波及未适配兄弟: " + dualDev);

        // Fixed-point vendor alias closure, new safe vendor aliases, and removed cross-package hijack aliases.
        LinkedHashMap<String, String> fmExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.MTZ, Map.of("com.miui.fmradio", "ico_fm"));
        check("ico_fm".equals(fmExp.get("com.miui.fm"))
                && "ico_fm".equals(fmExp.get("com.miui.fmservice")),
                "HyperOS fmradio 应固定点展开 fm 与 fmservice: " + fmExp);
        LinkedHashMap<String, String> calcExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.ITZ, Map.of("com.android.bbkcalculator", "ico_calc"));
        check("ico_calc".equals(calcExp.get("com.vivo.calculator"))
                && "ico_calc".equals(calcExp.get("com.bbk.calculator")),
                "vivo bbkcalculator 应固定点展开 vivo.calculator 与 bbk.calculator: " + calcExp);
        LinkedHashMap<String, String> walletExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.MTZ, Map.of("com.mipay.wallet", "ico_wallet"));
        check(!walletExp.containsKey("com.xiaomi.jr.app.MiFinanceActivity"),
                "HyperOS 不得将 com.mipay.wallet 展开到冲突类名 com.xiaomi.jr.app.MiFinanceActivity: " + walletExp);
        LinkedHashMap<String, String> shopExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.MTZ, Map.of("com.xiaomi.shop", "ico_shop"));
        check(!shopExp.containsKey("com.xiaomi.shop.activity.MainTabActivity"),
                "HyperOS 不得将 com.xiaomi.shop 展开到跨包冲突类名 MainTabActivity: " + shopExp);
        LinkedHashMap<String, String> hwFlashExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.HWT, Map.of("com.huawei.HwMultiScreenShot", "ico_flash"));
        check("ico_flash".equals(hwFlashExp.get("com.android.systemui.flashlight.FlashlightActivity")),
                "HWT 应展开 com.huawei.HwMultiScreenShot -> FlashlightActivity: " + hwFlashExp);
        LinkedHashMap<String, String> vivoGalleryExp = ThemeArchive.expandAliases(
                ThemeArchive.Format.ITZ, Map.of("com.vivo.gallery", "ico_gallery"));
        check("ico_gallery".equals(vivoGalleryExp.get("com.android.gallery3d.vivo.GalleryTabActivity")),
                "ITZ 应展开 com.vivo.gallery -> GalleryTabActivity: " + vivoGalleryExp);
        LinkedHashMap<String, String> colorStkSupp = ThemeArchive.supplementSystemSlots(
                ThemeArchive.Format.COLOR, Map.of(), id -> "icon6c952945".equals(id) ? id : null,
                Set.of("com.android.stk"));
        check("icon6c952945".equals(colorStkSupp.get("com.android.stk")),
                "COLOR 兜底应包含 com.android.stk -> icon6c952945: " + colorStkSupp);

        // io.dcloud.uniapp. SDK prefix guard + Result.sdkSkipped counter.
        check(PackMapping.isSharedSdkActivityName("io.dcloud.uniapp.UniAppActivity"),
                "SHARED_SDK_ACTIVITY_PREFIXES 应包含 io.dcloud.uniapp.");
        Map<String, String> uniProtInput = new LinkedHashMap<>();
        uniProtInput.put("io.dcloud.uniapp.custompkg", "custom_uni");
        uniProtInput.put("io.dcloud.uniapp.UniAppActivity", "uni_act");
        ByteArrayOutputStream uniProtOut = new ByteArrayOutputStream();
        ThemeArchive.Result uniProtRes = ThemeArchive.write(
                uniProtOut, ThemeArchive.Format.ITZ, "UniProt", "UniProt", "Brhiza", "1.0.0",
                ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, uniProtInput, guardRenderer, null,
                null, false, false, false, false, true, 17, Set.of("io.dcloud.uniapp.custompkg"));
        Set<String> uniProtNames = entries(uniProtOut.toByteArray(), "ITZ_UNI_PROT").keySet();
        check(uniProtNames.contains("icons/io.dcloud.uniapp.custompkg.png")
                && !uniProtNames.contains("icons/io.dcloud.uniapp.UniAppActivity.png")
                && uniProtRes.sdkSkipped == 1,
                "protectedPackages 豁免与 sdkSkipped 计数异常: skipped=" + uniProtRes.sdkSkipped + " names=" + uniProtNames);

        // deduplicateDeviceEntries with underscores in package/class names and size variant suffixes.
        Map<String, String> usEntries = new LinkedHashMap<>();
        usEntries.put("com.lenovo.menu_assistant", "ico_lenovo");
        usEntries.put("com.lenovo.menu_assistant.EntryA", "ico_lenovo_alt");
        usEntries.put("com.lenovo.menu_assistant.LongerEntryB", "ico_lenovo_alt");
        usEntries.put("com.byd.aeri.splash.module_splash", "ico_byd");
        usEntries.put("com.byd.aeri.splash.module_splash.activity.ActA", "ico_byd_alt");
        usEntries.put("com.byd.aeri.splash.module_splash.activity.LongerActB", "ico_byd_alt");
        usEntries.put("com.foo_bar.app", "ico_foo");
        usEntries.put("com.foo_bar.app_single_2x2", "ico_foo_var");
        usEntries.put("com.foo_bar.app_b_s0_2x1", "ico_foo_var");
        LinkedHashMap<String, String> usDedup = ThemeVendorRules.deduplicateDeviceEntries(
                ThemeArchive.Format.ITZ,
                usEntries,
                Set.of("com.lenovo.menu_assistant/com.lenovo.menu_assistant.Main",
                        "com.byd.aeri.splash.module_splash/com.byd.aeri.splash.module_splash.Main",
                        "com.foo_bar.app/com.foo_bar.app.Main"),
                Set.of("com.lenovo.menu_assistant", "com.byd.aeri.splash.module_splash", "com.foo_bar.app"));
        check(usDedup.containsKey("com.lenovo.menu_assistant")
                && usDedup.containsKey("com.lenovo.menu_assistant.EntryA")
                && !usDedup.containsKey("com.lenovo.menu_assistant.LongerEntryB"),
                "含下划线包名 deduplicateDeviceEntries 去重异常: " + usDedup);
        check(usDedup.containsKey("com.byd.aeri.splash.module_splash")
                && usDedup.containsKey("com.byd.aeri.splash.module_splash.activity.ActA")
                && !usDedup.containsKey("com.byd.aeri.splash.module_splash.activity.LongerActB"),
                "含下划线类名路径 deduplicateDeviceEntries 去重异常: " + usDedup);
        check(usDedup.containsKey("com.foo_bar.app")
                && usDedup.containsKey("com.foo_bar.app_b_s0_2x1")
                && !usDedup.containsKey("com.foo_bar.app_single_2x2"),
                "尺寸变体后缀归属含下划线包名异常: " + usDedup);

        System.out.println("主题映射、合规 ZIP 头、完整主题壳、完整全局主题、Activity 救回、大小写去重、动态图标、纯配色控制中心、紧凑状态栏与上限校验通过");
    }
}
