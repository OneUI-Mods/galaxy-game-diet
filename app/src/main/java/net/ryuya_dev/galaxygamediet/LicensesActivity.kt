package net.ryuya_dev.galaxygamediet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.isVisible
import com.google.android.material.R as M
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.google.android.material.divider.MaterialDivider
import com.google.android.material.textview.MaterialTextView
import java.io.IOException
import kotlin.math.roundToInt

class LicensesActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (isMaterialYouEnabled(this)) DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("library")
        val page = LicensePage(this, detail = id != null)
        if (id == null) page.showCatalog() else page.showDetail(id)
    }
}

private data class LicenseEntry(
    val id: String,
    val title: String,
    val license: String,
    val asset: String,
    val version: String = "",
)

private class LicensePage(val activity: AppCompatActivity, detail: Boolean) {
    val toolbar = MaterialToolbar(activity)
    val content = column()
    val entries = listOf(
        LicenseEntry("project", activity.getString(R.string.app_name), "MIT", "legal/PROJECT-MIT.txt", BuildConfig.VERSION_NAME),
        LicenseEntry("androidx", "AndroidX", "Apache-2.0", "legal/APACHE-2.0.txt"),
        LicenseEntry("com.google.android.material:material", "Material Components", "Apache-2.0", "legal/APACHE-2.0.txt"),
    )

    init {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val surface = color(M.attr.colorSurface)
        val frame = FrameLayout(activity).apply { setBackgroundColor(surface) }
        val root = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = minOf(MeasureSpec.getSize(widthMeasureSpec), dp(720))
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
            }
        }
        root.orientation = LinearLayout.VERTICAL
        toolbar.setBackgroundColor(surface)
        toolbar.setTitleTextColor(color(M.attr.colorOnSurface))
        toolbar.setNavigationIcon(R.drawable.ic_back)
        toolbar.setNavigationIconTint(color(M.attr.colorOnSurface))
        toolbar.setNavigationContentDescription(R.string.legal_back)
        toolbar.setNavigationOnClickListener { activity.finish() }
        toolbar.setTitle(R.string.legal_title)
        root.addView(toolbar, LayoutParams(-1, -2))
        val scroll = ScrollView(activity)
        scroll.id = if (detail) R.id.license_details_scroll else R.id.license_list
        content.setPadding(dp(16), dp(8), dp(16), dp(28))
        scroll.addView(content)
        root.addView(scroll, LayoutParams(-1, 0, 1f))
        frame.addView(root, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER_HORIZONTAL))
        activity.setContentView(frame)
        WindowCompat.getInsetsController(window, frame).apply {
            val light = ColorUtils.calculateLuminance(surface) > 0.5
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { view, insets ->
            val bars = insets.getInsets(Type.systemBars() or Type.displayCutout() or Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(frame)
    }

    fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()

    fun color(attr: Int) = MaterialColors.getColor(activity, attr, "Licenses")

    fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    fun label(value: String, style: Int, tone: Int = M.attr.colorOnSurfaceVariant) =
        MaterialTextView(activity).apply {
            setTextAppearance(style)
            setTextColor(color(tone))
            text = value
        }

    fun card(child: View, reader: Boolean = false) = MaterialCardView(activity).apply {
        radius = dp(if (reader) 16 else 20).toFloat()
        cardElevation = 0f
        strokeWidth = if (reader) dp(1) else 0
        strokeColor = color(M.attr.colorOutlineVariant)
        setCardBackgroundColor(color(if (reader) M.attr.colorSurfaceContainerLowest else M.attr.colorSurfaceContainerLow))
        addView(child)
    }

    fun metadata(item: LicenseEntry, detail: Boolean) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        val badge = label(
            item.license,
            M.style.TextAppearance_Material3_LabelSmall,
            if (detail) M.attr.colorOnPrimaryContainer else M.attr.colorOnSecondaryContainer,
        ).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(color(if (detail) M.attr.colorPrimaryContainer else M.attr.colorSecondaryContainer))
            }
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        addView(badge, LayoutParams(-2, -2))
        if (item.version.isNotBlank()) {
            val version = label(item.version, M.style.TextAppearance_Material3_BodySmall)
            addView(version, LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            if (item.license.length > 16 || resources.configuration.fontScale > 1.4f) {
                orientation = LinearLayout.VERTICAL
                version.layoutParams = LayoutParams(-2, -2).apply { topMargin = dp(4) }
            }
        }
    }

    fun error() = label(activity.getString(R.string.legal_load_error), M.style.TextAppearance_Material3_BodyMedium)

    fun read(path: String) = activity.assets.open(path).bufferedReader().use { it.readText() }
}

