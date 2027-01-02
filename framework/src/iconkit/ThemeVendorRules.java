package iconkit;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Compiled mirror of design/theme-vendors.json (parity verified by tests/test_theme_parity.py). */
public final class ThemeVendorRules {
    private static final long MIB = 1024L * 1024L;
    static final String ENGINE_VERSION = "12.0.0";
    static final String DEFAULT_COLOR_EDITOR_VERSION = "17000";

    static final class SystemFallback {
        final String target;
        final String drawableId;
        final boolean alwaysEmit;

        SystemFallback(String target, String drawableId, boolean alwaysEmit) {
            this.target = target;
            this.drawableId = drawableId;
            this.alwaysEmit = alwaysEmit;
        }
    }

    static final String[] HYPEROS_PREFIXES = new String[]{
        "com.miui.", "com.xiaomi.", "com.mi.", "com.wali.miui.", "status_bar_toggle_", "com.android."
    };
    static final String[] HYPEROS_EXACT = new String[]{
        "android"
    };
    static final String[][] HYPEROS_ALIASES = new String[][]{
        {"com.android.contacts.activities.TwelveKeyDialer", "com.android.contacts.TwelveKeyDialer"},
        {"com.android.contacts.activities.TwelveKeyDialer", "com.android.phone"},
        {"com.android.contacts.activities.TwelveKeyDialer", "com.android.providers.contacts.CallLogProvider"},
        {"com.android.contacts", "com.android.providers.contacts"},
        {"com.miui.weather2", "com.miui.weather"},
        {"com.miui.gallery", "com.android.gallery3d"},
        {"com.android.gallery3d", "com.miui.gallery"},
        {"com.miui.gallery", "com.android.gallery"},
        {"com.android.gallery3d", "com.cooliris.media"},
        {"com.xiaomi.market", "com.miui.supermarket"},
        {"com.wali.miui.networkassistant", "com.android.monitor"},
        {"com.xiaomi.scanner", "com.miui.barcodescanner"},
        {"com.miui.calculator", "com.android.calculator2"},
        {"com.xiaomi.misettings", "com.android.settings"},
        {"com.miui.themestore", "com.android.thememanager"},
        {"com.android.thememanager", "com.miui.themestore"},
        {"com.miui.securitymanager", "com.miui.securitycenter"},
        {"com.android.browser", "com.mi.globalbrowser"},
        {"com.android.browser", "com.miui.browser"},
        {"com.android.providers.downloads.ui", "com.android.providers.downloads"},
        {"com.xiaomi.calendar", "com.android.calendar"},
        {"com.android.calendar", "com.android.providers.calendar"},
        {"com.miui.fm", "com.miui.fmradio"},
        {"com.miui.fmradio", "com.miui.fm"},
        {"com.miui.findmy", "com.xiaomi.finddevice"},
        {"com.miui.findmy", "com.xiaomi.xmsf.FindDevice"},
        {"com.miui.cloudservice", "com.miui.micloudsync"},
        {"com.miui.cloudservice", "com.xiaomi.xmsf.account.ui.MiCloudSettingsActivity"},
        {"com.miui.password", "com.miui.passwords"},
        {"com.miui.securitycenter", "com.miui.securitycenter.Main"},
        {"com.miui.miservice", "com.mi.misupport"},
        {"com.android.calendar", "com.xiaomi.calendar"},
        {"com.android.music", "com.miui.player"},
        {"com.miui.player", "com.miui.playerlite"},
        {"com.miui.player", "com.android.music"},
        {"com.miui.themestore", "com.miui.theme.lite"},
        {"com.xiaomi.gamecenter", "com.xiaomi.glgm"},
        {"com.miui.huanji", "com.mi.global.mimover"},
        {"com.xiaomi.bbs", "com.xiaomi.vipaccount"},
        {"com.xiaomi.bbs", "com.miui.enbbs"},
        {"com.miui.voiceassistProxy", "com.miui.voiceassist"},
        {"com.miui.voiceassist", "com.xiaomi.xiaoailite"},
        {"com.miui.voiceassist", "com.miui.voiceassistProxy"},
        {"com.miui.miservice", "com.miui.bugreport"},
        {"com.miui.calculator", "com.miui.calculator.go"},
        {"com.miui.video", "com.miui.videoplayer"},
        {"com.xiaomi.shop", "com.xiaomi.shopgl"},
        {"com.xiaomi.shop", "com.mi.global.shop"},
        {"com.android.deskclock", "com.miui.deskclock"},
        {"com.android.fileexplorer", "com.mi.android.globalFileexplorer"},
        {"com.miui.securitycenter", "com.miui.securitycenter.MainActivity"},
        {"com.miui.securitycenter", "com.miui.securityscan.MainActivity"},
        {"com.miui.themestore", "com.miui.thememanagerstore.ThemeResourceTabActivity"},
        {"com.android.thememanager", "com.miui.thememanagerstore.ThemeResourceTabActivity"},
        {"com.miui.camera", "com.android.camera"},
        {"com.android.camera", "com.mlab.cam"},
        {"com.android.camera", "com.miui.camera"},
        {"com.android.mms", "com.android.providers.telephony"},
        {"com.android.mms", "com.xiaomi.xmsf.CloudMessaging"},
        {"com.xiaomi.shop", "com.xiaomi.padshop"},
        {"com.xiaomi.gamecenter", "com.xiaomi.gamecenter.pad"},
        {"com.miui.voiceassist", "com.android.voicedialer"},
        {"com.miui.fm", "com.miui.fmservice"},
        {"com.android.fileexplorer", "com.android.documentsui"},
        {"com.android.settings", "com.android.settings.wifi.WifiProvider"},
        {"com.tencent.mobileqq", "com.tencent.qq"},
        {"com.tencent.mobileqq", "com.tencent.android.pad"},
        {"com.mi.health", "com.xiaomi.hm.health"},
        {"com.xiaomi.hm.health", "com.mi.health"},
        {"com.miui.supermarket", "com.xiaomi.market"},
        {"com.android.providers.downloads", "com.android.providers.downloads.ui"},
        {"com.miui.passwords", "com.miui.password"},
        {"com.miui.securitycenter", "com.miui.securitymanager"},
        {"com.miui.fmradio", "com.miui.fmservice"},
        {"com.miui.findmy", "com.xiaomi.tag"},
        {"com.hipu.yidian", "com.yidian.xiaomi"},
        {"com.miui.minors", "com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity"},
        {"com.android.settings", "com.xiaomi.misettings"},
        {"com.miui.deskclock", "com.android.deskclock"},
        {"com.miui.videoplayer", "com.miui.video"},
        {"com.miui.securityadd", "com.miui.gamebooster.GameBoosterLauncherAlias"},
    };
    static final SystemFallback[] HYPEROS_FALLBACKS = new SystemFallback[]{
        new SystemFallback("status_bar_toggle_lock", "icon8ac90cfc", true),
        new SystemFallback("status_bar_toggle_lock_on", "icon8ac90cfc", true),
        new SystemFallback("com.android.thememanager", "icon9f79cdd9", false),
        new SystemFallback("com.miui.themestore", "icon9f79cdd9", false),
        new SystemFallback("com.miui.calculator", "icon3c302a2d", false),
        new SystemFallback("com.miui.calculator.go", "icon3c302a2d", false),
        new SystemFallback("com.miui.video", "iconb516c70f", false),
        new SystemFallback("com.miui.videoplayer", "iconb516c70f", false),
        new SystemFallback("com.mi.android.globalFileexplorer", "icon4bd10688", false),
        new SystemFallback("com.android.quicksearchbox", "iconf42174db", false),
        new SystemFallback("com.miui.voiceassist", "toast_mail_2d7da5df00", false),
        new SystemFallback("com.miui.cloudservice", "icon891a20f7", false),
        new SystemFallback("com.xiaomi.gamecenter", "iconfe909574", false),
        new SystemFallback("com.android.updater", "toast_mail_2b18067efe", false),
        new SystemFallback("com.mi.misupport", "icon8a44bb5f", false),
        new SystemFallback("com.miui.mishare.connectivity", "icon5fe0b167", false),
        new SystemFallback("com.xiaomi.mirror", "toast_moto_connect", false),
        new SystemFallback("com.miui.notes", "icon10af872e", false),
        new SystemFallback("com.miui.gallery", "icon1755db2a", false),
        new SystemFallback("com.miui.deskclock", "icon1b207903", false),
        new SystemFallback("com.miui.camera", "iconf7872952", false),
        new SystemFallback("com.android.camera", "iconf7872952", false),
        new SystemFallback("com.miui.compass", "icon8bc45f6f", false),
        new SystemFallback("com.miui.screenrecorder", "iconb1252bc1", false),
        new SystemFallback("com.miui.player", "iconeb4af34d", false),
        new SystemFallback("com.miui.huanji", "icon800b12e9", false),
        new SystemFallback("com.miui.securitycenter", "icon56a529ba", false),
        new SystemFallback("com.miui.voiceassistProxy", "toast_mail_2d7da5df00", false),
        new SystemFallback("status_bar_toggle_lock", "generic_lock", true),
        new SystemFallback("status_bar_toggle_lock_on", "generic_lock", true),
        new SystemFallback("status_bar_toggle_torch_off", "generic_flashlight", true),
        new SystemFallback("status_bar_toggle_torch_on", "generic_flashlight", true),
        new SystemFallback("status_bar_toggle_flight_mode_off", "generic_plane", true),
        new SystemFallback("status_bar_toggle_flight_mode_on", "generic_plane", true),
        new SystemFallback("status_bar_toggle_wifi_off", "generic_router", true),
        new SystemFallback("status_bar_toggle_wifi_on", "generic_router", true),
        new SystemFallback("status_bar_toggle_wifi_ap_off", "generic_dish", true),
        new SystemFallback("status_bar_toggle_wifi_ap_on", "generic_dish", true),
        new SystemFallback("status_bar_toggle_data_off", "generic_app_nettool", true),
        new SystemFallback("status_bar_toggle_data_on", "generic_app_nettool", true),
        new SystemFallback("status_bar_toggle_bluetooth_off", "generic_app_earbuds", true),
        new SystemFallback("status_bar_toggle_bluetooth_on", "generic_app_earbuds", true),
        new SystemFallback("android", "generic_robot", false),
        new SystemFallback("com.android.bluetooth", "generic_app_earbuds", false),
        new SystemFallback("com.android.system.usb_notifications_button", "generic_usb", false),
        new SystemFallback("com.android.systemui", "generic_switch", false),
        new SystemFallback("com.miui.hybrid", "generic_module", false),
        new SystemFallback("com.xiaomi.tag", "toast_mi_find", false),
        new SystemFallback("com.xiaomi.tag", "generic_map", false),
        new SystemFallback("com.yidian.xiaomi", "iconbacc0ae3", false),
        new SystemFallback("com.yidian.xiaomi", "generic_news", false),
        new SystemFallback("com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity", "toast_feedback_minormode", false),
        new SystemFallback("com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity", "toast_mi_family", false),
        new SystemFallback("com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity", "generic_shield", false),
        new SystemFallback("com.xiaomi.market", "generic_app_store", false),
        new SystemFallback("com.xiaomi.shop", "generic_app_shop", false),
        new SystemFallback("com.xiaomi.gamecenter", "generic_app_gamebox", false),
        new SystemFallback("com.miui.voiceassist", "generic_app_ai", false),
        new SystemFallback("com.miui.voiceassistProxy", "generic_app_ai", false),
        new SystemFallback("com.miui.cloudservice", "generic_cloud", false),
        new SystemFallback("com.miui.findmy", "toast_mi_find", false),
        new SystemFallback("com.miui.findmy", "generic_map", false),
        new SystemFallback("com.miui.password", "generic_app_vault", false),
        new SystemFallback("com.android.providers.downloads.ui", "generic_download", false),
        new SystemFallback("com.duokan.reader", "generic_app_reader", false),
        new SystemFallback("com.duokan.phone.remotecontroller", "generic_remote", false),
        new SystemFallback("com.xiaomi.mico", "generic_speaker", false),
        new SystemFallback("com.mi.health", "generic_app_health", false),
        new SystemFallback("com.miui.creation", "generic_palette", false),
        new SystemFallback("com.miui.fm", "generic_radio", false),
        new SystemFallback("com.xiaomi.scanner", "generic_scanner", false),
        new SystemFallback("com.miui.screenrecorder", "generic_app_screenrec", false),
        new SystemFallback("com.miui.compass", "generic_compass", false),
        new SystemFallback("com.miui.huanji", "generic_app_transfer", false),
        new SystemFallback("com.miui.virtualsim", "generic_globe", false),
        new SystemFallback("com.xiaomi.bbs", "generic_app_forum", false),
        new SystemFallback("com.miui.miservice", "icon8a44bb5f", false),
        new SystemFallback("com.miui.miservice", "generic_toolbag", false),
        new SystemFallback("com.android.updater", "generic_gear", false),
        new SystemFallback("com.android.thememanager", "generic_app_wallpaper", false),
        new SystemFallback("com.miui.calculator", "generic_calculator", false),
        new SystemFallback("com.miui.video", "generic_app_video", false),
        new SystemFallback("com.mi.android.globalFileexplorer", "generic_app_files", false),
        new SystemFallback("com.android.quicksearchbox", "generic_lens", false),
        new SystemFallback("com.miui.notes", "generic_app_note", false),
        new SystemFallback("com.miui.gallery", "generic_app_gallery", false),
        new SystemFallback("com.miui.deskclock", "generic_alarm", false),
        new SystemFallback("com.android.camera", "generic_camera", false),
        new SystemFallback("com.miui.player", "generic_app_music", false),
        new SystemFallback("com.miui.securitycenter", "generic_shield", false),
    };

