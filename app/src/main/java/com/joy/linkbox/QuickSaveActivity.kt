package com.joy.linkbox

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class QuickSaveActivity : Activity() {

    private var isLightTheme = false
    private var selectedTag = LinkStore.DEFAULT_TAGS[0]
    private val tagButtons = ArrayList<Pair<String, Button>>()
    private lateinit var tagRow: LinearLayout

    private fun cBg() = if (isLightTheme) "#FFFFFF" else "#0F172A"
    private fun cStroke() = if (isLightTheme) "#CBD5E1" else "#334155"
    private fun cInputBg() = if (isLightTheme) "#F1F5F9" else "#1E293B"
    private fun cText() = if (isLightTheme) "#0F172A" else "#F8FAFC"
    private fun cSubText() = if (isLightTheme) "#475569" else "#94A3B8"
    private fun cAccent() = if (isLightTheme) "#0284C7" else "#38BDF8"
    private fun cBtnOffBg() = if (isLightTheme) "#E2E8F0" else "#1E293B"
    private fun cBtnOffTxt() = if (isLightTheme) "#334155" else "#CBD5E1"

    override fun onCreate(savedInstanceState: Bundle?) {
        isLightTheme = getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).getBoolean("is_light", false)
        setTheme(
            if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar
            else android.R.style.Theme_DeviceDefault_Dialog_NoActionBar
        )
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
            background = roundBg(cBg(), 18, cStroke())
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }

        root.addView(makeText("🔗 LinkBox-এ সেভ করুন", 17f, cText(), bold = true))
        val badge = LinkStore.sourceBadge(cleanedUrl)
        root.addView(makeText("$badge • ট্র্যাকিং অংশ পরিষ্কার করা হয়েছে", 11.5f, cAccent()).apply {
            setPadding(0, dp(2), 0, dp(8))
        })

        val (isRisky, riskMsg) = LinkStore.isRiskyOrShortUrl(cleanedUrl)
        if (isRisky) {
            root.addView(LinearLayout(this).apply {
                background = roundBg(if (isLightTheme) "#FEF3C7" else "#3B2F0B", 10, "#F59E0B")
                setPadding(dp(10), dp(7), dp(10), dp(7))
                addView(makeText("⚠ $riskMsg", 11.5f, if (isLightTheme) "#92400E" else "#FDE68A"))
            }, lpBottom(8))
        }

        val dup = LinkStore.findDuplicate(this, cleanedUrl)
        if (dup != null) {
            root.addView(LinearLayout(this).apply {
                background = roundBg(if (isLightTheme) "#FEE2E2" else "#3B151B", 10, "#F43F5E")
                setPadding(dp(10), dp(7), dp(10), dp(7))
                addView(makeText("⚠ এটি আগে থেকেই সেভ করা আছে: \"${dup.title}\" (${dup.tag})", 11.5f, if (isLightTheme) "#991B1B" else "#FECDD3"))
            }, lpBottom(8))
        }

        val etTitle = makeInput("টাইটেল", LinkStore.guessTitle(cleanedUrl, sharedSubject))
        val etUrl = makeInput("URL", cleanedUrl)
        val etYtTime = makeInput("YouTube টাইমস্ট্যাম্প (যেমন 2:30 বা 90)", LinkStore.extractYouTubeTimestamp(cleanedUrl))
        val etNote = makeInput("ছোট নোট (ঐচ্ছিক)", "")

        root.addView(etTitle, lpBottom(8))
        root.addView(etUrl, lpBottom(8))
        etYtTime.visibility = if (LinkStore.isYouTubeUrl(cleanedUrl)) View.VISIBLE else View.GONE
        root.addView(etYtTime, lpBottom(8))
        root.addView(etNote, lpBottom(10))

        etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val u = LinkStore.cleanUrl(s?.toString() ?: "")
                etYtTime.visibility = if (LinkStore.isYouTubeUrl(u)) View.VISIBLE else View.GONE
            }
        })

        root.addView(makeText("ক্যাটাগরি বেছে নিন:", 12f, cSubText()))
        val tagScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        tagRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(8))
        }
        tagScroll.addView(tagRow)
        root.addView(tagScroll)
        rebuildTagChips()

        val cbVault = CheckBox(this).apply {
            text = "🔒 ভল্টে লুকিয়ে সেভ করুন"
            textSize = 12.5f
            setTextColor(Color.parseColor(cText()))
        }
        root.addView(cbVault, lpBottom(10))

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val btnCancel = makeActionBtn("বাতিল", cBtnOffBg(), cBtnOffTxt()) { finish() }
        val btnSave = makeActionBtn("সেভ করুন", cAccent(), if (isLightTheme) "#FFFFFF" else "#0B1320") {
            var finalUrl = LinkStore.cleanUrl(etUrl.text.toString())
            if (finalUrl.isEmpty()) {
                Toast.makeText(this, "সঠিক URL দিন", Toast.LENGTH_SHORT).show()
                return@makeActionBtn
            }
            val tsInput = etYtTime.text.toString().trim()
            if (LinkStore.isYouTubeUrl(finalUrl) && tsInput.isNotEmpty()) {
                finalUrl = LinkStore.applyYouTubeTimestamp(finalUrl, tsInput)
            }
            val existing = LinkStore.findDuplicate(this, finalUrl)
            val doSave = {
                LinkStore.add(
                    ctx = this,
                    title = etTitle.text.toString(),
                    rawUrl = finalUrl,
                    tag = selectedTag,
                    note = etNote.text.toString(),
                    vault = cbVault.isChecked
                )
                Toast.makeText(
                    this,
                    if (cbVault.isChecked) "ভল্টে সেভ হয়েছে" else "LinkBox-এ সেভ হয়েছে",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
            if (existing != null) {
                AlertDialog.Builder(this)
                    .setTitle("ডুপ্লিকেট লিংক")
                    .setMessage("এই লিংকটি আগে থেকেই \"${existing.title}\" নামে সেভ করা আছে। তবুও আবার সেভ করবেন?")
                    .setPositiveButton("আবার সেভ") { _, _ -> doSave() }
                    .setNegativeButton("বাতিল", null)
                    .show()
            } else {
                doSave()
            }
        }
        btnRow.addView(btnCancel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(8) })
        btnRow.addView(btnSave)
        root.addView(btnRow)

        setContentView(root)
        window?.setLayout((resources.displayMetrics.widthPixels * 0.92).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun rebuildTagChips() {
        tagRow.removeAllViews()
        tagButtons.clear()
        for (tag in LinkStore.getFolders(this)) {
            val btn = Button(this).apply {
                text = "● $tag"
                textSize = 12f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    selectedTag = tag
                    styleTags()
                }
            }
            tagButtons.add(Pair(tag, btn))
            tagRow.addView(btn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) })
        }
        val addBtn = Button(this).apply {
            text = "+ নতুন"
            textSize = 12f
            isAllCaps = false
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setTextColor(Color.parseColor(cAccent()))
            background = roundBg(cInputBg(), 14, cAccent())
            setOnClickListener { showAddFolderDialog() }
        }
        tagRow.addView(addBtn)
        styleTags()
    }

    private fun showAddFolderDialog() {
        val et = makeInput("নতুন ক্যাটাগরির নাম", "")
        val box = LinearLayout(this).apply {
            setPadding(dp(18), dp(10), dp(18), dp(4))
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("নতুন ক্যাটাগরি যোগ করুন")
            .setView(box)
            .setPositiveButton("যোগ করুন") { _, _ ->
                val name = et.text.toString().trim()
                if (LinkStore.addFolder(this, name)) {
                    selectedTag = name
                    rebuildTagChips()
                } else {
                    Toast.makeText(this, "নামটি খালি বা আগে থেকেই আছে", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun styleTags() {
        for ((tag, btn) in tagButtons) {
            val active = tag == selectedTag
            val color = LinkStore.tagColor(tag)
            btn.background = if (active) roundBg(color, 14, color) else roundBg(cBtnOffBg(), 14, cStroke())
            btn.setTextColor(Color.parseColor(if (active) "#FFFFFF" else cBtnOffTxt()))
        }
    }

    private fun makeText(text: String, size: Float, color: String, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(null, Typeface.BOLD)
        }
    }

    private fun makeInput(hintText: String, value: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(value)
            textSize = 13.5f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor(cSubText()))
            background = roundBg(cInputBg(), 10, cStroke())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
        }
    }

    private fun makeActionBtn(label: String, bg: String, fg: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.parseColor(fg))
            background = roundBg(bg, 10, bg)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { onClick() }
        }
    }

    private fun roundBg(fill: String, radiusDp: Int, stroke: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(stroke))
        }
    }

    private fun lpBottom(bottomDp: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(bottomDp) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
