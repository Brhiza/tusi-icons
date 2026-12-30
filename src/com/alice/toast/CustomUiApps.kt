package com.alice.toast

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import iconkit.PackMapping
import java.text.Collator
import java.util.Locale

/** Each launcher entry is independent, including aliases such as Contacts and Dialer. */
class CustomUiApps private constructor(
    @JvmField val entries: MutableList<Entry>,
    @JvmField val stale: MutableSet<String>,
) {
    class Entry(
        @JvmField val label: String,
        @JvmField val id: String,
        @JvmField val toast: String?,
        @JvmField val original: String?,
        @JvmField val auto: Boolean,
        @JvmField val originalAuto: Boolean,
        @JvmField val seriesId: String?,
        @JvmField val seriesName: String?,
        @JvmField val seriesTarget: String?,
        @JvmField val regionBadge: String?,
    ) {
        constructor(label: String, id: String, toast: String?, original: String?, auto: Boolean, originalAuto: Boolean) :
            this(label, id, toast, original, auto, originalAuto, null, null, null, null)

        constructor(
            label: String,
            id: String,
            toast: String?,
            original: String?,
            auto: Boolean,
            originalAuto: Boolean,
            seriesId: String?,
            seriesName: String?,
            seriesTarget: String?,
        ) : this(label, id, toast, original, auto, originalAuto, seriesId, seriesName, seriesTarget, null)

        @JvmField val keywords = "$label $id".lowercase(Locale.ROOT)

        fun byPackage(prefer: Boolean): Boolean = if (prefer && original != null) originalAuto else auto

        fun needsAdaptation(saved: Boolean, prefer: Boolean): Boolean =
            !saved && toast == null && !(prefer && original != null)

        fun isSeriesHit(enabledSeries: Set<String>?): Boolean =
            seriesId != null && seriesTarget != null && enabledSeries?.contains(seriesId) == true

        fun isRegionHit(enabledSeries: Set<String>?): Boolean =
            regionBadge != null && toast != null && enabledSeries?.contains(RegionSeries.SERIES_ID) == true

        fun isSeriesReplaced(enabledSeries: Set<String>?): Boolean =
            isSeriesHit(enabledSeries) || isRegionHit(enabledSeries)

        fun effectiveSeriesLabel(enabledSeries: Set<String>?): String {
            val seriesHit = isSeriesHit(enabledSeries)
            val regionHit = isRegionHit(enabledSeries)
            if (seriesHit && regionHit) return "$seriesName · 地区"
            if (regionHit) return RegionSeries.SERIES_NAME
            return seriesName.orEmpty()
        }

        fun key(prefer: Boolean): String? = when {
            prefer && original != null -> "s/$original"
            toast != null -> "t/$toast"
            else -> null
        }

        fun key(prefer: Boolean, enabledSeries: Set<String>?): String? {
            val seriesHit = isSeriesHit(enabledSeries)
            if (isRegionHit(enabledSeries)) {
                val baseTarget = if (seriesHit) seriesTarget else toast
                val synthetic = RegionSeries.syntheticId(baseTarget, regionBadge)
                if (synthetic != null) return "r/$synthetic"
            }
            return if (seriesHit) "r/$seriesTarget" else key(prefer)
        }
    }

    class ActivityEntry(
        @JvmField val id: String,
        @JvmField val className: String,
        @JvmField val shortName: String,
        @JvmField val label: String,
        @JvmField val exported: Boolean,
        @JvmField val enabled: Boolean,
        @JvmField val inLauncher: Boolean,
    )

    class PackageEntry(
        @JvmField val packageName: String,
        @JvmField val label: String,
        @JvmField val version: String,
        @JvmField val isSystem: Boolean,
        @JvmField val hasLauncherEntry: Boolean,
        @JvmField @Volatile var activities: List<ActivityEntry>?,
        @JvmField val keywords: String,
    )

    @Throws(Exception::class)
    constructor(app: Context, selected: Set<String>) : this(ArrayList(), HashSet()) {
        val names = launchers(app, true)
        supplementChoices(app, names, selected)
        val snapshot = PackAssetsRepository.load(app)
        snapshot.populateLabels(names)
        for (row in snapshot.launcherLabelRows) {
            if (row.size == 2) names.addAlternateRow(row)
        }
        val rules = PackMapping(snapshot.rawAppFilter, emptyMap(), emptyMap(), names.entries.keys, names)
        // Distinct base drawings (e.g. phone and dialer) can share one original.
        // Use the same resolution as the exporter for otherwise ambiguous entries.
        val preferred = if (Product.SMARTISAN) {
            PackMapping(snapshot.rawAppFilter, snapshot.originalRefs, emptyMap(), names.entries.keys, names)
        } else {
            null
        }
        for ((id, label) in names.entries) {
            val key = rules.drawableFor(id)
            val resolved = preferred?.drawableFor(id)
            val original = resolved?.takeIf { it.startsWith("s_") }
            val baseId = key?.let { snapshot.aliasToBase.getOrDefault(it, it) }
            val series = baseId?.let { snapshot.seriesIcons.entryFor(it) }
            val region = snapshot.regionSeries.entryForComponent(id)
            val badge = if (region != null && baseId != null && region.iconId == baseId) region.badge else null
            entries.add(
                Entry(
                    label, id, key, original, id in rules.autoMatched(),
                    preferred != null && id in preferred.autoMatched(),
                    series?.seriesId, series?.seriesName, series?.targetId, badge,
                ),
            )
        }
        // Keep stale choices removable even after the target app is uninstalled.
        for (id in selected) {
            if (id in names.entries) continue
            stale.add(id)
            entries.add(Entry("未找到入口", id, null, null, false, false))
        }
        val collator = Collator.getInstance(Locale.CHINA)
        entries.sortWith { a, b -> collator.compare(a.label, b.label) }
    }

    fun withoutStale(id: String?): CustomUiApps {
        if (id == null || id !in stale) return this
        val nextEntries = ArrayList<Entry>(entries.size)
        for (entry in entries) {
            if (entry.id != id) nextEntries.add(entry)
        }
        val nextStale = HashSet(stale)
        nextStale.remove(id)
        return CustomUiApps(nextEntries, nextStale)
    }

    companion object {
        @JvmStatic
        fun launchers(app: Context, visibleOnly: Boolean): PackMapping.Labels {
            val labels = PackMapping.Labels()
            if (!visibleOnly) labels.visible = HashSet()
            val pm = app.packageManager
            val intents = arrayOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                Intent("vivo.intent.component.LAUNCHER"),
            )
            val flags = if (visibleOnly) 0 else PackageManager.MATCH_DISABLED_COMPONENTS
            val customPkg = app.packageName + ".custom"
            // Query standard launcher entries plus OEM custom-desktop system components (e.g. vivo 变形器).
            for (query in intents) {
                for (info in pm.queryIntentActivities(query, flags)) {
                    val activity = info.activityInfo ?: continue
                    val appInfo = activity.applicationInfo
                    val isSystem = appInfo != null &&
                        (appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                    if (!activity.exported && !isSystem) continue
                    val pkg = activity.packageName
                    val component = ComponentName(pkg, activity.name)
                    val id = component.flattenToString()
                    val isVisible = if (!visibleOnly) {
                        try {
                            val compState = pm.getComponentEnabledSetting(component)
                            val compEnabled = compState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                                (compState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && activity.enabled)
                            compEnabled && appInfo != null && appInfo.enabled && pkg != customPkg
                        } catch (_: RuntimeException) {
                            activity.enabled && pkg != customPkg
                        }
                    } else {
                        if (pkg == customPkg) continue
                        true
                    }
                    if (isVisible) labels.visible?.add(id)
                    if (id in labels.entries) continue
                    labels.entries[id] = pkg
                    try {
                        val appLabel = labels.apps[pkg] ?: trimmedLabel(appInfo?.loadLabel(pm)).also {
                            labels.apps[pkg] = it
                        }
                        val label = trimmedLabel(info.loadLabel(pm))
                        val resolved = if (label.isEmpty() || label == pkg || label == activity.name) appLabel else label
                        if (resolved.isNotEmpty()) labels.entries[id] = resolved
                    } catch (_: RuntimeException) {
                        // Unavailable resources must not block exact component matching.
                    }
                }
            }
            try {
                val launcherApps = app.getSystemService(LauncherApps::class.java)
                if (launcherApps != null) {
                    for (activity in launcherApps.getActivityList(null, Process.myUserHandle())) {
                        val component = activity.componentName
                        val pkg = component.packageName
                        if (pkg == customPkg) continue
                        val id = component.flattenToString()
                        labels.visible?.add(id)
                        if (id in labels.entries) continue
                        val resolved = trimmedLabel(activity.label)
                        labels.entries[id] = resolved.ifEmpty { pkg }
                        if (pkg !in labels.apps) {
                            labels.apps[pkg] = activity.applicationInfo.loadLabel(pm)?.toString().orEmpty()
                        }
                    }
                }
            } catch (_: RuntimeException) {
                // LauncherApps may be unavailable on restricted profiles or older OEM builds.
            }
            return labels
        }

        @JvmStatic
        fun supplementChoices(app: Context, labels: PackMapping.Labels, selected: Set<String?>?) {
            if (selected.isNullOrEmpty()) return
            val pm = app.packageManager
            for (id in selected) {
                if (id.isNullOrEmpty() || id in labels.entries) continue
                val component = ComponentName.unflattenFromString(id) ?: continue
                val pkg = component.packageName
                val appInfo = try {
                    pm.getApplicationInfo(pkg, 0)
                } catch (_: PackageManager.NameNotFoundException) {
                    continue
                } catch (_: RuntimeException) {
                    continue
                }
                val appLabel = try {
                    trimmedLabel(appInfo.loadLabel(pm)).ifEmpty { pkg }
                } catch (_: RuntimeException) {
                    pkg
                }
                val resolvedLabel = try {
                    val activity = pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
                    val label = trimmedLabel(activity.loadLabel(pm))
                    if (label.isNotEmpty() && label != pkg && label != activity.name) label else appLabel
                } catch (_: PackageManager.NameNotFoundException) {
                    appLabel
                } catch (_: RuntimeException) {
                    appLabel
                }
                labels.entries[id] = resolvedLabel
                if (pkg !in labels.apps) labels.apps[pkg] = appLabel
                labels.visible?.add(id)
            }
        }

        @Suppress("DEPRECATION")
        private fun versionLabel(info: PackageInfo): String {
            val name = info.versionName
            if (!name.isNullOrEmpty()) return name
            return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toString() else info.versionCode.toString()
        }

        @JvmStatic
        fun listInstalledPackages(app: Context, launcherIds: Set<String>?): List<PackageEntry> {
            val pm = app.packageManager
            val customPkg = app.packageName + ".custom"
            val launcherPkgs = HashSet<String>()
            if (launcherIds != null) {
                for (id in launcherIds) {
                    val slash = id.indexOf('/')
                    if (slash > 0) launcherPkgs.add(id.substring(0, slash))
                }
            }
            // Query lightweight package headers only to avoid Binder 1 MiB TransactionTooLargeException.
            val installed = pm.getInstalledPackages(0)
            val packages = ArrayList<PackageEntry>(installed.size)
            for (info in installed) {
                val pkg = info.packageName ?: continue
                if (pkg == customPkg) continue
                val appInfo = info.applicationInfo
                val isSystem = appInfo != null &&
                    (appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                val appLabel = try {
                    trimmedLabel(appInfo?.loadLabel(pm)).ifEmpty { pkg }
                } catch (_: RuntimeException) {
                    pkg
                }
                packages.add(
                    PackageEntry(
                        pkg, appLabel, versionLabel(info), isSystem,
                        pkg in launcherPkgs, null, "$appLabel $pkg".lowercase(Locale.ROOT),
                    ),
                )
            }
            val collator = Collator.getInstance(Locale.CHINA)
            packages.sortWith { a, b -> collator.compare(a.label, b.label) }
            return packages
        }

        @JvmStatic
        fun loadPackageActivities(app: Context, pkg: String?, appLabel: String?, launcherIds: Set<String>?): List<ActivityEntry> {
            if (pkg.isNullOrEmpty()) return emptyList()
            val pm = app.packageManager
            val info = try {
                pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS)
            } catch (_: PackageManager.NameNotFoundException) {
                return emptyList()
            } catch (_: RuntimeException) {
                return emptyList()
            }
            val activities = info.activities ?: return emptyList()
            if (activities.isEmpty()) return emptyList()
            val entries = ArrayList<ActivityEntry>(activities.size)
            val seen = HashSet<String>()
            val fallbackLabel = if (appLabel.isNullOrEmpty()) pkg else appLabel
            for (activity in activities) {
                val name = activity?.name ?: continue
                val id = ComponentName(pkg, name).flattenToString()
                if (!seen.add(id)) continue
                val shortName = if (name.startsWith("$pkg.")) name.substring(pkg.length) else {
                    val dot = name.lastIndexOf('.')
                    if (dot >= 0) name.substring(dot) else name
                }
                val label = try {
                    val resolved = trimmedLabel(activity.loadLabel(pm))
                    if (resolved.isNotEmpty() && resolved != pkg && resolved != name) resolved else fallbackLabel
                } catch (_: RuntimeException) {
                    fallbackLabel
                }
                entries.add(ActivityEntry(id, name, shortName, label, activity.exported, activity.enabled, launcherIds?.contains(id) == true))
            }
            entries.sortWith(
                compareByDescending<ActivityEntry> { it.inLauncher }
                    .thenByDescending { it.exported && it.enabled }
                    .thenByDescending { it.enabled }
                    .thenBy { it.className },
            )
            return entries
        }

        @JvmStatic
        fun adHocEntry(app: Context, componentId: String, fallbackLabel: String?): Entry {
            var label = trimmedLabel(fallbackLabel)
            val component = ComponentName.unflattenFromString(componentId)
            if (label.isEmpty() && component != null) {
                val pm = app.packageManager
                try {
                    val activity = pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
                    label = trimmedLabel(activity.loadLabel(pm))
                } catch (_: PackageManager.NameNotFoundException) {
                } catch (_: RuntimeException) {
                }
                if (label.isEmpty()) {
                    try {
                        val info = pm.getApplicationInfo(component.packageName, 0)
                        label = trimmedLabel(info.loadLabel(pm))
                    } catch (_: PackageManager.NameNotFoundException) {
                    } catch (_: RuntimeException) {
                    }
                }
            }
            if (label.isEmpty()) label = component?.packageName ?: componentId
            return Entry(label, componentId, null, null, false, false)
        }

        @JvmStatic
        fun loadPackageDrawable(context: Context, packageName: String?): Drawable? {
            if (packageName.isNullOrEmpty()) return null
            return try {
                context.packageManager.getApplicationIcon(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }

        private fun trimmedLabel(label: CharSequence?): String = label?.toString()?.trim { it <= ' ' }.orEmpty()
    }
}