    static final String[] HUAWEI_PREFIXES = new String[]{
        "com.huawei.", "com.ohos.", "com.android."
    };
    static final String[] HUAWEI_EXACT = new String[]{
        "com.example.android.notepad"
    };
    static final String[][] HUAWEI_ALIASES = new String[][]{
        {"com.android.contacts", "com.huawei.contacts"},
        {"com.huawei.himovie", "com.huawei.himovie.overseas"},
        {"com.huawei.gamebox", "com.huawei.gamecenter"},
        {"com.huawei.hwireader", "com.huawei.hwread.dz"},
        {"com.huawei.hwireader", "com.huawei.hwread.al"},
        {"com.huawei.hwireader", "com.huawei.hwread.dznew"},
        {"com.huawei.hwsearch", "com.huawei.search"},
        {"com.huawei.mirror", "com.android.hwmirror"},
        {"com.huawei.gamebox", "com.huawei.gamebox.global"},
        {"com.huawei.himovie", "com.huawei.himovie.local"},
        {"com.huawei.himovie", "com.huawei.hwvplayer"},
        {"com.huawei.himovie", "com.huawei.hwvplayer.youku"},
        {"com.huawei.music", "com.huawei.music.local"},
        {"com.huawei.android.tips", "com.huawei.tipsove"},
        {"com.huawei.android.totemweather", "com.huawei.android.totemweatherapp"},
        {"com.huawei.filemanager", "com.huawei.hidisk"},
        {"com.huawei.vassistant", "com.huawei.hiassistantoversea"},
        {"com.android.settings", "com.huawei.hmos.settings"},
        {"com.huawei.camera", "com.huawei.hmos.camera"},
        {"com.huawei.browser", "com.huawei.hmos.browser"},
        {"com.huawei.calculator", "com.huawei.hmos.calculator"},
        {"com.huawei.calendar", "com.huawei.hmos.calendar"},
        {"com.huawei.deskclock", "com.huawei.hmos.clock"},
        {"com.huawei.hicloud", "com.huawei.hmos.clouddrive"},
        {"com.hicloud.android.clone", "com.huawei.hmos.dataclone"},
        {"com.android.email", "com.huawei.hmos.email"},
        {"com.huawei.filemanager", "com.huawei.hmos.files"},
        {"com.huawei.android.findmyphone", "com.huawei.hmos.finddevice"},
        {"com.huawei.health", "com.huawei.hmos.health"},
        {"com.huawei.hiskytone", "com.huawei.hmos.hiskytone"},
        {"com.huawei.maps.app", "com.huawei.hmos.maps.app"},
        {"com.huawei.meetime", "com.huawei.hmos.meetime"},
        {"com.huawei.phoneservice", "com.huawei.hmos.myhuawei"},
        {"com.huawei.notepad", "com.huawei.hmos.notepad"},
        {"com.huawei.photos", "com.huawei.hmos.photos"},
        {"com.huawei.android.remotecontroller", "com.huawei.hmos.remotecontroller"},
        {"com.huawei.soundrecorder", "com.huawei.hmos.soundrecorder"},
        {"com.huawei.android.tips", "com.huawei.hmos.tips"},
        {"com.huawei.vassistant", "com.huawei.hmos.vassistant.launcher"},
        {"com.vmall.client", "com.huawei.hmos.vmall"},
        {"com.huawei.wallet", "com.huawei.hmos.wallet"},
        {"com.huawei.appmarket", "com.huawei.hmsapp.appgallery"},
        {"com.huawei.hwireader", "com.huawei.hmsapp.books"},
        {"com.huawei.compass", "com.huawei.hmsapp.compass"},
        {"com.huawei.gamebox", "com.huawei.hmsapp.gamecenter"},
        {"com.huawei.himovie", "com.huawei.hmsapp.himovie"},
        {"com.huawei.music", "com.huawei.hmsapp.music"},
        {"com.huawei.android.thememanager", "com.huawei.hmsapp.thememanager"},
        {"com.huawei.android.totemweather", "com.huawei.hmsapp.totemweather"},
        {"com.android.contacts", "com.ohos.contacts"},
        {"com.android.mms", "com.ohos.mms"},
        {"com.huawei.HwMultiScreenShot", "com.android.systemui.flashlight.FlashlightActivity"},
    };
    static final SystemFallback[] HUAWEI_FALLBACKS = new SystemFallback[]{
        new SystemFallback("com.huawei.hinote", "icon10af872e", false),
        new SystemFallback("com.huawei.hwsearch", "iconf42174db", false),
        new SystemFallback("com.huawei.health", "icon9722ce79", false),
        new SystemFallback("com.huawei.gameassistant", "iconfe909574", false),
        new SystemFallback("com.huawei.hwireader", "icon51cde75c", false),
        new SystemFallback("com.huawei.gamebox", "iconfe909574", false),
        new SystemFallback("com.huawei.ar.measure", "icon9c1e1240", false),
        new SystemFallback("com.huawei.hicloud", "icon891a20f7", false),
        new SystemFallback("com.huawei.KoBackup", "app_databackup_foss", false),
        new SystemFallback("com.huawei.gamebox.global", "iconfe909574", false),
        new SystemFallback("com.huawei.notepad", "icon10af872e", false),
        new SystemFallback("com.huawei.soundrecorder", "iconf77dd4e4", false),
        new SystemFallback("com.huawei.systemmanager", "icon56a529ba", false),
        new SystemFallback("com.huawei.photos", "icon1755db2a", false),
        new SystemFallback("com.huawei.calendar", "iconf68411cf", false),
        new SystemFallback("com.huawei.deskclock", "icon1b207903", false),
        new SystemFallback("com.huawei.calculator", "icon3c302a2d", false),
        new SystemFallback("com.huawei.compass", "icon8bc45f6f", false),
        new SystemFallback("com.huawei.android.hwouc", "toast_mail_2b18067efe", false),
    };

