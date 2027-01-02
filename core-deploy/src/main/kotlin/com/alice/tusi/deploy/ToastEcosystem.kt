package com.alice.tusi.deploy

/**
 * Single source of truth for all Toast ecosystem app and icon-pack package names.
 */
object ToastEcosystem {
    const val ONLINE_APP_PACKAGE = "com.alice.tusi"
    const val ONLINE_CUSTOM_PACKAGE = "com.alice.tusi.custom"
    const val ASSISTANT_PACKAGE = "com.alice.toast.assistant"

    val PACK_STYLES: List<String> = listOf(
        "toast",
        "sugar",
        "voxel",
        "light",
        "fangwu",
        "glass",
        "liuli",
        "ios6",
        "kcute",
        "dotmatrix",
        "sketch",
        "sticker",
        "blackgold",
        "braun",
        "clear",
        "clearvoxel",
        "crossstitch",
        "doodle",
        "irasutoya",
        "layer",
        "line",
        "mac84",
        "minimal",
        "nook",
        "origami",
        "perler",
        "plush",
        "push",
        "spatial",
        "stainedglass",
        "win95",
    )

    val PACK_PACKAGES: List<String> = PACK_STYLES.map { style ->
        if (style == "toast") "com.alice.toast" else "com.alice.toast.$style"
    }

    val KNOWN_PACK_AND_CUSTOM_PACKAGES: List<String> =
        PACK_PACKAGES.flatMap { listOf(it, "$it.custom") } + ONLINE_CUSTOM_PACKAGE
}
