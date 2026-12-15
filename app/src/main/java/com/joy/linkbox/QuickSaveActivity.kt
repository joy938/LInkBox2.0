package com.joy.linkbox

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class QuickSaveActivity : Activity() {

    private var selectedTag = LinkStore.DEFAULT_TAGS[0]
    private val tagButtons = ArrayList<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val sharedSubject = intent?.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
        val cleanedUrl = LinkStore.cleanUrl(sharedText)

        if (cleanedUrl.isEmpty()) {
            Toast.makeText(this, "কোনো বৈধ লিংক পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg("#0F172A", 18, "#334155")
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }

        root.addView(makeText("🔗 LinkBox-এ সেভ করুন", 17f, "#F8FAFC", bold = true))
        root.addView(makeText("ট্র্যাকিং অংশ স্বয়ংক্রিয়ভাবে পরিষ্কার করা হয়েছে", 11.5f, "#38BDF8").apply {
            setPadding(0, dp(2), 0, dp(10))
        })

        val etTitle = makeInput("টাইটেল", LinkStore.guessTitle(cleanedUrl, sharedSubject))
        val etUrl = makeInput("URL", cleanedUrl)
        val etNote = makeInput("ছোট নোট (ঐচ্ছিক)", "")

        root.addView(etTitle, lpBottom(8))
        root.addView(etUrl, lpBottom(8))
        root.addView(etNote, lpBottom(10))

        root.addView(makeText("ট্যাগ বেছে নিন:", 12f, "#94A3B8"))
        val tagScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val tagRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (tag in LinkStore.getFolders(this)) {
            val btn = Button(this).apply {
                text = tag
                textSize = 12f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    selectedTag = tag
                    refreshTags()
                }
            }
            tagButtons.add(btn)
            tagRow.addView(btn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        }
        tagScroll.addView(tagRow)
        root.addView(tagScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(14) })
        refreshTags()

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val btnCancel = Button(this).apply {
            text = "বাতিল"
            isAllCaps = false
            setTextColor(Color.parseColor("#94A3B8"))
            background = roundBg("#1E293B", 10)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { finish() }
        }
        val btnSave = Button(this).apply {
            text = "সেভ করুন"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#0284C7", 10)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setOnClickListener {
                val u = etUrl.text.toString().trim()
                if (u.isEmpty()) {
                    Toast.makeText(this@QuickSaveActivity, "URL ফাঁকা রাখা যাবে না", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                LinkStore.addLink(
                    this@QuickSaveActivity,
                    etTitle.text.toString(),
                    u,
                    selectedTag,
                    etNote.text.toString()
                )
                Toast.makeText(this@QuickSaveActivity, "LinkBox-এ সেভ হয়েছে", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        btnRow.addView(btnCancel, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        btnRow.addView(btnSave)
        root.addView(btnRow)

        setContentView(root, ViewGroup.LayoutParams(dp(330), ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun refreshTags() {
        tagButtons.forEach { btn ->
            val active = btn.text.toString() == selectedTag
            btn.background = roundBg(if (active) "#0284C7" else "#1E293B", 10, if (active) "#38BDF8" else "#334155")
            btn.setTextColor(Color.parseColor(if (active) "#FFFFFF" else "#CBD5E1"))
        }
    }

    private fun makeInput(hintTxt: String, initial: String): EditText = EditText(this).apply {
        hint = hintTxt
        setText(initial)
        textSize = 13.5f
        setTextColor(Color.parseColor("#F8FAFC"))
        setHintTextColor(Color.parseColor("#64748B"))
        background = roundBg("#1E293B", 10, "#334155")
        setPadding(dp(12), dp(9), dp(12), dp(9))
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView = TextView(this).apply {
        text = txt
        textSize = size
        setTextColor(Color.parseColor(colorHex))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun lpBottom(dpVal: Int) = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(dpVal) }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(colorHex))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
