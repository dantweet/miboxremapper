package app.miboxremapper

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.miboxremapper.Ui.ChipKind
import app.miboxremapper.Ui.Weight

/** Lista os apps instalados (os de Android TV primeiro) e grava a escolha para o botão. */
class PickerActivity : Activity() {

    private data class Item(val pkg: String, val label: String, val art: Drawable?, val isBanner: Boolean, val tv: Boolean)

    private lateinit var buttonId: String
    private lateinit var buttonName: String

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        buttonId = intent.getStringExtra("button") ?: run { finish(); return }
        buttonName = Buttons.get(this, buttonId)?.name ?: run { finish(); return }
        val items = loadApps()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Ui.color(this@PickerActivity, R.color.surface_bg))
            clipChildren = false
        }

        // Cabeçalho
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(28), dp(48), 0)
        }
        header.addView(Ui.text(this, "Escolher app", 32f, R.color.text_primary, Weight.BOLD))
        val sub = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sub.addView(Ui.text(this, "Botão: ", 18f, R.color.text_secondary))
        sub.addView(Ui.text(this, buttonName.uppercase(), 18f, R.color.accent, Weight.BOLD, 0.08f))
        header.addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        root.addView(header, FrameLayout.LayoutParams(-1, -2))

        // Lista
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(90))
            clipChildren = false
            clipToPadding = false
        }
        var first: View? = null
        for (item in items) {
            val row = buildRow(item)
            if (first == null) first = row
            list.addView(row, LinearLayout.LayoutParams(-1, dp(80)).apply { bottomMargin = dp(8) })
        }
        val scroll = ScrollView(this).apply {
            clipChildren = false
            clipToPadding = false
            addView(list)
        }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { leftMargin = dp(38); rightMargin = dp(38); topMargin = dp(118) })

        // Degradê no rodapé
        root.addView(View(this).apply {
            setBackgroundResource(R.drawable.fade_bottom)
            isFocusable = false
            isClickable = false
        }, FrameLayout.LayoutParams(-1, dp(90), Gravity.BOTTOM))

        setContentView(root)
        first?.requestFocus()
    }

    private fun buildRow(item: Item): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.list_item_bg)
            setPadding(dp(12), 0, dp(20), 0)
            isFocusable = true
            isClickable = true
            setOnClickListener {
                Buttons.update(this@PickerActivity, buttonId) { it.copy(target = item.pkg) }
                finish()
            }
        }
        Ui.focusScale(row, 1.03f)
        row.addView(Ui.thumb(this, item.art, item.isBanner, item.label), LinearLayout.LayoutParams(dp(96), dp(54)).apply { rightMargin = dp(16) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(this, item.label, 20f, R.color.text_primary, Weight.MEDIUM, lineHeightDp = 24).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        col.addView(Ui.text(this, item.pkg, 14f, R.color.text_secondary, lineHeightDp = 18).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (item.tv) row.addView(Ui.chip(this, "ANDROID TV", ChipKind.TV), LinearLayout.LayoutParams(-2, dp(28)).apply { leftMargin = dp(16) })
        return row
    }

    private fun loadApps(): List<Item> {
        val pm = packageManager
        val found = LinkedHashMap<String, Item>()
        fun scan(category: String, tv: Boolean) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (ri in pm.queryIntentActivities(q, 0)) {
                val pkg = ri.activityInfo.packageName
                if (pkg == packageName || found.containsKey(pkg)) continue
                val banner = if (tv) ri.activityInfo.applicationInfo.loadBanner(pm) else null
                val art = banner ?: ri.loadIcon(pm)
                found[pkg] = Item(pkg, ri.loadLabel(pm).toString(), art, banner != null, tv)
            }
        }
        scan(Intent.CATEGORY_LEANBACK_LAUNCHER, true)
        scan(Intent.CATEGORY_LAUNCHER, false)
        return found.values.sortedWith(compareByDescending<Item> { it.tv }.thenBy { it.label.lowercase() })
    }
}
