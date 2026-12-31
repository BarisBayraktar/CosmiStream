package app.cosmistream.android

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/** "Download with yt-dlp" dialog: quality / audio format, container, embedded extras; queues into [Downloads]. */
internal object YtDownloadDialog {
    private const val PREFS = "cosmistream_prefs"

    fun show(ctx: Context, title: String, subtitle: String, source: String, pageUrl: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pal = AlertDialog.palette(ctx)
        val d = ctx.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val tfBold = Typeface.create("sans-serif", Typeface.BOLD)
        val tint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(pal.accent, pal.muted)
        )

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(22), px(10), px(22), px(12))
        }
        fun label(t: String) = TextView(ctx).apply {
            text = AppI18n.t(t)
            textSize = 13f
            typeface = tfBold
            setTextColor(pal.accent)
            setPadding(0, px(12), 0, px(6))
        }
        col.addView(label("Quality"))
        val choices = YtDlp.Choice.entries
        val saved = prefs.getString("ytdlp_choice", YtDlp.Choice.P1080.name)
        val choiceGroup = RadioGroup(ctx)
        choices.forEachIndexed { i, c ->
            choiceGroup.addView(RadioButton(ctx).apply {
                id = 1000 + i
                text = c.label
                textSize = 14.5f
                setTextColor(pal.text)
                buttonTintList = tint
                setPadding(px(8), px(6), px(8), px(6))
                isChecked = c.name == saved
            })
        }
        if (choiceGroup.checkedRadioButtonId == -1) choiceGroup.check(1000 + choices.indexOf(YtDlp.Choice.P1080))
        col.addView(choiceGroup)

        col.addView(label("Video container"))
        val containerGroup = RadioGroup(ctx).apply { orientation = RadioGroup.HORIZONTAL }
        val savedContainer = prefs.getString("ytdlp_container", YtDlp.Container.MKV.name)
        YtDlp.Container.entries.forEachIndexed { i, c ->
            containerGroup.addView(RadioButton(ctx).apply {
                id = 2000 + i
                text = c.ext.uppercase(Locale.ROOT)
                textSize = 14.5f
                setTextColor(pal.text)
                buttonTintList = tint
                setPadding(px(8), px(6), px(18), px(6))
                isChecked = c.name == savedContainer
            })
        }
        col.addView(containerGroup)

        fun styledCheck(labelText: String, checked: Boolean) = CheckBox(ctx).apply {
            text = AppI18n.t(labelText)
            textSize = 14.5f
            setTextColor(pal.text)
            buttonTintList = tint
            setPadding(px(8), px(6), px(8), px(6))
            isChecked = checked
        }
        val subs = styledCheck("Embed subtitles", prefs.getBoolean("ytdlp_subs", true))
        val chapters = styledCheck("Embed chapters", prefs.getBoolean("ytdlp_chapters", true))
        val thumb = styledCheck("Embed thumbnail", prefs.getBoolean("ytdlp_thumb", true))
        col.addView(subs, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })
        col.addView(chapters)
        col.addView(thumb)
        col.addView(TextView(ctx).apply {
            text = AppI18n.t("Only download videos you're allowed to keep (your own uploads, or what the channel permits).")
            textSize = 12.5f
            setTextColor(pal.muted)
            setLineSpacing(0f, 1.2f)
            setPadding(0, px(12), 0, px(4))
        })
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
        }
        AlertDialog.Builder(ctx)
            .setTitle("Download · $title")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Download") { _, _ ->
                val choice = choices[(choiceGroup.checkedRadioButtonId - 1000).coerceIn(0, choices.size - 1)]
                val container = YtDlp.Container.entries[(containerGroup.checkedRadioButtonId - 2000).coerceIn(0, 1)]
                prefs.edit().putString("ytdlp_choice", choice.name).putString("ytdlp_container", container.name)
                    .putBoolean("ytdlp_subs", subs.isChecked).putBoolean("ytdlp_chapters", chapters.isChecked)
                    .putBoolean("ytdlp_thumb", thumb.isChecked).apply()
                val langs = listOf(Locale.getDefault().language, "en").filter { it.isNotBlank() }.distinct().joinToString(",")
                val opts = YtDlp.optionsFor(choice, container, subs.isChecked, chapters.isChecked, thumb.isChecked, langs)
                val sub = listOf(subtitle, choice.label).filter { it.isNotBlank() }.joinToString(" · ")
                val err = Downloads.enqueueYtDlp(ctx, title, sub, source, pageUrl, opts)
                Toast.makeText(ctx, err ?: "Added to Downloads", Toast.LENGTH_SHORT).show()
                if (err == null) NotificationAsk.once(ctx, "dl_notify_asked")
            }
            .show()
    }
}