    static final String[] HONOR_PREFIXES = new String[]{
        "com.hihonor.", "com.honor.", "com.android."
    };
    static final String[] HONOR_EXACT = new String[]{
        "com.example.android.notepad"
    };
    static final String[][] HONOR_ALIASES = new String[][]{
        {"com.android.contacts", "com.hihonor.contacts"},
        {"com.huawei.contacts", "com.hihonor.contacts"},
        {"com.huawei.browser", "com.honor.browser"},
        {"com.honor.browser", "com.hihonor.android.browser"},
        {"com.honor.browser", "com.hihonor.baidu.browser"},
        {"com.huawei.browser", "com.hihonor.android.browser"},
        {"com.huawei.browser", "com.hihonor.baidu.browser"},
        {"com.hihonor.android.totemweather", "com.hihonor.android.totemweatherapp"},
        {"com.huawei.android.totemweather", "com.hihonor.android.totemweatherapp"},
        {"com.huawei.himovie", "com.hihonor.video"},
        {"com.huawei.music", "com.hihonor.music"},
        {"com.huawei.hwireader", "com.hihonor.dz.reader"},
        {"com.huawei.hwsearch", "com.hihonor.search"},
        {"com.huawei.mirror", "com.android.hwmirror"},
        {"com.hihonor.mirror", "com.android.hwmirror"},
        {"com.huawei.android.findmyphone", "com.hihonor.findmydevice"},
        {"com.huawei.hiskytone", "com.hihonor.redteamobile.roaming"},
        {"com.huawei.fans", "com.honor.club"},
        {"com.huawei.ar.measure", "com.hihonor.ar.measure"},
        {"com.huawei.hicloud", "com.hihonor.hncloud"},
        {"com.huawei.KoBackup", "com.hihonor.KoBackup"},
        {"com.huawei.tips", "com.hihonor.tips"},
        {"com.huawei.himovie", "com.hihonor.hnvideoplayer"},
        {"com.huawei.music", "com.hihonor.hnmusicplayer"},
        {"com.android.mms", "com.hihonor.mms"},
        {"com.huawei.camera", "com.hihonor.camera"},
        {"com.hihonor.camera", "com.honor.camera"},
        {"com.huawei.calendar", "com.hihonor.calendar"},
        {"com.android.calendar", "com.hihonor.calendar"},
        {"com.huawei.deskclock", "com.hihonor.deskclock"},
        {"com.android.deskclock", "com.hihonor.deskclock"},
        {"com.huawei.calculator", "com.hihonor.calculator"},
        {"com.huawei.photos", "com.hihonor.photos"},
        {"com.huawei.systemmanager", "com.hihonor.systemmanager"},
        {"com.hihonor.systemmanager", "com.hihonor.devicemanager"},
        {"com.huawei.notepad", "com.hihonor.notepad"},
        {"com.huawei.soundrecorder", "com.hihonor.soundrecorder"},
        {"com.huawei.compass", "com.hihonor.compass"},
        {"com.huawei.filemanager", "com.hihonor.filemanager"},
        {"com.huawei.android.thememanager", "com.hihonor.android.thememanager"},
        {"com.huawei.android.hwouc", "com.hihonor.ouc"},
        {"com.huawei.android.remotecontroller", "com.hihonor.android.remotecontroller"},
        {"com.huawei.android.FMRadio", "com.hihonor.android.fmradio"},
        {"com.hihonor.hnoffice", "com.hihonor.hnofficelauncher"},
        {"com.huawei.health", "com.hihonor.health"},
        {"com.huawei.phoneservice", "com.hihonor.phoneservice"},
    };
    static final SystemFallback[] HONOR_FALLBACKS = new SystemFallback[]{
        new SystemFallback("com.hihonor.email", "iconbd864817", false),
        new SystemFallback("com.hihonor.search", "iconf42174db", false),
        new SystemFallback("com.hihonor.wallet", "icon8af3ce61", false),
        new SystemFallback("com.hihonor.video", "iconb516c70f", false),
        new SystemFallback("com.hihonor.music", "iconeb4af34d", false),
        new SystemFallback("com.hihonor.gamecenter", "iconfe909574", false),
        new SystemFallback("com.hihonor.ar.measure", "icon9c1e1240", false),
        new SystemFallback("com.hihonor.hncloud", "icon891a20f7", false),
        new SystemFallback("com.hihonor.KoBackup", "app_databackup_foss", false),
        new SystemFallback("com.hihonor.devicemanager", "toast_mail_36bd41a2f2", false),
        new SystemFallback("com.hihonor.devicefinder", "toast_mail_f0077b42d7", false),
        new SystemFallback("com.hihonor.systemmanager", "icon56a529ba", false),
        new SystemFallback("com.hihonor.notepad", "icon10af872e", false),
        new SystemFallback("com.hihonor.soundrecorder", "iconf77dd4e4", false),
        new SystemFallback("com.hihonor.compass", "icon8bc45f6f", false),
        new SystemFallback("com.hihonor.ouc", "toast_mail_2b18067efe", false),
        new SystemFallback("com.hihonor.magicvoice", "toast_honor_yoyo", false),
        new SystemFallback("com.hihonor.magictranslate", "toast_honor_translate", false),
        new SystemFallback("com.hihonor.phoneservice", "toast_my_honor", false),
        new SystemFallback("com.hihonor.appmarket", "toast13_1_03", false),
    };

