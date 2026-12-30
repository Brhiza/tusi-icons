package com.alice.toast

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Drawable
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Local persistent queue for dissatisfied Toast icons pending redraw feedback via email. */
class RedrawStore(context: Context) {
    class Item(
        iconId: String?,
        iconName: String?,
        reasons: List<String>,
        note: String?,
        component: String?,
        appLabel: String?,
        @JvmField val createdAt: Long,
    ) {
        @JvmField val iconId = iconId.orEmpty().trim { it <= ' ' }
        @JvmField val iconName = iconName.orEmpty().trim { it <= ' ' }
        @JvmField val reasons: MutableList<String> = ArrayList(reasons)
        @JvmField val note = note.orEmpty().trim { it <= ' ' }
        @JvmField val component = component.orEmpty().trim { it <= ' ' }
        @JvmField val appLabel = appLabel.orEmpty().trim { it <= ' ' }

        fun key(): String = "$iconId|$component"

        fun summaryText(): String {
            val summary = StringBuilder()
            if (reasons.isNotEmpty()) summary.append(java.lang.String.join("、", reasons))
            if (note.isNotEmpty()) {
                if (summary.isNotEmpty()) summary.append(" · ")
                summary.append(note)
            }
            return if (summary.isEmpty()) "建议重绘" else summary.toString()
        }

        @Throws(JSONException::class)
        fun toJson(): JSONObject {
            val reasonArray = JSONArray()
            for (reason in reasons) reasonArray.put(reason)
            return JSONObject()
                .put("iconId", iconId)
                .put("iconName", iconName)
                .put("reasons", reasonArray)
                .put("note", note)
                .put("component", component)
                .put("appLabel", appLabel)
                .put("createdAt", createdAt)
        }

        companion object {
            @JvmStatic
            fun fromJson(json: JSONObject): Item? {
                val id = json.optString("iconId", "")
                if (id.isEmpty()) return null
                val reasons = ArrayList<String>()
                val array = json.optJSONArray("reasons")
                if (array != null) {
                    for (i in 0 until array.length()) {
                        val reason = array.optString(i, "").trim { it <= ' ' }
                        if (reason.isNotEmpty()) reasons.add(reason)
                    }
                }
                return Item(
                    id, json.optString("iconName", id), reasons, json.optString("note", ""),
                    json.optString("component", ""), json.optString("appLabel", ""), json.optLong("createdAt", 0),
                )
            }
        }
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val lock = Any()
    private val items = LinkedHashMap<String, Item>()

    init {
        load()
    }

    private fun load() {
        synchronized(lock) {
            items.clear()
            val raw = prefs.getString(KEY_ITEMS, "[]")
            try {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val json = array.optJSONObject(i) ?: continue
                    val item = Item.fromJson(json) ?: continue
                    items[item.key()] = item
                }
            } catch (_: JSONException) {
                if (!raw.isNullOrEmpty()) prefs.edit().putString(KEY_ITEMS_BACKUP, raw).apply()
                items.clear()
            }
        }
    }

    private fun persistLocked() {
        val array = JSONArray()
        for (item in items.values) {
            try {
                array.put(item.toJson())
            } catch (_: JSONException) {
            }
        }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
    }

    fun list(): List<Item> {
        synchronized(lock) {
            return ArrayList(items.values)
        }
    }

    fun find(iconId: String?, component: String?): Item? {
        val comp = component.orEmpty().trim { it <= ' ' }
        synchronized(lock) {
            return items["$iconId|$comp"]
        }
    }

    fun put(item: Item?) {
        if (item == null || item.iconId.isEmpty()) return
        synchronized(lock) {
            val key = item.key()
            if (!items.containsKey(key) && items.size >= MAX_ITEMS) {
                val first = items.keys.iterator().next()
                items.remove(first)
            }
            items[key] = item
            persistLocked()
        }
    }

    fun remove(key: String?) {
        synchronized(lock) {
            if (items.remove(key) != null) persistLocked()
        }
    }

    fun removeAll(keys: Collection<String>?) {
        if (keys.isNullOrEmpty()) return
        synchronized(lock) {
            var changed = false
            for (key in keys) {
                if (items.remove(key) != null) changed = true
            }
            if (changed) persistLocked()
        }
    }

    companion object {
        @JvmField
        val REASONS = arrayOf(
            "和原标不像", "画得粗糙/模糊", "风格不统一",
            "有文字/角标残留", "原版换新标了", "构图不好看",
        )

        private const val PREFS = "redraw_feedback"
        private const val KEY_ITEMS = "items"
        private const val KEY_ITEMS_BACKUP = "items_corrupt_backup"
        private const val MAX_ITEMS = 200

        @JvmStatic
        fun loadLauncherDrawable(context: Context, component: String?): Drawable? {
            val cn = ComponentName.unflattenFromString(component!!) ?: return null
            return try {
                context.packageManager.getActivityIcon(cn)
            } catch (_: Exception) {
                try {
                    context.packageManager.getApplicationIcon(cn.packageName)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}
