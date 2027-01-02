package iconkit;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThemeZipAndRulesTest {
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void writesDosHeadersNoDataDescriptorAndExplicitDirectories() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ThemeZip zip = new ThemeZip(out, 1700000000000L)) {
            assertTrue(zip.putBytes("icons/com.tencent.mm.png", new byte[]{1, 2, 3, 4}, false));
            assertTrue(zip.putBytes("launcher/cfg.xml", "<cfg/>".repeat(20).getBytes(StandardCharsets.UTF_8), true));
            assertFalse("Duplicate case-insensitive path must be rejected",
                    zip.putBytes("ICONS/com.tencent.mm.PNG", new byte[]{9}, false));
            zip.finish();
        }

        byte[] bytes = out.toByteArray();
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 0;
        Map<String, Integer> methods = new LinkedHashMap<>();
        while (pos + 30 <= bytes.length && buf.getInt(pos) == 0x04034B50) {
            int flags = buf.getShort(pos + 6) & 0xFFFF;
            int method = buf.getShort(pos + 8) & 0xFFFF;
            int compSize = buf.getInt(pos + 18);
            int nameLen = buf.getShort(pos + 26) & 0xFFFF;
            int extraLen = buf.getShort(pos + 28) & 0xFFFF;
            String name = new String(bytes, pos + 30, nameLen, StandardCharsets.UTF_8);
            assertEquals("Data descriptor bit 3 must stay clear for " + name, 0, flags & 0x08);
            assertEquals("UTF-8 flag must be set for " + name, 0x0800, flags & 0x0800);
            methods.put(name, method);
            pos += 30 + nameLen + extraLen + compSize;
        }

        assertEquals(Integer.valueOf(0), methods.get("icons/"));
        assertEquals(Integer.valueOf(0), methods.get("launcher/"));
        assertEquals(Integer.valueOf(0), methods.get("icons/com.tencent.mm.png"));
        assertEquals(Integer.valueOf(8), methods.get("launcher/cfg.xml"));

        int cdCount = 0;
        while (pos + 46 <= bytes.length && buf.getInt(pos) == 0x02014B50) {
            int madeBy = buf.getShort(pos + 4) & 0xFFFF;
            int nameLen = buf.getShort(pos + 28) & 0xFFFF;
            int extraLen = buf.getShort(pos + 30) & 0xFFFF;
            int commentLen = buf.getShort(pos + 32) & 0xFFFF;
            long extAttr = buf.getInt(pos + 38) & 0xFFFFFFFFL;
            String name = new String(bytes, pos + 46, nameLen, StandardCharsets.UTF_8);
            assertEquals(0x0014, madeBy);
            assertEquals(name.endsWith("/") ? 0x10L : 0x20L, extAttr);
            cdCount++;
            pos += 46 + nameLen + extraLen + commentLen;
        }
        assertEquals(methods.size(), cdCount);
        assertEquals(0x06054B50, buf.getInt(pos));
    }

    @Test
    public void shouldDeflateMatchesMediaAndXmlRules() {
        assertFalse(ThemeZip.shouldDeflate("icons/a.png"));
        assertFalse(ThemeZip.shouldDeflate("wallpaper/home.jpg"));
        assertFalse(ThemeZip.shouldDeflate("icons/b.webp"));
        assertFalse(ThemeZip.shouldDeflate("fonts/font.ttf"));
        assertFalse(ThemeZip.shouldDeflate("nested/sub.zip"));
        assertTrue(ThemeZip.shouldDeflate("description.xml"));
        assertTrue(ThemeZip.shouldDeflate("notes/readme.txt"));
        assertFalse(ThemeZip.shouldDeflate("com.android.systemui"));
        assertFalse(ThemeZip.shouldDeflate("com.bbk.launcher2"));
        assertFalse(ThemeZip.shouldDeflate("lockscreen"));
    }

    @Test
    public void enforcesEntryAndByteLimitsAndRejectsUnsafePaths() throws Exception {
        File out = tempFolder.newFile("limits.zip");
        try (ThemeZip zip = new ThemeZip(new FileOutputStream(out))) {
            zip.setLimits(2, 200);
            assertTrue(zip.putBytes("a.png", new byte[10], false));
            assertFalse("Third entry exceeds maxEntries=2", zip.putBytes("b.png", new byte[10], false));
            assertFalse("Large entry exceeds maxBytes=200", zip.putBytes("c.png", new byte[220], false));

            for (String bad : new String[]{"../escape.png", "/abs.png", "dir\\file.png", "C:drive.png", "bad\u0000.png"}) {
                try {
                    zip.putBytes(bad, new byte[]{1}, false);
                    fail("Expected IOException for unsafe path: " + bad);
                } catch (IOException expected) {
                    assertTrue(expected.getMessage() != null && !expected.getMessage().isEmpty());
                }
            }
            zip.finish();
        }
    }

    @Test
    public void expandAliasesAndSupplementSystemSlotsRespectExistingKeys() {
        Map<String, String> source = new LinkedHashMap<>();
        source.put("com.android.camera", "icon_cam");
        source.put("com.android.VideoPlayer", "icon_video");
        source.put("com.android.dialer.bbktwelvekeydialer", "icon_keep_existing");

        LinkedHashMap<String, String> expanded = ThemeArchive.expandAliases(ThemeArchive.Format.ITZ, source);
        assertEquals("icon_cam", expanded.get("com.vivo.alphacamera"));
        assertEquals("icon_video", expanded.get("com.vivo.video"));

        LinkedHashMap<String, String> supplemented = ThemeArchive.supplementSystemSlots(
                ThemeArchive.Format.ITZ,
                expanded,
                id -> "drawable_" + id,
                Set.of("com.vivo.cloud", "com.android.camera")
        );
        assertEquals("drawable_icon891a20f7", supplemented.get("com.vivo.cloud"));
        assertFalse("Uninstalled system app should not be supplemented",
                supplemented.containsKey("com.vivo.scanner"));
    }
}