    static final String[] VIVO_PREFIXES = new String[]{
        "com.vivo.", "com.bbk.", "com.iqoo.", "com.android."
    };
    static final String[] VIVO_EXACT = new String[0];
    static final String[][] VIVO_ALIASES = new String[][]{
        {"com.android.bbkcalculator", "com.bbk.calculator"},
        {"com.vivo.calculator", "com.bbk.calculator"},
        {"com.android.notes", "com.vivo.notes"},
        {"com.android.VideoPlayer", "com.vivo.video"},
        {"com.vivo.space", "com.vivo.tips"},
        {"com.android.dialer", "com.android.dialer.BBKTwelveKeyDialer"},
        {"com.android.dialer", "com.android.dialer.TwelveKeyDialer"},
        {"com.android.dialer", "com.android.contacts.TwelveKeyDialer"},
        {"com.android.dialer.DialtactsActivity", "com.android.dialer.BBKTwelveKeyDialer"},
        {"com.bbk.cloud", "com.vivo.cloud"},
        {"com.android.camera", "com.android.camera.packet.CameraPacketActivity"},
        {"com.android.camera", "com.android.camera.packet.CameraPacketShortcutActivity"},
        {"com.android.camera", "com.vivo.alphacamera"},
        {"com.vivo.weather", "com.vivo.weather.WeatherMain"},
        {"com.android.bbksoundrecorder", "com.vivo.soundrecorder"},
        {"com.vivo.soundrecorder", "com.android.bbksoundrecorder"},
        {"com.iqoo.secure", "com.vivo.imanager"},
        {"com.vivo.imanager", "com.iqoo.secure"},
        {"com.bbk.appstore", "com.vivo.appstore"},
        {"com.vivo.appstore", "com.bbk.appstore"},
        {"com.vivo.feedback", "com.bbk.iqoo.feedback"},
        {"com.vivo.game", "com.vivo.gamecube"},
        {"com.vivo.exhealth", "com.vivo.health"},
        {"com.vivo.space", "com.vivo.website"},
        {"com.vivo.space", "com.vivo.website.gdpr"},
        {"com.vivo.Tips", "com.vivo.tips"},
        {"com.vivo.car.networking", "com.vivo.carlauncher"},
        {"com.vivo.carlauncher", "com.vivo.car.networking"},
        {"com.vivo.agent", "com.vivo.assistant"},
        {"com.vivo.assistant", "com.vivo.agent"},
        {"com.vivo.puresearch", "com.vivo.globalsearch"},
        {"com.vivo.globalsearch", "com.vivo.puresearch"},
        {"com.vivo.familycare.local", "com.vivo.familycare"},
        {"com.bbk.calculator", "com.android.bbkcalculator"},
        {"com.android.bbkcalculator", "com.vivo.calculator"},
        {"com.vivo.notes", "com.android.notes"},
        {"com.vivo.video", "com.android.VideoPlayer"},
        {"com.vivo.health", "com.vivo.exhealth"},
        {"com.vivo.gallery", "com.android.gallery3d.vivo.GalleryTabActivity"},
    };
    static final SystemFallback[] VIVO_FALLBACKS = new SystemFallback[]{
        new SystemFallback("com.android.camera.packet.CameraPacketActivity", "app_vivo_camera_packet", false),
        new SystemFallback("com.android.camera.packet.CameraPacketShortcutActivity", "app_vivo_camera_packet", false),
        new SystemFallback("com.android.camera", "iconf7872952", false),
        new SystemFallback("com.vivo.globalsearch", "iconf42174db", false),
        new SystemFallback("com.vivo.gamespace", "iconfe909574", false),
        new SystemFallback("com.bbk.calculator", "icon3c302a2d", false),
        new SystemFallback("com.vivo.video", "iconb516c70f", false),
        new SystemFallback("com.vivo.cloud", "icon891a20f7", false),
        new SystemFallback("com.vivo.assistant", "icon2e75b84c", false),
        new SystemFallback("com.vivo.scanner", "icon63c38584", false),
        new SystemFallback("com.vivo.smartshot", "app_sydo_longscreenshot_8db0a8", false),
        new SystemFallback("com.vivo.videoeditor", "icon4a49a4da", false),
        new SystemFallback("com.vivo.imanager", "os_manager", false),
        new SystemFallback("com.iqoo.secure", "os_manager", false),
        new SystemFallback("com.vivo.appstore", "toast13_1_01", false),
        new SystemFallback("com.vivo.ai.copilot", "os_blueheart", false),
        new SystemFallback("com.vivo.notes", "icon10af872e", false),
        new SystemFallback("com.vivo.gallery", "icon1755db2a", false),
        new SystemFallback("com.bbk.calendar", "iconf68411cf", false),
        new SystemFallback("com.vivo.browser", "iconb3978f8a", false),
        new SystemFallback("com.vivo.carlauncher", "toast_vivo_car", false),
        new SystemFallback("com.vivo.favorite", "toast_vivo_memory", false),
        new SystemFallback("com.vivo.card", "toast_vivo_cards", false),
        new SystemFallback("com.vivo.pcsuite", "toast_vivo_suite", false),
        new SystemFallback("com.vivo.connbase", "toast_vivo_connect", false),
        new SystemFallback("com.vivo.hiboard", "toast_vivo_board", false),
        new SystemFallback("com.vivo.musicwidgetmix", "app_vivo_origin_player", false),
        new SystemFallback("com.vivo.moodcube", "app_vivo_moodcube", false),
        new SystemFallback("com.vivo.usercenter", "app_vivo_usercenter", false),
        new SystemFallback("com.vivo.cowork", "app_vivo_cowork", false),
        new SystemFallback("com.vivo.car.networking", "toast_vivo_car", false),
        new SystemFallback("com.vivo.vhome", "app_vivo_vhome", false),
        new SystemFallback("com.vivo.easyshare", "icon5fe0b167", false),
        new SystemFallback("com.vivo.wallet", "icon8af3ce61", false),
        new SystemFallback("com.vivo.weather", "icone913221f", false),
        new SystemFallback("com.vivo.compass", "icon8bc45f6f", false),
        new SystemFallback("com.bbk.theme", "icon9f79cdd9", false),
    };

