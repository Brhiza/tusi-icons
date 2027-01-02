package com.alice.tusi.catalog

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.xml.parsers.SAXParserFactory

data class InstalledIconPackInfo(
    val packageName: String,
    val label: String,
)

class LoadedExternalPack(
    val packageName: String,
    val label: String,
    val resources: Resources,
    val matchedNames: List<String>,
    val allNames: List<String>,
) {
    private val idCache = ConcurrentHashMap<String, Int>()

    fun resolveResourceId(name: String): Int {
        if (!ExternalIconPackLoader.isValidDrawableName(name)) return 0
        idCache[name]?.let { return it }
        val drawableId = resources.getIdentifier(name, "drawable", packageName)
        val resolved = if (drawableId != 0) drawableId else resources.getIdentifier(name, "mipmap", packageName)
        idCache[name] = resolved
        return resolved
    }
}

object ExternalIconPackLoader {
    private const val MAX_XML_ENTRIES = 150_000
    private const val MAX_XML_BYTES = 8 * 1024 * 1024
    private const val THUMB_CACHE_BYTES = 8 * 1024 * 1024
    private val DRAWABLE_NAME_RE = Regex("^[a-zA-Z0-9_]+$")

    val ICON_PACK_ACTIONS: List<String> = listOf(
        "org.adw.launcher.THEMES",
        "org.adw.ActivityStarter.THEMES",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.anddoes.launcher.THEME",
        "com.gau.go.launcherex.theme",
    )

