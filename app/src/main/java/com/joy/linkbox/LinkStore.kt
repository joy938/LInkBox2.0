package com.joy.linkbox

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class LinkItem(
    val id: String,
    val title: String,
    val url: String,
    val tag: String,
    val note: String,
    val pinned: Boolean,
    val archived: Boolean,
    val vault: Boolean,
    val createdAt: String,
    val createdMs: Long
)

object LinkStore {
    private const val PREF = "linkbox_prefs"
    private const val KEY_LINKS = "links_json"
    private const val KEY_LOCK_ON = "lock_on"
    private const val KEY_BIO_ON = "bio_on"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_FOLDERS = "custom_folders_json"
    private const val KEY_SORT_MODE = "sort_mode"
    private const val KEY_DISMISSED_CLIP = "dismissed_clip_url"

    val DEFAULT_TAGS = listOf("পড়ব", "টিউটোরিয়াল", "জরুরি", "টুলস", "শপিং")

    private val CUSTOM_COLORS = listOf(
        "#0EA5E9", "#8B5CF6", "#EC4899", "#14B8A6", "#F97316", "#6366F1", "#84CC16", "#E11D48"
    )

    private val TRACKING_PARAMS = setOf(
        "fbclid", "gclid", "si", "igshid", "mc_cid", "mc_eid",
        "ref", "ref_src", "utm_source", "utm_medium", "utm_campaign",
        "utm_term", "utm_content", "feature", "pp", "_ga"
    )