    static final String[] COLOROS_PREFIXES = new String[]{
        "com.coloros.", "com.oplus.", "com.oppo.", "com.oneplus.", "com.heytap.", "com.nearme.", "com.realme.", "com.finshell.", "com.android."
    };
    static final String[] COLOROS_EXACT = new String[0];
    static final String[][] COLOROS_ALIASES = new String[][]{
        {"com.heytap.themestore", "com.nearme.themespace"},
        {"com.heytap.market", "com.oppo.market"},
        {"com.coloros.weather2", "com.coloros.weather"},
        {"com.coloros.weather2", "com.oneplus.weather"},
        {"com.heytap.yoli", "com.coloros.video"},
        {"com.coloros.soundrecorder", "com.oneplus.soundrecorder"},
        {"com.oplus.games", "com.coloros.gamespace"},
        {"com.oplus.games", "com.oplus.gamespace"},
        {"com.oplus.games", "com.oneplus.gamespace"},
        {"com.oplus.games", "com.coloros.gamespaceui"},
        {"com.coloros.gamespace", "com.coloros.gamespaceui"},
        {"com.android.dialer", "com.android.phone"},
        {"com.android.contacts", "com.android.providers.contacts"},
        {"com.coloros.calendar", "com.android.providers.calendar"},
        {"com.coloros.calendar", "com.oplus.calendar"},
        {"com.coloros.calendar", "com.oneplus.calendar"},
        {"com.coloros.weather2", "net.oneplus.weather"},
        {"com.coloros.alarmclock", "com.oneplus.deskclock"},
        {"com.coloros.phonemanager", "com.coloros.safecenter"},
        {"com.coloros.phonemanager", "com.oplus.phonemanager"},
        {"com.coloros.phonemanager", "com.oplus.phonemanagerlite"},
        {"com.coloros.phonemanager", "com.oneplus.security"},
        {"com.coloros.calculator", "com.oneplus.calculator"},
        {"com.coloros.note", "com.oneplus.note"},
        {"com.coloros.filemanager", "com.oppo.filemanager"},
        {"com.coloros.filemanager", "com.oneplus.filemanager"},
        {"com.coloros.gallery3d", "com.oppo.gallery3d"},
        {"com.coloros.gallery3d", "com.oneplus.gallery"},
        {"com.coloros.backuprestore", "com.oplus.phoneclone"},
        {"com.coloros.backuprestore", "com.oneplus.backuprestore"},
        {"com.coloros.backuprestore", "com.realme.backuprestore"},
        {"com.coloros.compass2", "com.coloros.compass"},
        {"com.coloros.compass2", "com.oppo.compass"},
        {"com.coloros.wallet", "com.finshell.wallet"},
        {"com.coloros.wallet", "com.heytap.wallet"},
        {"com.coloros.calendar", "com.oppo.calendar"},
        {"com.oplus.camera", "com.oppo.camera"},
        {"com.oplus.camera", "com.oneplus.camera"},
        {"com.oplus.dialer", "com.oneplus.dialer"},
        {"com.heytap.themestore", "com.oplus.themestore"},
        {"com.coloros.operationtips", "com.oplus.tips"},
        {"com.coloros.videoeditor", "com.oplus.videoeditor"},
        {"com.heytap.music", "com.oppo.music"},
        {"com.heytap.music", "com.realme.as.music"},
        {"com.heytap.yoli", "com.coloros.yoli"},
        {"com.heytap.yoli", "com.oppo.video"},
        {"com.heytap.vip", "com.oppo.usercenter"},
        {"com.oplus.member", "com.oneplus.member"},
        {"com.heytap.reader", "com.oppo.reader"},
        {"com.heytap.book", "com.oppo.book"},
        {"com.heytap.store", "com.heytap.mall"},
        {"com.heytap.store", "com.oppo.store.saas"},
        {"com.heytap.health", "com.heytap.health.international"},
        {"com.heytap.health", "com.oneplus.health.international"},
        {"com.oneplus.store", "com.oneplus.mall"},
        {"com.coloros.speechassist", "com.heytap.speechassist"},
        {"com.coloros.bbs", "com.oppo.community"},
        {"com.coloros.bbs", "com.oppo.community.global"},
        {"com.oplus.logkit", "com.oneplus.opbugreport"},
        {"com.heytap.themestore", "com.nearme.themestore"},
        {"com.heytap.browser", "com.oplus.browser"},
        {"com.heytap.browser", "com.coloros.browser"},
        {"com.heytap.browser", "com.nearme.browser"},
        {"com.heytap.browser", "com.android.browser"},
        {"com.heytap.cloud", "com.nearme.ocloud"},
        {"com.heytap.gamecenter", "com.nearme.gamecenter"},
        {"com.heytap.play", "com.nearme.play"},
        {"com.heytap.play", "com.oplus.play"},
        {"com.heytap.reader", "com.oplus.reader"},
        {"com.coloros.backuprestore", "com.oplus.backuprestore"},
        {"com.coloros.backuprestore", "com.heytap.backuprestore"},
        {"com.coloros.backuprestore", "com.oppo.backuprestore"},
        {"com.coloros.backuprestore", "com.nearme.sync"},
        {"com.coloros.findmyphone", "com.coloros.findphone.client"},
        {"com.coloros.findmyphone", "com.coloros.findphone.client2"},
        {"com.coloros.findmyphone", "com.oppo.findmyphone"},
        {"com.coloros.onekeylockscreen", "com.opluskgd.onetaplocking"},
        {"com.coloros.ota", "com.coloros.colorosupdater"},
        {"com.coloros.ota", "com.oppo.ota"},
        {"com.coloros.flashlight", "com.oppo.flashlight"},
        {"com.coloros.gallery3d", "com.coloros.gallery"},
        {"com.heytap.vip", "com.oneplus.member"},
        {"com.heytap.vip", "com.oplus.vip"},
        {"com.heytap.vip", "com.heytap.usercenter"},
        {"com.heytap.smarthome", "com.oppo.ohome"},
        {"com.coloros.bbs", "com.coloros.bbs2"},
        {"com.coloros.bbs", "com.oneplus.bbs"},
        {"com.android.dialer", "com.android.incallui"},
        {"com.coloros.weather2", "com.oppo.weather"},
    };
    static final SystemFallback[] COLOROS_FALLBACKS = new SystemFallback[]{
        new SystemFallback("com.android.contacts", "icon051c2cc1", false),
        new SystemFallback("com.android.dialer", "icon55084832", false),
        new SystemFallback("com.android.mms", "icon7eaca9fc", false),
        new SystemFallback("com.android.browser", "iconb3978f8a", false),
        new SystemFallback("com.android.email", "iconbd864817", false),
        new SystemFallback("com.android.gallery3d", "icon1755db2a", false),
        new SystemFallback("com.coloros.soundrecorder", "iconf77dd4e4", false),
        new SystemFallback("com.heytap.smarthome", "icon2ac7d03b", false),
        new SystemFallback("com.coloros.gamespace", "iconfe909574", false),
        new SystemFallback("com.oplus.gamespace", "iconfe909574", false),
        new SystemFallback("com.oneplus.gamespace", "iconfe909574", false),
        new SystemFallback("com.heytap.quicksearchbox", "iconf42174db", false),
        new SystemFallback("com.nearme.themespace", "icon9f79cdd9", false),
        new SystemFallback("com.coloros.gamespaceui", "iconfe909574", false),
        new SystemFallback("com.coloros.findmyphone", "iconb9f239d6", false),
        new SystemFallback("com.oneplus.market", "toast_app_market", false),
        new SystemFallback("com.coloros.floatassistant", "app_ksxkq_floating_8060a0", false),
        new SystemFallback("com.oplus.linker", "toast_moto_connect", false),
        new SystemFallback("com.oplus.phonemanager", "icon56a529ba", false),
        new SystemFallback("com.coloros.phonemanager", "icon56a529ba", false),
        new SystemFallback("com.coloros.calculator", "icon3c302a2d", false),
        new SystemFallback("com.coloros.note", "icon10af872e", false),
        new SystemFallback("com.coloros.filemanager", "icon4bd10688", false),
        new SystemFallback("com.coloros.gallery3d", "icon1755db2a", false),
        new SystemFallback("com.coloros.screenrecorder", "iconb1252bc1", false),
        new SystemFallback("com.coloros.backuprestore", "icon35b8380b", false),
        new SystemFallback("com.coloros.compass2", "icon8bc45f6f", false),
        new SystemFallback("com.coloros.wallet", "icon8af3ce61", false),
        new SystemFallback("com.coloros.calendar", "iconf68411cf", false),
        new SystemFallback("com.oplus.camera", "iconf7872952", false),
        new SystemFallback("com.android.camera", "iconf7872952", false),
        new SystemFallback("com.heytap.market", "toast13_1_04", false),
        new SystemFallback("com.heytap.vip", "iconbaba5f1d", false),
        new SystemFallback("com.android.stk", "icon6c952945", false),
    };