    private val thumbCache: LruCache<String, Bitmap> by lazy {
        object : LruCache<String, Bitmap>(THUMB_CACHE_BYTES) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                value.allocationByteCount.coerceAtLeast(1)
        }
    }

    internal fun isValidDrawableName(name: String): Boolean = DRAWABLE_NAME_RE.matches(name)

    fun listInstalledPacks(context: Context): List<InstalledIconPackInfo> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val discovered = LinkedHashMap<String, InstalledIconPackInfo>()
        for (action in ICON_PACK_ACTIONS) {
            val intent = Intent(action)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg.isBlank() || pkg == selfPkg) continue
                if (discovered.containsKey(pkg)) continue
                val label = runCatching {
                    info.activityInfo.applicationInfo?.loadLabel(pm)?.toString()?.trim()
                }.getOrNull().orEmpty().ifEmpty { pkg }
                discovered[pkg] = InstalledIconPackInfo(packageName = pkg, label = label)
            }
        }
        return discovered.values.sortedWith(
            compareBy<InstalledIconPackInfo> { it.label.lowercase(Locale.ROOT) }
                .thenBy { it.packageName },
        )
    }

    internal fun normalizeFlatComponent(raw: String): Pair<String, String>? {
        val trimmed = raw.trim()
        val inner = if (trimmed.startsWith("ComponentInfo{") && trimmed.endsWith("}")) {
            trimmed.substring("ComponentInfo{".length, trimmed.length - 1).trim()
        } else {
            return null
        }
        val slash = inner.indexOf('/')
        if (slash <= 0 || slash >= inner.length - 1) return null
        if (inner.indexOf('/', slash + 1) >= 0) return null
        val pkg = inner.substring(0, slash).trim()
        val rawCls = inner.substring(slash + 1).trim()
        if (pkg.isEmpty() || rawCls.isEmpty()) return null
        if (pkg.any { it.isWhitespace() } || rawCls.any { it.isWhitespace() }) return null
        val fullCls = when {
            rawCls.startsWith(".") -> if (rawCls.length == 1) return null else pkg + rawCls
            else -> rawCls
        }
        return pkg to "$pkg/$fullCls"
    }

    internal fun parseAppFilterXml(
        xmlText: String,
        targetComponent: String,
        targetPackage: String,
        exactMatches: MutableSet<String>,
        pkgMatches: MutableSet<String>,
        allCollected: MutableSet<String>,
    ) {
        if (xmlText.isBlank()) return
        val normalizedTargetComp = targetComponent.trim()
        val normalizedTargetPkg = targetPackage.trim()
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching { factory.isXIncludeAware = false }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }

        var scanned = 0
        val handler = object : DefaultHandler() {
            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?,
            ) {
                if (++scanned > MAX_XML_ENTRIES) {
                    throw MaxEntriesReachedException()
                }
                if ((scanned and 1023) == 0 && Thread.currentThread().isInterrupted) {
                    throw InterruptedException("已取消读取图标包")
                }
                val tag = qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()
                if (tag != "item" || attributes == null) return
                val drawable = attributes.getValue("drawable")?.trim().orEmpty()
                if (!isValidDrawableName(drawable)) return
                allCollected.add(drawable)
                val compRaw = attributes.getValue("component")?.trim().orEmpty()
                if (compRaw.isNotEmpty()) {
                    val (pkg, flat) = normalizeFlatComponent(compRaw) ?: return
                    if (normalizedTargetComp.isNotEmpty() && flat == normalizedTargetComp) {
                        exactMatches.add(drawable)
                    } else if (normalizedTargetPkg.isNotEmpty() && pkg == normalizedTargetPkg) {
                        pkgMatches.add(drawable)
                    }
                }
            }
        }
        try {
            factory.newSAXParser().parse(InputSource(StringReader(xmlText)), handler)
        } catch (_: MaxEntriesReachedException) {
            // Stop cleanly once entry cap is reached.
        } catch (e: InterruptedException) {
            throw e
        } catch (_: Exception) {
            // Ignore malformed or DOCTYPE-rejected external XML safely.
        }
    }

    internal fun parseAppFilterXml(
        parser: XmlPullParser,
        targetComponent: String,
        targetPackage: String,
        exactMatches: MutableSet<String>,
        pkgMatches: MutableSet<String>,
        allCollected: MutableSet<String>,
    ) {
        val normalizedTargetComp = targetComponent.trim()
        val normalizedTargetPkg = targetPackage.trim()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) }
        var entries = 0
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && entries++ < MAX_XML_ENTRIES) {
            if ((entries and 1023) == 0 && Thread.currentThread().isInterrupted) {
                throw InterruptedException("已取消读取图标包")
            }
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val drawable = parser.getAttributeValue(null, "drawable")?.trim().orEmpty()
                if (isValidDrawableName(drawable)) {
                    allCollected.add(drawable)
                    val compRaw = parser.getAttributeValue(null, "component")?.trim().orEmpty()
                    if (compRaw.isNotEmpty()) {
                        normalizeFlatComponent(compRaw)?.let { (pkg, flat) ->
                            if (normalizedTargetComp.isNotEmpty() && flat == normalizedTargetComp) {
                                exactMatches.add(drawable)
                            } else if (normalizedTargetPkg.isNotEmpty() && pkg == normalizedTargetPkg) {
                                pkgMatches.add(drawable)
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
    }

    fun loadPackIcons(
        context: Context,
        pack: InstalledIconPackInfo,
        targetComponent: String,
        targetPackage: String,
    ): LoadedExternalPack {
        val resources = context.packageManager.getResourcesForApplication(pack.packageName)
        val exactMatches = LinkedHashSet<String>()
        val pkgMatches = LinkedHashSet<String>()
        val allCollected = LinkedHashSet<String>()

        for (index in arrayOf("appfilter", "drawable")) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消读取图标包")
            val xmlId = resources.getIdentifier(index, "xml", pack.packageName)
            if (xmlId != 0) {
                try {
                    resources.getXml(xmlId).use { parser ->
                        parseAppFilterXml(
                            parser = parser,
                            targetComponent = targetComponent,
                            targetPackage = targetPackage,
                            exactMatches = exactMatches,
                            pkgMatches = pkgMatches,
                            allCollected = allCollected,
                        )
                    }
                } catch (e: InterruptedException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            val assetText = readAssetTextBounded(resources, "$index.xml")
            if (assetText != null) {
                parseAppFilterXml(
                    xmlText = assetText,
                    targetComponent = targetComponent,
                    targetPackage = targetPackage,
                    exactMatches = exactMatches,
                    pkgMatches = pkgMatches,
                    allCollected = allCollected,
                )
            }
        }

        val iconArrayId = resources.getIdentifier("icon_pack", "array", pack.packageName)
        if (iconArrayId != 0) {
            try {
                for (name in resources.getStringArray(iconArrayId)) {
                    val trimmed = name.trim()
                    if (isValidDrawableName(trimmed)) allCollected.add(trimmed)
                }
            } catch (_: Resources.NotFoundException) {
            }
        }

        val loaded = LoadedExternalPack(
            packageName = pack.packageName,
            label = pack.label,
            resources = resources,
            matchedNames = emptyList(),
            allNames = emptyList(),
        )

        // Eagerly verify only candidate matches to avoid stalling on 10,000+ entry packs.
        val verifiedMatches = LinkedHashSet<String>()
        for (name in exactMatches) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消读取图标包")
            if (loaded.resolveResourceId(name) != 0) verifiedMatches.add(name)
        }
        for (name in pkgMatches) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消读取图标包")
            if (!verifiedMatches.contains(name) && loaded.resolveResourceId(name) != 0) {
                verifiedMatches.add(name)
            }
        }

        val mergedAll = LinkedHashSet<String>()
        mergedAll.addAll(verifiedMatches)
        for (name in allCollected) {
            if (name !in exactMatches && name !in pkgMatches) {
                mergedAll.add(name)
            }
        }

        return LoadedExternalPack(
            packageName = pack.packageName,
            label = pack.label,
            resources = resources,
            matchedNames = verifiedMatches.toList(),
            allNames = mergedAll.toList(),
        )
    }

    fun loadThumbBitmap(
        pack: LoadedExternalPack,
        drawableName: String,
        maxPx: Int = 128,
    ): Bitmap? {
        val edge = maxPx.coerceIn(32, 512)
        val cacheKey = "${pack.packageName}:$drawableName:$edge"
        thumbCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
            thumbCache.remove(cacheKey)
        }
        val resId = pack.resolveResourceId(drawableName)
        if (resId == 0) return null
        val drawable = runCatching { ResourcesCompat.getDrawable(pack.resources, resId, null) }.getOrNull()
            ?: return null
        val bmp = renderDrawableCentered(drawable, edge) ?: return null
        thumbCache.put(cacheKey, bmp)
        return bmp
    }

    fun renderDrawablePngBytes(
        pack: LoadedExternalPack,
        drawableName: String,
        outputSize: Int = 288,
    ): ByteArray? {
        val edge = outputSize.coerceIn(64, 1024)
        val resId = pack.resolveResourceId(drawableName)
        if (resId == 0) return null
        val drawable = runCatching { ResourcesCompat.getDrawable(pack.resources, resId, null) }.getOrNull()
            ?: return null
        val bmp = renderDrawableCentered(drawable, edge) ?: return null
        return try {
            val out = ByteArrayOutputStream()
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) null else out.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    private fun renderDrawableCentered(drawable: Drawable, edge: Int): Bitmap? {
        return runCatching {
            val bmp = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val iw = drawable.intrinsicWidth
            val ih = drawable.intrinsicHeight
            if (iw > 0 && ih > 0) {
                val scale = minOf(edge.toFloat() / iw.toFloat(), edge.toFloat() / ih.toFloat())
                val drawW = (iw * scale).toInt().coerceIn(1, edge)
                val drawH = (ih * scale).toInt().coerceIn(1, edge)
                val left = (edge - drawW) / 2
                val top = (edge - drawH) / 2
                drawable.setBounds(left, top, left + drawW, top + drawH)
            } else {
                drawable.setBounds(0, 0, edge, edge)
            }
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }

    private fun readAssetTextBounded(resources: Resources, assetName: String): String? {
        return runCatching {
            resources.assets.open(assetName).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_XML_BYTES) return null
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }
        }.getOrNull()
    }

    private class MaxEntriesReachedException : RuntimeException()
}
