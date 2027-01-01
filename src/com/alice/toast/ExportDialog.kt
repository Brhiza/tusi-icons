package com.alice.toast

import iconkit.ThemeArchive
import iconkit.ThemeArchive.Format

/** Export format metadata for SAF document creation. */
enum class ExportDialog(@JvmField val label: String, @JvmField val format: Format?) {
    APK("个性版 APK · 桌面图标包", null),
    COMPAT("vivo / iQOO · ITZ 兼容", Format.ITZ_COMPAT),
    XIAOMI("小米 / Redmi · MTZ", Format.MTZ),
    HUAWEI("华为 EMUI / 鸿蒙 · HWT", Format.HWT),
    HONOR("荣耀 MagicOS · HNT", Format.HNT),
    OPPO("ColorOS · THEME", Format.COLOR),
    PNG("透明 PNG · ZIP", Format.ZIP),
    VIVO("vivo / iQOO · ITZ", Format.ITZ),
    MAGISK("Magisk 模块 · ZIP", Format.MAGISK);

    fun formatNote(): String = when (this) {
        APK -> "支持「仅本机应用」精简打包（只导出已安装应用与自选图），构建完成后自动唤起系统安装；安装后在桌面选用「${Product.CUSTOM}」。"
        PNG -> "192 × 192 透明 PNG，按包名命名，适合自行导入或混搭。"
        MAGISK -> "适用于 Magisk / KernelSU / APatch，自动适配 MIUI / HyperOS、OriginOS。"
        HUAWEI -> "完整主题壳（兼容 Activity 级多图应用）。放入 Huawei/Themes/ 后在「主题 → 我的」应用或混搭只选「图标」。"
        HONOR -> "完整主题壳并自动控容 ≤96 MB。放入 Honor/Themes/（新版 MagicOS 可放 Download/Honor/Themes/）后在混搭中只选「图标」。"
        XIAOMI -> "完整主题壳。大陆稳定版需通过设计师账号或第三方工具导入后，在「混搭 → 图标」中应用。"
        OPPO -> "ColorOS 12+ 桌面可直接套用吐司 APK（无试用限制，优先推荐）。.theme 文件在部分版本有 5 分钟试用限制。"
        VIVO, COMPAT -> "完整主题壳（自动控容 ≤2000 图）。导出后可直接用「吐司图标助手」一键替换导入（也兼容 VFont / zTheme）。"
    }

    fun scopeHint(): String = when (this) {
        APK -> "「仅本机应用」只打包已安装应用与自选图，体积显著更小；构建完成后直接唤起系统安装。"
        PNG, MAGISK -> "「仅本机应用」只打包已安装应用，体积更小；导出期间请保持应用打开。"
        else -> "推荐「仅本机应用」，体积更小、导入成功率更高；第三方主题可能触发系统校验，请自行查阅对应机型导入教程。"
    }

    fun mimeType(): String = when (this) {
        APK -> "application/vnd.android.package-archive"
        PNG, MAGISK -> "application/zip"
        else -> "application/octet-stream"
    }

    fun suggestedFileName(): String =
        if (this == APK) Product.PREFIX + "-custom.apk" else ThemeArchive.suggestedFileName(Product.PREFIX, format)
}

internal fun ExportDialog.shortTitle(vivoCompat192: Boolean): String = when (this) {
    ExportDialog.APK -> "个性版 APK"
    ExportDialog.VIVO, ExportDialog.COMPAT -> if (vivoCompat192) "vivo ITZ (192)" else "vivo ITZ"
    ExportDialog.HUAWEI -> "华为 HWT"
    ExportDialog.HONOR -> "荣耀 HNT"
    ExportDialog.XIAOMI -> "小米 MTZ"
    ExportDialog.OPPO -> "ColorOS 主题"
    ExportDialog.MAGISK -> "Magisk 模块"
    ExportDialog.PNG -> "透明 PNG 包"
}