    static String vendorKey(ThemeArchive.Format format) {
        switch (format) {
            case MTZ:
            case MAGISK: return "hyperos";
            case HWT: return "huawei";
            case HNT: return "honor";
            case ITZ:
            case ITZ_COMPAT:
            case MAGISK_VIVO: return "vivo";
            case COLOR: return "coloros";
            default: return null;
        }
    }

    static String[][] aliases(ThemeArchive.Format format) {
        String k = vendorKey(format);
        if ("hyperos".equals(k)) return HYPEROS_ALIASES;
        if ("huawei".equals(k)) return HUAWEI_ALIASES;
        if ("honor".equals(k)) return HONOR_ALIASES;
        if ("vivo".equals(k)) return VIVO_ALIASES;
        if ("coloros".equals(k)) return COLOROS_ALIASES;
        return null;
    }

    static SystemFallback[] fallbacks(ThemeArchive.Format format) {
        String k = vendorKey(format);
        if ("hyperos".equals(k)) return HYPEROS_FALLBACKS;
        if ("huawei".equals(k)) return HUAWEI_FALLBACKS;
        if ("honor".equals(k)) return HONOR_FALLBACKS;
        if ("vivo".equals(k)) return VIVO_FALLBACKS;
        if ("coloros".equals(k)) return COLOROS_FALLBACKS;
        return null;
    }

    static boolean isVendorSystemKey(ThemeArchive.Format format, String key) {
        if (key == null || key.isEmpty()) return false;
        String k = vendorKey(format);
        String[] prefixes;
        String[] exact;
        if ("hyperos".equals(k)) { prefixes = HYPEROS_PREFIXES; exact = HYPEROS_EXACT; }
        else if ("huawei".equals(k)) { prefixes = HUAWEI_PREFIXES; exact = HUAWEI_EXACT; }
        else if ("honor".equals(k)) { prefixes = HONOR_PREFIXES; exact = HONOR_EXACT; }
        else if ("vivo".equals(k)) { prefixes = VIVO_PREFIXES; exact = VIVO_EXACT; }
        else if ("coloros".equals(k)) { prefixes = COLOROS_PREFIXES; exact = COLOROS_EXACT; }
        else return false;
        for (String e : exact) if (key.equals(e)) return true;
        for (String p : prefixes) if (key.startsWith(p)) return true;
        return false;
    }

    static int canvas(ThemeArchive.Format format) {
        switch (format) {
            case ITZ: return 240;
            case ITZ_COMPAT: return 192;
            case MTZ: return 224;
            case HWT: return 192;
            case HNT: return 192;
            case COLOR: return 192;
            case MAGISK: return 224;
            case MAGISK_VIVO: return 240;
            default: return 192;
        }
    }

    static int inset(ThemeArchive.Format format) {
        switch (format) {
            case ITZ: return 14;
            case ITZ_COMPAT: return 0;
            case MTZ: return 0;
            case HWT: return 0;
            case HNT: return 6;
            case COLOR: return 0;
            case MAGISK: return 0;
            case MAGISK_VIVO: return 14;
            default: return 0;
        }
    }

    public static int plateInset(ThemeArchive.Format format) {
        switch (format) {
            case ITZ:
            case MAGISK_VIVO:
                return 8;
            case HNT:
                return 10;
            default:
                return 0;
        }
    }

    /** Normalized draw side compensating for source canvas fill so all packs share uniform visual size. */
    public static int packDrawSide(ThemeArchive.Format format, String packStyle) {
        double sourceFill;
        if (packStyle == null || packStyle.isEmpty()) {
            sourceFill = 1.0;
        } else {
            sourceFill = 280.0 / 288.0;
        }
        int targetContent;
        switch (format) {
            case ITZ:
            case MAGISK_VIVO:
                targetContent = 212;
                break;
            case ITZ_COMPAT:
            case HWT:
            case COLOR:
                targetContent = 182;
                break;
            case HNT:
                targetContent = 174;
                break;
            case MTZ:
            case MAGISK:
                targetContent = 212;
                break;
            default:
                return canvas(format) - 2 * inset(format);
        }
        return (int) Math.round(targetContent / sourceFill);
    }

    static int maxIcons(ThemeArchive.Format format) {
        switch (format) {
            case ITZ: return 2000;
            case ITZ_COMPAT: return 2000;
            case MTZ: return 18000;
            case HWT: return 18000;
            case HNT: return 18000;
            case COLOR: return 18000;
            case MAGISK: return 18000;
            case MAGISK_VIVO: return 18000;
            default: return Integer.MAX_VALUE;
        }
    }

    static long maxBytes(ThemeArchive.Format format) {
        switch (format) {
            case ITZ: return 240L * MIB;
            case ITZ_COMPAT: return 240L * MIB;
            case MTZ: return 240L * MIB;
            case HWT: return 192L * MIB;
            case HNT: return 96L * MIB;
            case COLOR: return 240L * MIB;
            case MAGISK: return Long.MAX_VALUE;
            case MAGISK_VIVO: return Long.MAX_VALUE;
            default: return Long.MAX_VALUE;
        }
    }