    private val SHORT_DOMAINS = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "rb.gy", "is.gd",
        "cutt.ly", "shorturl.at", "ow.ly", "buff.ly", "rebrand.ly",
        "tiny.cc", "lnkd.in", "s.id", "short.gy", "bl.ink", "v.gd"
    )

    const val SORT_NEWEST = 0
    const val SORT_OLDEST = 1
    const val SORT_ALPHA = 2

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun tagColor(tag: String): String {
        return when (tag) {
            "পড়ব" -> "#38BDF8"
            "টিউটোরিয়াল" -> "#A78BFA"
            "জরুরি" -> "#F43F5E"
            "টুলস" -> "#2DD4BF"
            "শপিং" -> "#F59E0B"
            "ভল্ট" -> "#EAB308"
            else -> {
                val idx = kotlin.math.abs(tag.hashCode()) % CUSTOM_COLORS.size
                CUSTOM_COLORS[idx]
            }
        }
    }

    fun getSortMode(ctx: Context): Int = prefs(ctx).getInt(KEY_SORT_MODE, SORT_NEWEST)

    fun setSortMode(ctx: Context, mode: Int) {
        prefs(ctx).edit().putInt(KEY_SORT_MODE, mode).apply()
    }

    fun getDismissedClip(ctx: Context): String = prefs(ctx).getString(KEY_DISMISSED_CLIP, "") ?: ""

    fun setDismissedClip(ctx: Context, url: String) {
        prefs(ctx).edit().putString(KEY_DISMISSED_CLIP, url).apply()
    }

    fun cleanUrl(raw: String): String {
        val trimmed = extractFirstUrl(raw).trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) {
            "https://$trimmed"
        } else trimmed

        return try {
            val uri = Uri.parse(withScheme)
            if (uri.isOpaque || uri.queryParameterNames.isEmpty()) {
                withScheme
            } else {
                val builder = uri.buildUpon().clearQuery()
                for (name in uri.queryParameterNames) {
                    if (!TRACKING_PARAMS.contains(name.lowercase(Locale.US))) {
                        for (v in uri.getQueryParameters(name)) {
                            builder.appendQueryParameter(name, v)
                        }
                    }
                }
                builder.build().toString()
            }
        } catch (_: Exception) {
            withScheme
        }
    }

    fun normalizeForCompare(url: String): String {
        val c = cleanUrl(url)
        return try {
            val u = Uri.parse(c)
            val host = (u.host ?: "").lowercase(Locale.US).removePrefix("www.")
            val path = (u.path ?: "").trimEnd('/')
            val q = u.encodedQuery ?: ""
            if (q.isNotEmpty()) "$host$path?$q" else "$host$path"
        } catch (_: Exception) {
            c.lowercase(Locale.US).trimEnd('/')
        }
    }

    fun extractFirstUrl(text: String): String {
        val tokens = text.split(Regex("\\s+"))
        for (t in tokens) {
            if (t.startsWith("http://", true) || t.startsWith("https://", true)) {
                return t.trimEnd('.', ',', ')', ']', '"', '\'')
            }
        }
        val trimmed = text.trim()
        if (trimmed.contains('.') && !trimmed.contains(' ') && trimmed.length >= 4) {
            return trimmed.trimEnd('.', ',', ')', ']', '"', '\'')
        }
        return ""
    }

    fun isYouTubeUrl(url: String): Boolean {
        val host = extractHost(url)
        return host == "youtube.com" || host == "m.youtube.com" || host == "youtu.be" || host.endsWith(".youtube.com")
    }

    fun parseTimestampSeconds(input: String): Int {
        val raw = input.trim().lowercase(Locale.US).removeSuffix("s")
        if (raw.isEmpty()) return 0
        return try {
            if (raw.contains(":")) {
                val parts = raw.split(":").map { it.trim().toInt() }
                when (parts.size) {
                    2 -> parts[0] * 60 + parts[1]
                    3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                    else -> 0
                }
            } else {
                raw.toInt()
            }
        } catch (_: Exception) {
            0
        }
    }

    fun applyYouTubeTimestamp(url: String, timestampInput: String): String {
        val sec = parseTimestampSeconds(timestampInput)
        if (sec <= 0 || !isYouTubeUrl(url)) return url
        return try {
            val uri = Uri.parse(url)
            val builder = uri.buildUpon().clearQuery()
            for (name in uri.queryParameterNames) {
                if (!name.equals("t", true) && !name.equals("start", true)) {
                    for (v in uri.getQueryParameters(name)) {
                        builder.appendQueryParameter(name, v)
                    }
                }
            }
            builder.appendQueryParameter("t", "${sec}s")
            builder.build().toString()
        } catch (_: Exception) {
            url
        }
    }

    fun extractYouTubeTimestamp(url: String): String {
        if (!isYouTubeUrl(url)) return ""
        return try {
            val t = Uri.parse(url).getQueryParameter("t") ?: return ""
            val sec = parseTimestampSeconds(t)
            if (sec <= 0) return ""
            val h = sec / 3600
            val m = (sec % 3600) / 60
            val s = sec % 60
            if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%d:%02d", m, s)
        } catch (_: Exception) {
            ""
        }
    }

    fun extractHost(url: String): String {
        return try {
            (Uri.parse(url).host ?: "").lowercase(Locale.US).removePrefix("www.")
        } catch (_: Exception) {
            ""
        }
    }

    fun sourceBadge(url: String): String {
        val host = extractHost(url)
        return when {
            host.isEmpty() -> "Web"
            host.contains("youtube.com") || host == "youtu.be" -> "YouTube"
            host.contains("facebook.com") || host == "fb.watch" || host == "fb.com" -> "Facebook"
            host.contains("instagram.com") -> "Instagram"
            host.contains("github.com") -> "GitHub"
            host.contains("twitter.com") || host == "x.com" || host == "t.co" -> "X / Twitter"
            host.contains("reddit.com") -> "Reddit"
            host.contains("linkedin.com") -> "LinkedIn"
            host.contains("wikipedia.org") -> "Wikipedia"
            host.contains("telegram.org") || host == "t.me" -> "Telegram"
            host.contains("whatsapp.com") || host == "wa.me" -> "WhatsApp"
            host.contains("google.com") || host.contains("docs.google") -> "Google"
            host.contains("medium.com") -> "Medium"
            host.contains("stackoverflow.com") -> "StackOverflow"
            else -> host
        }
    }

    fun isRiskyOrShortUrl(url: String): Pair<Boolean, String> {
        val lower = url.trim().lowercase(Locale.US)
        val host = extractHost(lower)
        if (SHORT_DOMAINS.contains(host)) {
            return Pair(true, "এটি একটি শর্ট লিংক ($host)। খোলার আগে দেখে নিন আপনি এটি চেনেন কিনা।")
        }
        if (host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) {
            return Pair(true, "এটি সরাসরি IP অ্যাড্রেস ($host) ভিত্তিক লিংক—সতর্ক হয়ে ওপেন করুন।")
        }
        if (lower.startsWith("http://")) {
            return Pair(true, "এটি এনক্রিপ্ট করা নয় (HTTP)। ব্যক্তিগত তথ্য দেওয়ার আগে সতর্ক থাকুন।")
        }
        return Pair(false, "")
    }

    fun guessTitle(url: String, fallbackSubject: String = ""): String {
        val subj = fallbackSubject.trim()
        if (subj.isNotEmpty() && !subj.startsWith("http", true)) return subj
        return try {
            val uri = Uri.parse(url)
            val host = (uri.host ?: url).removePrefix("www.")
            val seg = uri.lastPathSegment?.replace('-', ' ')?.replace('_', ' ')?.trim() ?: ""
            if (seg.isNotEmpty() && seg.length > 2) "$host • ${seg.take(36)}" else host
        } catch (_: Exception) {
            url.take(40)
        }
    }

    fun nowLabel(): String {
        return SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
    }

    fun getAll(ctx: Context): MutableList<LinkItem> {
        val raw = prefs(ctx).getString(KEY_LINKS, "[]") ?: "[]"
        val list = ArrayList<LinkItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ts = if (o.has("createdMs")) o.optLong("createdMs", 0L) else (arr.length() - i).toLong()
                list.add(
                    LinkItem(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "লিংক"),
                        url = o.optString("url", ""),
                        tag = o.optString("tag", DEFAULT_TAGS[0]),
                        note = o.optString("note", ""),
                        pinned = o.optBoolean("pinned", false),
                        archived = o.optBoolean("archived", false),
                        vault = o.optBoolean("vault", false),
                        createdAt = o.optString("createdAt", ""),
                        createdMs = ts
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun findDuplicate(ctx: Context, url: String, excludeId: String? = null): LinkItem? {
        val target = normalizeForCompare(url)
        if (target.isEmpty()) return null
        return getAll(ctx).firstOrNull {
            it.id != excludeId && normalizeForCompare(it.url) == target
        }
    }

    fun saveAll(ctx: Context, list: List<LinkItem>) {
        val arr = JSONArray()
        for (item in list) {
            val o = JSONObject()
            o.put("id", item.id)
            o.put("title", item.title)
            o.put("url", item.url)
            o.put("tag", item.tag)
            o.put("note", item.note)
            o.put("pinned", item.pinned)
            o.put("archived", item.archived)
            o.put("vault", item.vault)
            o.put("createdAt", item.createdAt)
            o.put("createdMs", item.createdMs)
            arr.put(o)
        }
        prefs(ctx).edit().putString(KEY_LINKS, arr.toString()).apply()
    }

    fun add(
        ctx: Context,
        title: String,
        rawUrl: String,
        tag: String,
        note: String,
        vault: Boolean = false
    ): LinkItem {
        val cleaned = cleanUrl(rawUrl)
        val item = LinkItem(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { guessTitle(cleaned) },
            url = cleaned,
            tag = tag.ifEmpty { DEFAULT_TAGS[0] },
            note = note.trim(),
            pinned = false,
            archived = false,
            vault = vault,
            createdAt = nowLabel(),
            createdMs = System.currentTimeMillis()
        )
        val list = getAll(ctx)
        list.add(0, item)
        saveAll(ctx, list)
        return item
    }

    fun update(ctx: Context, updated: LinkItem) {
        val list = getAll(ctx)
        val idx = list.indexOfFirst { it.id == updated.id }
        if (idx >= 0) {
            list[idx] = updated
            saveAll(ctx, list)
        }
    }

    fun delete(ctx: Context, id: String): LinkItem? {
        val list = getAll(ctx)
        val removed = list.firstOrNull { it.id == id } ?: return null
        list.removeAll { it.id == id }
        saveAll(ctx, list)
        return removed
    }

    fun deleteMany(ctx: Context, ids: Set<String>): List<LinkItem> {
        val list = getAll(ctx)
        val removed = list.filter { ids.contains(it.id) }
        if (removed.isNotEmpty()) {
            list.removeAll { ids.contains(it.id) }
            saveAll(ctx, list)
        }
        return removed
    }

    fun restoreMany(ctx: Context, items: List<LinkItem>) {
        if (items.isEmpty()) return
        val list = getAll(ctx)
        val existingIds = list.map { it.id }.toSet()
        for (item in items) {
            if (!existingIds.contains(item.id)) {
                list.add(0, item)
            }
        }
        saveAll(ctx, list)
    }

    fun moveMany(ctx: Context, ids: Set<String>, targetTag: String) {
        val list = getAll(ctx).map {
            if (ids.contains(it.id)) it.copy(tag = targetTag, vault = false, archived = false) else it
        }
        saveAll(ctx, list)
    }

    fun setArchivedMany(ctx: Context, ids: Set<String>, archived: Boolean) {
        val list = getAll(ctx).map {
            if (ids.contains(it.id)) it.copy(archived = archived) else it
        }
        saveAll(ctx, list)
    }

    fun setVaultMany(ctx: Context, ids: Set<String>, vault: Boolean) {
        val list = getAll(ctx).map {
            if (ids.contains(it.id)) it.copy(vault = vault, archived = false) else it
        }
        saveAll(ctx, list)
    }

    fun getFolders(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY_FOLDERS, "[]") ?: "[]"
        val res = ArrayList<String>(DEFAULT_TAGS)
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val f = arr.getString(i).trim()
                if (f.isNotEmpty() && !res.contains(f) && f != "ভল্ট") res.add(f)
            }
        } catch (_: Exception) {
        }
        return res
    }

    fun addFolder(ctx: Context, name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || clean == "সব" || clean == "আর্কাইভ" || clean == "ভল্ট") return false
        val current = getFolders(ctx)
        if (current.contains(clean)) return false
        val custom = current.filter { !DEFAULT_TAGS.contains(it) }.toMutableList()
        custom.add(clean)
        val arr = JSONArray()
        custom.forEach { arr.put(it) }
        prefs(ctx).edit().putString(KEY_FOLDERS, arr.toString()).apply()
        return true
    }

    fun exportBackupJson(ctx: Context): String {
        val root = JSONObject()
        root.put("app", "LinkBox")
        root.put("version", 2)
        root.put("exportedAt", nowLabel())
        val foldersArr = JSONArray()
        getFolders(ctx).filter { !DEFAULT_TAGS.contains(it) }.forEach { foldersArr.put(it) }
        root.put("customFolders", foldersArr)
        val rawLinks = prefs(ctx).getString(KEY_LINKS, "[]") ?: "[]"
        root.put("links", JSONArray(rawLinks))
        return root.toString(2)
    }

    fun importBackupJson(ctx: Context, jsonStr: String): Pair<Int, Int> {
        val trimmed = jsonStr.trim()
        val linksArr: JSONArray
        if (trimmed.startsWith("{")) {
            val root = JSONObject(trimmed)
            val customFolders = root.optJSONArray("customFolders")
            if (customFolders != null) {
                for (i in 0 until customFolders.length()) {
                    addFolder(ctx, customFolders.optString(i, ""))
                }
            }
            linksArr = root.optJSONArray("links") ?: JSONArray()
        } else {
            linksArr = JSONArray(trimmed)
        }

        val current = getAll(ctx)
        val existingNorm = current.map { normalizeForCompare(it.url) }.toMutableSet()
        var added = 0
        var skipped = 0
        for (i in 0 until linksArr.length()) {
            val o = linksArr.optJSONObject(i) ?: continue
            val rawUrl = o.optString("url", "").trim()
            if (rawUrl.isEmpty()) continue
            val norm = normalizeForCompare(rawUrl)
            if (existingNorm.contains(norm)) {
                skipped++
                continue
            }
            val item = LinkItem(
                id = UUID.randomUUID().toString(),
                title = o.optString("title", guessTitle(rawUrl)),
                url = cleanUrl(rawUrl),
                tag = o.optString("tag", DEFAULT_TAGS[0]).ifEmpty { DEFAULT_TAGS[0] },
                note = o.optString("note", ""),
                pinned = o.optBoolean("pinned", false),
                archived = o.optBoolean("archived", false),
                vault = o.optBoolean("vault", false),
                createdAt = o.optString("createdAt", nowLabel()),
                createdMs = o.optLong("createdMs", System.currentTimeMillis() - i)
            )
            current.add(0, item)
            existingNorm.add(norm)
            added++
        }
        saveAll(ctx, current)
        return Pair(added, skipped)
    }

    fun isLockEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LOCK_ON, false)
    fun setLockEnabled(ctx: Context, enabled: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_LOCK_ON, enabled).apply()

    fun isBioEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BIO_ON, false)
    fun setBioEnabled(ctx: Context, enabled: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_BIO_ON, enabled).apply()

    fun hasPin(ctx: Context): Boolean = !prefs(ctx).getString(KEY_PIN_HASH, "").isNullOrEmpty()

    fun setPin(ctx: Context, pin: String) {
        prefs(ctx).edit().putString(KEY_PIN_HASH, sha256(pin)).apply()
    }

    fun verifyPin(ctx: Context, pin: String): Boolean {
        val saved = prefs(ctx).getString(KEY_PIN_HASH, "") ?: ""
        return saved.isNotEmpty() && saved == sha256(pin)
    }

    private fun sha256(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
