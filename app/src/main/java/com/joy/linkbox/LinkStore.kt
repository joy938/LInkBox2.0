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
    val createdAt: String
)

object LinkStore {
    private const val PREF = "linkbox_prefs"
    private const val KEY_LINKS = "links_json"
    private const val KEY_LOCK_ON = "lock_on"
    private const val KEY_BIO_ON = "bio_on"
    private const val KEY_PIN_HASH = "pin_hash"

    val DEFAULT_TAGS = listOf("পড়ব", "টিউটোরিয়াল", "জরুরি", "টুলস", "শপিং")

    private val TRACKING_PARAMS = setOf(
        "fbclid", "gclid", "si", "igshid", "mc_cid", "mc_eid",
        "ref", "ref_src", "utm_source", "utm_medium", "utm_campaign",
        "utm_term", "utm_content", "feature", "pp", "_ga"
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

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

    fun extractFirstUrl(text: String): String {
        val tokens = text.split(Regex("\\s+"))
        for (t in tokens) {
            if (t.startsWith("http://", true) || t.startsWith("https://", true)) {
                return t.trimEnd('.', ',', ')', ']', '"', '\'')
            }
        }
        return text
    }

    fun guessTitle(url: String, fallbackSubject: String? = null): String {
        val subj = fallbackSubject?.trim().orEmpty()
        if (subj.isNotEmpty() && !subj.startsWith("http", true)) return subj
        return try {
            val host = Uri.parse(url).host?.removePrefix("www.") ?: "সেভ করা লিংক"
            host
        } catch (_: Exception) {
            "সেভ করা লিংক"
        }
    }

    fun getAll(ctx: Context): MutableList<LinkItem> {
        val raw = prefs(ctx).getString(KEY_LINKS, "[]") ?: "[]"
        val list = ArrayList<LinkItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    LinkItem(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "লিংক"),
                        url = o.optString("url", ""),
                        tag = o.optString("tag", "পড়ব"),
                        note = o.optString("note", ""),
                        pinned = o.optBoolean("pinned", false),
                        archived = o.optBoolean("archived", false),
                        createdAt = o.optString("createdAt", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun saveAll(ctx: Context, items: List<LinkItem>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("tag", item.tag)
                    put("note", item.note)
                    put("pinned", item.pinned)
                    put("archived", item.archived)
                    put("createdAt", item.createdAt)
                }
            )
        }
        prefs(ctx).edit().putString(KEY_LINKS, arr.toString()).apply()
    }

    fun addLink(ctx: Context, title: String, rawUrl: String, tag: String, note: String): LinkItem {
        val cleaned = cleanUrl(rawUrl)
        val finalTitle = if (title.trim().isNotEmpty()) title.trim() else guessTitle(cleaned)
        val item = LinkItem(
            id = UUID.randomUUID().toString(),
            title = finalTitle,
            url = cleaned,
            tag = tag.trim().ifEmpty { "পড়ব" },
            note = note.trim(),
            pinned = false,
            archived = false,
            createdAt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
        )
        val all = getAll(ctx)
        all.add(0, item)
        saveAll(ctx, all)
        return item
    }

    fun updateLink(ctx: Context, updated: LinkItem) {
        val all = getAll(ctx)
        val idx = all.indexOfFirst { it.id == updated.id }
        if (idx >= 0) {
            all[idx] = updated
            saveAll(ctx, all)
        }
    }

    fun deleteLink(ctx: Context, id: String) {
        val all = getAll(ctx)
        all.removeAll { it.id == id }
        saveAll(ctx, all)
    }

    fun deleteArchived(ctx: Context): Int {
        val all = getAll(ctx)
        val before = all.size
        all.removeAll { it.archived }
        saveAll(ctx, all)
        return before - all.size
    }

    fun exportJson(ctx: Context): String {
        return prefs(ctx).getString(KEY_LINKS, "[]") ?: "[]"
    }

    fun importJson(ctx: Context, jsonStr: String): Int {
        val arr = JSONArray(jsonStr.trim())
        val existing = getAll(ctx)
        val existingUrls = existing.map { it.url }.toHashSet()
        var added = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val url = cleanUrl(o.optString("url", ""))
            if (url.isNotEmpty() && !existingUrls.contains(url)) {
                existing.add(
                    LinkItem(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", guessTitle(url)),
                        url = url,
                        tag = o.optString("tag", "পড়ব"),
                        note = o.optString("note", ""),
                        pinned = o.optBoolean("pinned", false),
                        archived = o.optBoolean("archived", false),
                        createdAt = o.optString("createdAt", "")
                    )
                )
                existingUrls.add(url)
                added++
            }
        }
        saveAll(ctx, existing)
        return added
    }

    // Security / PIN / Biometric prefs
    fun isLockEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_LOCK_ON, false) && hasPin(ctx)

    fun setLockEnabled(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_LOCK_ON, v).apply()

    fun isBiometricEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_BIO_ON, true)

    fun setBiometricEnabled(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_BIO_ON, v).apply()

    fun hasPin(ctx: Context): Boolean =
        !prefs(ctx).getString(KEY_PIN_HASH, null).isNullOrEmpty()

    fun setPin(ctx: Context, pin: String) {
        prefs(ctx).edit().putString(KEY_PIN_HASH, sha256(pin)).apply()
    }

    fun verifyPin(ctx: Context, pin: String): Boolean {
        val saved = prefs(ctx).getString(KEY_PIN_HASH, null) ?: return false
        return saved == sha256(pin)
    }

    fun clearSecurity(ctx: Context) {
        prefs(ctx).edit()
            .putBoolean(KEY_LOCK_ON, false)
            .remove(KEY_PIN_HASH)
            .apply()
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