    private static final Map<String, String[]> SYSTEM_PACKAGE_ALIASES = buildSystemPackageAliases();
    private static Map<String, String[]> buildSystemPackageAliases() {
        Map<String, String[]> m = new LinkedHashMap<>();
        m.put("com.android.contacts", new String[]{"com.android.dialer", "com.huawei.contacts", "com.hihonor.contacts"});
        m.put("com.android.dialer", new String[]{"com.android.contacts"});
        m.put("com.android.phone", new String[]{"com.android.dialer"});
        m.put("com.android.camera", new String[]{"com.vivo.alphacamera"});
        m.put("com.vivo.alphacamera", new String[]{"com.android.camera"});
        m.put("com.vivo.browser", new String[]{"com.android.browser"});
        m.put("com.android.browser", new String[]{"com.vivo.browser"});
        m.put("com.vivo.gallery", new String[]{"com.android.gallery3d"});
        m.put("com.android.gallery3d", new String[]{"com.vivo.gallery"});
        m.put("com.android.bbkclock", new String[]{"com.android.deskclock"});
        m.put("com.android.deskclock", new String[]{"com.android.bbkclock", "com.huawei.deskclock", "com.hihonor.deskclock"});
        m.put("com.bbk.calendar", new String[]{"com.android.calendar"});
        m.put("com.android.calendar", new String[]{"com.bbk.calendar", "com.xiaomi.calendar", "com.huawei.calendar", "com.hihonor.calendar"});
        m.put("com.android.bbkcalculator", new String[]{"com.bbk.calculator", "com.vivo.calculator"});
        m.put("com.bbk.calculator", new String[]{"com.android.bbkcalculator", "com.vivo.calculator"});
        m.put("com.vivo.calculator", new String[]{"com.bbk.calculator", "com.android.bbkcalculator"});
        m.put("com.android.notes", new String[]{"com.vivo.notes"});
        m.put("com.vivo.notes", new String[]{"com.android.notes"});
        m.put("com.android.videoplayer", new String[]{"com.vivo.video"});
        m.put("com.vivo.video", new String[]{"com.android.VideoPlayer"});
        m.put("com.bbk.cloud", new String[]{"com.vivo.cloud"});
        m.put("com.vivo.cloud", new String[]{"com.bbk.cloud"});
        m.put("com.vivo.space", new String[]{"com.vivo.tips"});
        m.put("com.vivo.tips", new String[]{"com.vivo.space"});
        m.put("com.xiaomi.calendar", new String[]{"com.android.calendar"});
        m.put("com.miui.weather2", new String[]{"com.miui.weather"});
        m.put("com.miui.weather", new String[]{"com.miui.weather2"});
        m.put("com.xiaomi.market", new String[]{"com.miui.supermarket"});
        m.put("com.miui.supermarket", new String[]{"com.xiaomi.market"});
        m.put("com.miui.securitymanager", new String[]{"com.miui.securitycenter"});
        m.put("com.miui.securitycenter", new String[]{"com.miui.securitymanager"});
        m.put("com.miui.fm", new String[]{"com.miui.fmradio"});
        m.put("com.miui.fmradio", new String[]{"com.miui.fm"});
        m.put("com.miui.findmy", new String[]{"com.xiaomi.finddevice"});
        m.put("com.xiaomi.finddevice", new String[]{"com.miui.findmy"});
        m.put("com.miui.password", new String[]{"com.miui.passwords"});
        m.put("com.miui.passwords", new String[]{"com.miui.password"});
        m.put("com.miui.themestore", new String[]{"com.android.thememanager"});
        m.put("com.android.thememanager", new String[]{"com.miui.themestore"});
        m.put("com.miui.miservice", new String[]{"com.mi.misupport"});
        m.put("com.mi.misupport", new String[]{"com.miui.miservice"});
        m.put("com.huawei.contacts", new String[]{"com.android.contacts", "com.hihonor.contacts"});
        m.put("com.hihonor.contacts", new String[]{"com.android.contacts", "com.huawei.contacts"});
        m.put("com.huawei.himovie", new String[]{"com.huawei.himovie.overseas", "com.hihonor.hnvideoplayer", "com.hihonor.video"});
        m.put("com.huawei.himovie.overseas", new String[]{"com.huawei.himovie"});
        m.put("com.hihonor.hnvideoplayer", new String[]{"com.huawei.himovie", "com.hihonor.video"});
        m.put("com.hihonor.video", new String[]{"com.huawei.himovie", "com.hihonor.hnvideoplayer"});
        m.put("com.huawei.gamebox", new String[]{"com.huawei.gamecenter", "com.huawei.gamebox.global"});
        m.put("com.huawei.gamecenter", new String[]{"com.huawei.gamebox", "com.huawei.gamebox.global"});
        m.put("com.huawei.gamebox.global", new String[]{"com.huawei.gamebox", "com.huawei.gamecenter"});
        m.put("com.huawei.hwireader", new String[]{"com.huawei.hwread.dz"});
        m.put("com.huawei.hwread.dz", new String[]{"com.huawei.hwireader"});
        m.put("com.huawei.hwsearch", new String[]{"com.huawei.search"});
        m.put("com.huawei.search", new String[]{"com.huawei.hwsearch"});
        m.put("com.huawei.mirror", new String[]{"com.android.hwmirror"});
        m.put("com.android.hwmirror", new String[]{"com.huawei.mirror"});
        m.put("com.huawei.browser", new String[]{"com.honor.browser", "com.hihonor.android.browser"});
        m.put("com.honor.browser", new String[]{"com.huawei.browser", "com.hihonor.android.browser"});
        m.put("com.hihonor.android.browser", new String[]{"com.huawei.browser", "com.honor.browser"});
        m.put("com.huawei.music", new String[]{"com.hihonor.hnmusicplayer", "com.hihonor.music"});
        m.put("com.hihonor.hnmusicplayer", new String[]{"com.huawei.music", "com.hihonor.music"});
        m.put("com.hihonor.music", new String[]{"com.huawei.music", "com.hihonor.hnmusicplayer"});
        m.put("com.android.mms", new String[]{"com.hihonor.mms"});
        m.put("com.hihonor.mms", new String[]{"com.android.mms"});
        m.put("com.huawei.camera", new String[]{"com.hihonor.camera", "com.honor.camera"});
        m.put("com.hihonor.camera", new String[]{"com.huawei.camera", "com.honor.camera"});
        m.put("com.honor.camera", new String[]{"com.huawei.camera", "com.hihonor.camera"});
        m.put("com.huawei.calendar", new String[]{"com.android.calendar", "com.hihonor.calendar"});
        m.put("com.hihonor.calendar", new String[]{"com.android.calendar", "com.huawei.calendar"});
        m.put("com.huawei.deskclock", new String[]{"com.android.deskclock", "com.hihonor.deskclock"});
        m.put("com.hihonor.deskclock", new String[]{"com.android.deskclock", "com.huawei.deskclock"});
        m.put("com.huawei.calculator", new String[]{"com.hihonor.calculator"});
        m.put("com.hihonor.calculator", new String[]{"com.huawei.calculator"});
        m.put("com.huawei.photos", new String[]{"com.hihonor.photos"});
        m.put("com.hihonor.photos", new String[]{"com.huawei.photos"});
        m.put("com.huawei.hicloud", new String[]{"com.hihonor.hncloud"});
        m.put("com.hihonor.hncloud", new String[]{"com.huawei.hicloud"});
        m.put("com.huawei.kobackup", new String[]{"com.hihonor.KoBackup"});
        m.put("com.hihonor.kobackup", new String[]{"com.huawei.KoBackup"});
        m.put("com.huawei.tips", new String[]{"com.hihonor.tips"});
        m.put("com.hihonor.tips", new String[]{"com.huawei.tips"});
        m.put("com.heytap.themestore", new String[]{"com.nearme.themespace"});
        m.put("com.nearme.themespace", new String[]{"com.heytap.themestore"});
        m.put("com.heytap.market", new String[]{"com.oppo.market"});
        m.put("com.oppo.market", new String[]{"com.heytap.market"});
        m.put("com.coloros.weather2", new String[]{"com.coloros.weather", "com.oneplus.weather", "net.oneplus.weather"});
        m.put("com.coloros.weather", new String[]{"com.coloros.weather2", "com.oneplus.weather", "net.oneplus.weather"});
        m.put("com.oneplus.weather", new String[]{"com.coloros.weather2", "com.coloros.weather", "net.oneplus.weather"});
        m.put("net.oneplus.weather", new String[]{"com.coloros.weather2", "com.coloros.weather", "com.oneplus.weather"});
        m.put("com.heytap.yoli", new String[]{"com.coloros.video"});
        m.put("com.coloros.video", new String[]{"com.heytap.yoli"});
        m.put("com.coloros.soundrecorder", new String[]{"com.oneplus.soundrecorder"});
        m.put("com.oneplus.soundrecorder", new String[]{"com.coloros.soundrecorder"});
        m.put("com.oplus.games", new String[]{"com.coloros.gamespace", "com.oplus.gamespace", "com.oneplus.gamespace", "com.coloros.gamespaceui"});
        m.put("com.coloros.gamespace", new String[]{"com.oplus.games", "com.oplus.gamespace", "com.oneplus.gamespace", "com.coloros.gamespaceui"});
        m.put("com.oplus.gamespace", new String[]{"com.oplus.games", "com.coloros.gamespace", "com.oneplus.gamespace", "com.coloros.gamespaceui"});
        m.put("com.oneplus.gamespace", new String[]{"com.oplus.games", "com.coloros.gamespace", "com.oplus.gamespace", "com.coloros.gamespaceui"});
        m.put("com.coloros.gamespaceui", new String[]{"com.oplus.games", "com.coloros.gamespace", "com.oplus.gamespace", "com.oneplus.gamespace"});
        m.put("com.coloros.calendar", new String[]{"com.oplus.calendar", "com.oneplus.calendar"});
        m.put("com.oplus.calendar", new String[]{"com.coloros.calendar", "com.oneplus.calendar"});
        m.put("com.oneplus.calendar", new String[]{"com.coloros.calendar", "com.oplus.calendar"});
        m.put("com.coloros.alarmclock", new String[]{"com.oneplus.deskclock"});
        m.put("com.oneplus.deskclock", new String[]{"com.coloros.alarmclock"});
        return Collections.unmodifiableMap(m);
    }

