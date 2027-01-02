package com.alice.toast.assistant.vivo

import com.alice.toast.assistant.privilege.ChannelKind
import com.alice.toast.assistant.privilege.PrivilegeState
import com.alice.toast.assistant.privilege.RootStatus
import com.alice.toast.assistant.privilege.ShizukuStatus
import com.alice.toast.assistant.privilege.WirelessAdbStatus
import com.alice.toast.assistant.privilege.resolveRecommendedChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VivoFreeThemesAndChannelTest {
    @Test
    fun freeThemePresetsAndUrisAreWellFormed() {
        assertEquals(4, VivoFreeThemes.PRESETS.size)
        assertTrue(VivoFreeThemes.PRESETS.all { it.resId.all(Char::isDigit) && it.name.isNotBlank() })
        assertEquals(
            "newthemedetail://newthemehost?id=100257215&restype=1&pkg=com.alice.toast.assistant",
            VivoFreeThemes.buildDetailUri("100257215", "com.alice.toast.assistant"),
        )
        assertEquals(
            "thememain://themehost?restype=1003&pkg=com.alice.toast.assistant",
            VivoFreeThemes.buildLocalThemesUri("com.alice.toast.assistant"),
        )
        assertEquals(
            "themelocal://themehost?restype=1&pkg=com.alice.toast.assistant",
            VivoFreeThemes.buildDirectLocalThemesUri("com.alice.toast.assistant"),
        )
    }

    @Test
    fun resolveRecommendedChannelFollowsPreferenceThenAvailability() {
        assertEquals(
            ChannelKind.ROOT,
            resolveRecommendedChannel(
                PrivilegeState(
                    root = RootStatus(suAvailable = true),
                    shizuku = ShizukuStatus(binderAlive = true),
                    preferredChannel = ChannelKind.ROOT,
                ),
            ),
        )
        assertEquals(
            ChannelKind.SHIZUKU,
            resolveRecommendedChannel(
                PrivilegeState(
                    root = RootStatus(suAvailable = true),
                    shizuku = ShizukuStatus(binderAlive = true),
                    preferredChannel = ChannelKind.NONE,
                ),
            ),
        )
        assertEquals(
            ChannelKind.ROOT,
            resolveRecommendedChannel(
                PrivilegeState(
                    root = RootStatus(suAvailable = true),
                    shizuku = ShizukuStatus(binderAlive = true),
                    preferredChannel = ChannelKind.NONE,
                ),
                preferRoot = true,
            ),
        )
        assertEquals(
            ChannelKind.SHIZUKU,
            resolveRecommendedChannel(
                PrivilegeState(
                    root = RootStatus(suAvailable = false),
                    shizuku = ShizukuStatus(binderAlive = true),
                    preferredChannel = ChannelKind.NONE,
                ),
                preferRoot = true,
            ),
        )
        assertEquals(
            ChannelKind.ROOT,
            resolveRecommendedChannel(
                PrivilegeState(
                    root = RootStatus(suAvailable = true),
                    shizuku = ShizukuStatus(binderAlive = false),
                    preferredChannel = ChannelKind.NONE,
                ),
            ),
        )
        assertEquals(
            ChannelKind.WIRELESS_ADB,
            resolveRecommendedChannel(
                PrivilegeState(
                    root = RootStatus(suAvailable = false),
                    shizuku = ShizukuStatus(binderAlive = false),
                    preferredChannel = ChannelKind.NONE,
                ),
            ),
        )
    }

    @Test
    fun privilegeStateSupportsRootPriorityAndFallback() {
        val rootPreferred = PrivilegeState(
            root = RootStatus(suAvailable = true, granted = true),
            shizuku = ShizukuStatus(binderAlive = true, permissionGranted = true),
            wirelessAdb = WirelessAdbStatus(connected = true),
            preferredChannel = ChannelKind.ROOT,
        )
        assertEquals(ChannelKind.ROOT, rootPreferred.activeChannel)
        assertTrue(rootPreferred.isReady)

        val rootFallback = PrivilegeState(
            root = RootStatus(suAvailable = true, granted = true),
            shizuku = ShizukuStatus(binderAlive = false, permissionGranted = false),
            wirelessAdb = WirelessAdbStatus(connected = true),
            preferredChannel = ChannelKind.SHIZUKU,
        )
        assertEquals(ChannelKind.ROOT, rootFallback.activeChannel)

        val adbPreferred = PrivilegeState(
            root = RootStatus(suAvailable = true, granted = true),
            wirelessAdb = WirelessAdbStatus(connected = true),
            preferredChannel = ChannelKind.WIRELESS_ADB,
        )
        assertEquals(ChannelKind.WIRELESS_ADB, adbPreferred.activeChannel)
    }

    @Test
    fun candidateDwdDirsPrioritizeBbkCoreAndBuildFullPath() {
        assertEquals(
            listOf(
                VivoPaths.BBKCORE_DWD_THEME_DIR,
                VivoPaths.SDCARD_DWD_THEME_DIR,
                VivoPaths.ITHEME_EXT_DWD_THEME_DIR,
            ),
            VivoPaths.candidateDwdDirsFor(preferBbkCore = true),
        )
        assertEquals(
            listOf(
                VivoPaths.SDCARD_DWD_THEME_DIR,
                VivoPaths.BBKCORE_DWD_THEME_DIR,
                VivoPaths.ITHEME_EXT_DWD_THEME_DIR,
            ),
            VivoPaths.candidateDwdDirsFor(preferBbkCore = false),
        )
        val entry = RemoteItzEntry(
            fileName = "冰凉的雪夜.itz",
            sizeBytes = 1234L,
            modifiedEpochSec = 100L,
            remoteDir = VivoPaths.BBKCORE_DWD_THEME_DIR,
        )
        assertEquals(
            "${VivoPaths.BBKCORE_DWD_THEME_DIR}/冰凉的雪夜.itz",
            entry.fullPath,
        )
        assertEquals("bbkcore/.../T", VivoPaths.shortDwdDirLabel(VivoPaths.BBKCORE_DWD_THEME_DIR))
        assertEquals("sdcard/.dwd/.../T", VivoPaths.shortDwdDirLabel(VivoPaths.SDCARD_DWD_THEME_DIR))
        assertEquals("Android/data/.../T", VivoPaths.shortDwdDirLabel(VivoPaths.ITHEME_EXT_DWD_THEME_DIR))
        assertEquals(
            listOf(
                "/data/bbkcore/theme/10/.dwd/c/o/m/b/b/k/t/h/e/m/e/T",
                "/storage/emulated/10/.dwd/c/o/m/b/b/k/t/h/e/m/e/T",
                "/storage/emulated/10/Android/data/com.bbk.theme/files/.dwd/c/o/m/b/b/k/t/h/e/m/e/T",
                VivoPaths.BBKCORE_DWD_THEME_DIR,
                VivoPaths.SDCARD_DWD_THEME_DIR,
                VivoPaths.ITHEME_EXT_DWD_THEME_DIR,
            ),
            VivoPaths.candidateDwdDirsFor(preferBbkCore = true, userId = 10),
        )
        assertEquals(
            "bbkcore/10/.../T",
            VivoPaths.shortDwdDirLabel("/data/bbkcore/theme/10/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"),
        )
        assertEquals(
            "sdcard/.dwd/.../T",
            VivoPaths.shortDwdDirLabel("/storage/emulated/10/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"),
        )
        assertEquals(
            "Android/data/.../T",
            VivoPaths.shortDwdDirLabel("/storage/emulated/10/Android/data/com.bbk.theme/files/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"),
        )
    }

    @Test
    fun classifyVivoOsProfileCoversOriginOsAndFuntouch() {
        assertEquals(
            VivoOsProfile.FUNTOUCH_GLOBAL,
            classifyVivoOsProfile("Funtouch OS 14", "14.0", isOverseas = true, sdkInt = 34),
        )
        assertFalse(VivoOsProfile.FUNTOUCH_GLOBAL.dynamicIconsDefault)

        assertEquals(
            VivoOsProfile.ORIGIN_OS_7_PLUS,
            classifyVivoOsProfile("OriginOS 7", "17.0.16.3.W10", isOverseas = false, sdkInt = 37),
        )
        assertEquals(
            VivoOsProfile.ORIGIN_OS_7_PLUS,
            classifyVivoOsProfile("PD2502", "17.1.13.12.W10", isOverseas = false, sdkInt = 37),
        )
        assertEquals(
            VivoOsProfile.ORIGIN_OS_7_PLUS,
            classifyVivoOsProfile("", "", isOverseas = false, sdkInt = 37),
        )
        assertEquals(
            VivoOsProfile.ORIGIN_OS_7_PLUS,
            classifyVivoOsProfile("OriginOS 7", "17.2", isOverseas = false, sdkInt = 36),
        )
        assertTrue(VivoOsProfile.ORIGIN_OS_7_PLUS.dynamicIconsDefault)

        assertEquals(
            VivoOsProfile.ORIGIN_OS_6,
            classifyVivoOsProfile("", "", isOverseas = false, sdkInt = 36),
        )
        assertEquals(
            VivoOsProfile.ORIGIN_OS_6,
            classifyVivoOsProfile("PD2454", "16.0", isOverseas = false, sdkInt = 35),
        )
        assertEquals(
            VivoOsProfile.ORIGIN_OS_6,
            classifyVivoOsProfile("OriginOS 6", "16.0", isOverseas = false, sdkInt = 36),
        )
        assertTrue(VivoOsProfile.ORIGIN_OS_6.dynamicIconsDefault)

        assertEquals(
            VivoOsProfile.ORIGIN_OS_5,
            classifyVivoOsProfile("OriginOS 5", "15.0", isOverseas = false, sdkInt = 35),
        )
        assertTrue(VivoOsProfile.ORIGIN_OS_5.dynamicIconsDefault)

        assertEquals(
            VivoOsProfile.ORIGIN_OS_4,
            classifyVivoOsProfile("OriginOS 4", "14.0", isOverseas = false, sdkInt = 34),
        )
        assertTrue(VivoOsProfile.ORIGIN_OS_4.dynamicIconsDefault)

        assertEquals(
            VivoOsProfile.ORIGIN_OS_LEGACY,
            classifyVivoOsProfile("OriginOS 3", "13.0", isOverseas = false, sdkInt = 33),
        )
        assertFalse(VivoOsProfile.ORIGIN_OS_LEGACY.dynamicIconsDefault)

        assertEquals(
            VivoOsProfile.UNKNOWN,
            classifyVivoOsProfile("", "", isOverseas = false, sdkInt = 28),
        )
        assertFalse(VivoOsProfile.UNKNOWN.dynamicIconsDefault)
    }

    @Test
    fun presetExpectedFileNameAndLegacyUriMatchContract() {
        val first = VivoFreeThemes.PRESETS.first()
        assertEquals("冰凉的雪夜.itz", first.expectedFileName)
        assertEquals(
            "resdetail://resdetailhost?id=100257215&restype=1&pkg=com.alice.toast.assistant",
            VivoFreeThemes.buildLegacyDetailUri(first.resId, "com.alice.toast.assistant"),
        )
    }
}
