package com.alice.toast

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

/** Pure data loaders for installed third-party icon packs and app launcher icons. */
class IconSources private constructor() {
    companion object {
        @JvmStatic
        fun installedPacks(context: Context): Map<String, String> {
            val pm = context.packageManager
            val packs = LinkedHashMap<String, String>()
            val self = context.packageName
            for (action in arrayOf(
                "org.adw.ActivityStarter.THEMES", "com.novalauncher.THEME",
                "com.teslacoilsw.launcher.THEME", "com.anddoes.launcher.THEME",
                "com.gau.go.launcherex.theme",
            )) {
                for (info in pm.queryIntentActivities(Intent(action), 0)) {
                    val pkg = info.activityInfo.packageName
                    if (pkg != self && pkg != self + ".custom") {
                        packs[pkg] = info.activityInfo.applicationInfo.loadLabel(pm).toString()
                    }
                }
            }
            return packs
        }

        @JvmStatic
        @Throws(PackageManager.NameNotFoundException::class)
        fun readAppIcon(context: Context, target: String?): Bitmap? {
            val component = ComponentName.unflattenFromString(target!!) ?: return null
            return LocalIcons.render(context.packageManager.getActivityIcon(component), 384)
        }
    }

    class PackIcons @Throws(Exception::class) constructor(context: Context, @JvmField val pkg: String, target: String?) {
        @JvmField
        val resources: Resources = context.packageManager.getResourcesForApplication(pkg)

        @JvmField
        val names: MutableSet<String> = LinkedHashSet()

        private val resolvedIds = LinkedHashMap<String?, Int>()

        init {
            val collected = LinkedHashSet<String>()
            for (index in arrayOf("appfilter", "drawable")) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消读取图标包")
                val id = resources.getIdentifier(index, "xml", pkg)
                if (id != 0) {
                    try {
                        resources.getXml(id).use { parser -> read(parser, target, collected) }
                    } catch (_: Exception) {
                    }
                }
                ContextAssets.read(resources, index) { parser -> read(parser, target, collected) }
            }
            val icons = resources.getIdentifier("icon_pack", "array", pkg)
            if (icons != 0) {
                try {
                    for (name in resources.getStringArray(icons)) add(collected, name)
                } catch (_: Resources.NotFoundException) {
                }
            }
            names.addAll(collected)
            val iterator = names.iterator()
            while (iterator.hasNext()) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消读取图标包")
                val name = iterator.next()
                val resId = lookupResource(name)
                if (resId == 0) iterator.remove()
                else resolvedIds[name] = resId
            }
        }

        @Throws(Exception::class)
        private fun read(parser: XmlPullParser, target: String?, collected: MutableSet<String>) {
            var entries = 0
            while (parser.next() != XmlPullParser.END_DOCUMENT && entries++ < 150000) {
                if ((entries and 1023) == 0 && Thread.currentThread().isInterrupted) {
                    throw InterruptedException("已取消读取图标包")
                }
                if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
                val name = parser.getAttributeValue(null, "drawable")
                val component = parser.getAttributeValue(null, "component")
                if (target != null && component != null && component.startsWith("ComponentInfo{") && component.endsWith("}")) {
                    val c = ComponentName.unflattenFromString(component.substring(14, component.length - 1))
                    if (c != null && c.flattenToString() == target) add(names, name)
                }
                add(collected, name)
            }
        }

        private fun add(dest: MutableSet<String>, name: String?) {
            if (name != null && NAME_PATTERN.matches(name)) dest.add(name)
        }

        private fun lookupResource(name: String?): Int {
            val id = resources.getIdentifier(name, "drawable", pkg)
            return if (id != 0) id else resources.getIdentifier(name, "mipmap", pkg)
        }

        private fun resource(name: String?): Int {
            val cached = resolvedIds[name]
            if (cached != null) return cached
            val id = lookupResource(name)
            if (id != 0) resolvedIds[name] = id
            return id
        }

        fun bitmap(name: String?, size: Int): Bitmap? {
            val resId = resource(name)
            if (resId == 0) return null
            return LocalIcons.render(resources.getDrawable(resId, null), size)
        }

        companion object {
            private val NAME_PATTERN = Regex("[a-zA-Z0-9_]+")
        }
    }

    private class ContextAssets {
        fun interface Reader {
            @Throws(Exception::class)
            fun read(parser: XmlPullParser)
        }

        companion object {
            @JvmStatic
            fun read(resources: Resources, index: String, reader: Reader) {
                try {
                    resources.assets.open("$index.xml").use { input ->
                        val parser = Xml.newPullParser()
                        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
                        parser.setInput(input, null)
                        reader.read(parser)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }
}