private fun LicensePage.showCatalog() {
    val summary = label(
        activity.getString(R.string.license_summary, entries.size),
        M.style.TextAppearance_Material3_BodyMedium,
    )
    content.addView(summary, LayoutParams(-1, -2).apply { setMargins(dp(8), dp(4), dp(8), dp(12)) })
    section(R.string.license_app_section, entries.filter { it.id == "project" })
    section(R.string.license_libraries_section, entries.filterNot { it.id == "project" })
}

private fun LicensePage.section(title: Int, items: List<LicenseEntry>) {
    val heading = label(
        activity.getString(title),
        M.style.TextAppearance_Material3_TitleSmall,
        androidx.appcompat.R.attr.colorPrimary,
    )
    heading.isAccessibilityHeading = true
    content.addView(heading, LayoutParams(-1, -2).apply { setMargins(dp(16), dp(16), dp(16), dp(8)) })
    val list = column()
    val group = card(list)
    content.addView(group)
    items.forEachIndexed { index, item ->
        if (index > 0) {
            list.addView(MaterialDivider(activity).apply {
                dividerInsetStart = dp(16)
                dividerInsetEnd = dp(16)
            }, LayoutParams(-1, -2))
        }
        list.addView(libraryRow(item))
    }
}

private fun LicensePage.libraryRow(item: LicenseEntry) = LinearLayout(activity).apply {
    minimumHeight = dp(64)
    gravity = Gravity.CENTER_VERTICAL
    setPadding(dp(16), dp(12), dp(16), dp(12))
    val ripple = TypedValue()
    activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
    setBackgroundResource(ripple.resourceId)
    val labels = column()
    labels.addView(label(item.title, M.style.TextAppearance_Material3_TitleMedium, M.attr.colorOnSurface))
    labels.addView(metadata(item, false), LayoutParams(-1, -2).apply { topMargin = dp(4) })
    addView(labels, LayoutParams(0, -2, 1f))
    addView(ImageView(activity).apply {
        setImageResource(R.drawable.ic_chevron)
        imageTintList = ColorStateList.valueOf(color(M.attr.colorOnSurfaceVariant))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LayoutParams(dp(20), dp(20)).apply { marginStart = dp(8) })
    isFocusable = true
    setOnClickListener {
        activity.startActivity(Intent(activity, LicensesActivity::class.java).putExtra("library", item.id))
    }
}

private fun LicensePage.showDetail(id: String) {
    val item = entries.firstOrNull { it.id == id }
    if (item == null) {
        content.addView(error())
        return
    }
    toolbar.title = item.title
    val meta = column().apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
    meta.addView(label(item.title, M.style.TextAppearance_Material3_TitleLarge, M.attr.colorOnSurface).apply {
        isAccessibilityHeading = true
    })
    meta.addView(metadata(item, true), LayoutParams(-1, -2).apply { topMargin = dp(8) })
    if (item.id != "project") {
        meta.addView(label(item.id, M.style.TextAppearance_Material3_BodySmall).apply {
            setPadding(0, dp(8), 0, 0)
        })
    }
    content.addView(card(meta))

    val body = label("", M.style.TextAppearance_Material3_BodyMedium, M.attr.colorOnSurface).apply {
        this.id = R.id.license_text
        setTextIsSelectable(true)
        textSize = 14f
        setLineSpacing(dp(4).toFloat(), 1f)
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }
    val copy = toolbar.menu.add(android.R.string.copy).apply {
        setIcon(R.drawable.ic_license_copy)
        iconTintList = ColorStateList.valueOf(color(M.attr.colorOnSurface))
        setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        setOnMenuItemClickListener {
            val clipboard = activity.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText(item.title, body.text.toString()))
            Toast.makeText(activity, R.string.license_copied, Toast.LENGTH_SHORT).show()
            true
        }
    }

    val value = try {
        read(item.asset)
    } catch (_: IOException) {
        null
    }
    copy.isVisible = value != null
    body.text = value ?: activity.getString(R.string.legal_load_error)
    content.addView(card(body, reader = true), LayoutParams(-1, -2).apply { topMargin = dp(16) })
}