    public static Set<String> expandInstalledPackages(Set<String> installed) {
        if (installed == null || installed.isEmpty()) return Collections.emptySet();
        Set<String> out = new LinkedHashSet<>(installed);
        for (String pkg : installed) {
            if (pkg == null) continue;
            String[] aliases = SYSTEM_PACKAGE_ALIASES.get(pkg.trim().toLowerCase(Locale.ROOT));
            if (aliases != null) {
                Collections.addAll(out, aliases);
            }
        }
        return out;
    }

    public static Set<String> expandInstalledPackagesLower(Set<String> installedLower) {
        if (installedLower == null || installedLower.isEmpty()) return Collections.emptySet();
        Set<String> out = new HashSet<>();
        for (String pkg : installedLower) {
            if (pkg == null) continue;
            String low = pkg.trim().toLowerCase(Locale.ROOT);
            if (low.isEmpty()) continue;
            out.add(low);
            String[] aliases = SYSTEM_PACKAGE_ALIASES.get(low);
            if (aliases != null) {
                for (String alias : aliases) {
                    out.add(alias.toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    public static Map<String, String[]> systemPackageAliases() {
        return SYSTEM_PACKAGE_ALIASES;
    }

    /**
     * Deduplicate multi-activity entries in device-only mode:
     * keeps exact package slots, exact visible launcher activity classes,
     * explicit vendor alias/fallback targets, and at most one shortest class
     * per distinct (installed_pkg, drawable_id).
     */
    public static java.util.LinkedHashMap<String, String> deduplicateDeviceEntries(
            ThemeArchive.Format format,
            Map<String, String> entries,
            Set<String> visibleComponents,
            Set<String> installedExpanded
    ) {
        Set<String> installedLower = new HashSet<>();
        if (installedExpanded != null) {
            for (String p : installedExpanded) {
                if (p != null && !p.isEmpty()) installedLower.add(p.toLowerCase(Locale.ROOT));
            }
        }
        Set<String> visibleKeys = new HashSet<>();
        if (visibleComponents != null) {
            for (String flat : visibleComponents) {
                if (flat == null || flat.isEmpty()) continue;
                String raw = (flat.startsWith("ComponentInfo{") && flat.endsWith("}"))
                        ? flat.substring(14, flat.length() - 1) : flat;
                int slash = raw.indexOf('/');
                if (slash > 0) {
                    String pkg = raw.substring(0, slash);
                    visibleKeys.add(pkg.toLowerCase(Locale.ROOT));
                    installedLower.add(pkg.toLowerCase(Locale.ROOT));
                    if (slash < raw.length() - 1) {
                        String cls = raw.substring(slash + 1);
                        String fullCls = cls.startsWith(".") ? pkg + cls : cls;
                        visibleKeys.add(fullCls.toLowerCase(Locale.ROOT));
                    }
                } else {
                    visibleKeys.add(raw.toLowerCase(Locale.ROOT));
                    installedLower.add(raw.toLowerCase(Locale.ROOT));
                }
            }
        }
        Set<String> explicitTargets = new HashSet<>();
        String[][] vendorAliases = aliases(format);
        if (vendorAliases != null) {
            for (String[] pair : vendorAliases) {
                if (pair.length >= 2 && pair[1] != null) explicitTargets.add(pair[1].toLowerCase(Locale.ROOT));
            }
        }
        SystemFallback[] vendorFallbacks = fallbacks(format);
        if (vendorFallbacks != null) {
            for (SystemFallback fb : vendorFallbacks) {
                if (fb.target != null) explicitTargets.add(fb.target.toLowerCase(Locale.ROOT));
            }
        }
        java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
        Set<String> coveredPairs = new HashSet<>();
        for (Map.Entry<String, String> e : entries.entrySet()) {
            String k = e.getKey();
            String v = e.getValue();
            String low = k.toLowerCase(Locale.ROOT);
            if (visibleKeys.contains(low) || installedLower.contains(low) || explicitTargets.contains(low)) {
                out.put(k, v);
                if (!installedLower.contains(low)) {
                    coveredPairs.add(ownerPkg(low, installedLower) + "\t" + v);
                }
            }
        }
        java.util.List<Map.Entry<String, String>> rest = new java.util.ArrayList<>();
        for (Map.Entry<String, String> e : entries.entrySet()) {
            if (!out.containsKey(e.getKey())) rest.add(e);
        }
        rest.sort((a, b) -> {
            int cmp = Integer.compare(a.getKey().length(), b.getKey().length());
            return cmp != 0 ? cmp : a.getKey().compareTo(b.getKey());
        });
        for (Map.Entry<String, String> e : rest) {
            String k = e.getKey();
            String v = e.getValue();
            String pairKey = ownerPkg(k.toLowerCase(Locale.ROOT), installedLower) + "\t" + v;
            if (coveredPairs.add(pairKey)) {
                out.put(k, v);
            }
        }
        return out;
    }

    private static final String[] SIZE_VARIANT_SUFFIXES = new String[]{
        "_b_s0_2x1", "_b_s0_1x2", "_b_s0_2x2",
        "_single_1x1", "_single_2x1", "_single_1x2", "_single_2x2", "_single",
        "_1x1_0", "_1x1_1", "_1x2_0", "_1x2_1",
        "_1x1", "_2x1", "_1x2", "_2x2"
    };

    private static String matchPackageBySegments(String cand, Set<String> installedLower) {
        if (installedLower.contains(cand)) return cand;
        String cur = cand;
        while (true) {
            int dot = cur.lastIndexOf('.');
            if (dot <= 0) break;
            cur = cur.substring(0, dot);
            if (installedLower.contains(cur)) return cur;
        }
        return null;
    }

    private static String ownerPkg(String keyLower, Set<String> installedLower) {
        String matched = matchPackageBySegments(keyLower, installedLower);
        if (matched != null) return matched;
        for (String suffix : SIZE_VARIANT_SUFFIXES) {
            if (keyLower.endsWith(suffix) && keyLower.length() > suffix.length()) {
                String stripped = keyLower.substring(0, keyLower.length() - suffix.length());
                matched = matchPackageBySegments(stripped, installedLower);
                if (matched != null) return matched;
            }
        }
        return keyLower;
    }

    private ThemeVendorRules() {}
}
