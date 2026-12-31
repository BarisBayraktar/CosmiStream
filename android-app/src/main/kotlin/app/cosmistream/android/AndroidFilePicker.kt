package app.cosmistream.android

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Built-in, theme-aware, touch & D-pad friendly Android file picker used automatically whenever
 * the device has no local/system file picker (e.g. Android TV boxes, stripped AOSP builds, or
 * devices where `ACTION_OPEN_DOCUMENT` / `ACTION_GET_CONTENT` / `ACTION_CREATE_DOCUMENT` has
 * no handler or only resolves to Android TV's stub activity).
 *
 * Handles Android 7–15+ storage permissions gracefully on demand (only when this fallback picker
 * is actually opened) and merges MediaStore entries when direct directory listing is restricted
 * by Scoped Storage so files in `Download/`, `Movies/`, `Pictures/` and USB drives are visible.
 */
internal object AndroidFilePicker {

    const val REQ_STORAGE_PERMISSION = 4721

    @Volatile
    private var activeRefresh: (() -> Unit)? = null

    /** Call from Activity.onRequestPermissionsResult so an open picker refreshes immediately. */
    fun notifyPermissionsResult() {
        activeRefresh?.invoke()
    }

    data class Colors(
        val bg: Int,
        val surface: Int,
        val accent: Int,
        val onAccent: Int,
        val text: Int,
        val muted: Int,
        val outline: Int
    ) {
        companion object {
            fun defaultDark(): Colors = Colors(
                bg = Color.parseColor("#0B0D14"),
                surface = Color.parseColor("#161A26"),
                accent = Color.parseColor("#E5B84B"),
                onAccent = Color.parseColor("#121212"),
                text = Color.parseColor("#F5F7FA"),
                muted = Color.parseColor("#9BA3B4"),
                outline = Color.parseColor("#2B3144")
            )
        }
    }

    private data class Place(
        val label: String,
        val dir: File?,
        val mediaStoreKind: MediaKind? = null
    )

    private enum class MediaKind { VIDEOS, IMAGES, DOWNLOADS }

    private enum class Mode { OPEN_FILE, SAVE_FILE }

    /** True if the device has a real (non-stub) activity for ACTION_OPEN_DOCUMENT. */
    fun hasSystemOpenDocument(ctx: Context, mimeTypes: Array<String>): Boolean {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (mimeTypes.size == 1) mimeTypes[0] else "*/*"
            if (mimeTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        }
        return resolvesToRealPicker(ctx, intent)
    }

    /** True if the device has a real (non-stub) activity for ACTION_GET_CONTENT. */
    fun hasSystemGetContent(ctx: Context, mimeType: String): Boolean {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
        }
        return resolvesToRealPicker(ctx, intent)
    }

    /** True if the device has a real (non-stub) activity for ACTION_CREATE_DOCUMENT. */
    fun hasSystemCreateDocument(ctx: Context, mimeType: String, suggestedName: String): Boolean {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, suggestedName)
        }
        return resolvesToRealPicker(ctx, intent)
    }

    private fun resolvesToRealPicker(ctx: Context, intent: Intent): Boolean {
        val resolved = runCatching { ctx.packageManager.resolveActivity(intent, 0) }.getOrNull() ?: return false
        val ai = resolved.activityInfo ?: return false
        return !AndroidFilePickerCore.isStubPickerComponent(ai.packageName, ai.name)
    }

    /** True when the app can read shared storage folders (Download, Movies, USB, etc.). */
    fun hasFullStorageAccess(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BuildConfig.TV_BUILD && Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun hasMediaPermission(ctx: Context, isVideo: Boolean, isImage: Boolean): Boolean {
        if (hasFullStorageAccess(ctx)) return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when {
                isVideo -> ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                isImage -> ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                else -> false
            }
        } else {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStorageAccess(activity: Activity, isVideo: Boolean, isImage: Boolean) {
        // Phones don't ask for all-files access: they have the system's file picker.
        if (BuildConfig.TV_BUILD && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11+ (API 30+): All Files Access is required to see arbitrary files (.zip, .m3u, .xml, .json, .mkv, .srt) in Download/.
            val pkgUri = Uri.parse("package:${activity.packageName}")
            val launched = runCatching {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri))
                true
            }.getOrElse {
                runCatching {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    true
                }.getOrElse {
                    runCatching {
                        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
                        true
                    }.getOrDefault(false)
                }
            }
            if (!launched) {
                // Fall back to runtime media/storage permission if the TV ROM stripped the Settings screen.
                requestRuntimeStoragePermission(activity, isVideo, isImage)
            } else {
                Toast.makeText(
                    activity,
                    "Allow CosmiStream file access, then press Back to return here",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            requestRuntimeStoragePermission(activity, isVideo, isImage)
        }
    }

    private fun requestRuntimeStoragePermission(activity: Activity, isVideo: Boolean, isImage: Boolean) {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val p = ArrayList<String>()
            if (isVideo || !isImage) p += Manifest.permission.READ_MEDIA_VIDEO
            if (isImage || !isVideo) p += Manifest.permission.READ_MEDIA_IMAGES
            p.toTypedArray()
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        ActivityCompat.requestPermissions(activity, perms, REQ_STORAGE_PERMISSION)
    }

    fun showOpenFile(
        activity: Activity,
        title: String,
        mimeTypes: Array<String>,
        colors: Colors = Colors.defaultDark(),
        extraExtensions: Set<String> = emptySet(),
        onPicked: (Uri) -> Unit
    ) {
        val exts = LinkedHashSet<String>().apply {
            addAll(AndroidFilePickerCore.extensionsForMimeTypes(mimeTypes))
            addAll(extraExtensions)
        }
        showDialog(activity, title, Mode.OPEN_FILE, mimeTypes, exts, null, colors, onPicked)
    }

    fun showSaveFile(
        activity: Activity,
        title: String,
        suggestedName: String,
        colors: Colors = Colors.defaultDark(),
        onPicked: (Uri) -> Unit
    ) {
        showDialog(activity, title, Mode.SAVE_FILE, arrayOf("*/*"), emptySet(), suggestedName, colors, onPicked)
    }

    private fun showDialog(
        activity: Activity,
        title: String,
        mode: Mode,
        mimeTypes: Array<String>,
        extensions: Set<String>,
        suggestedName: String?,
        colors: Colors,
        onPicked: (Uri) -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val tfReg = Typeface.create("sans-serif", Typeface.NORMAL)
        val tfBold = Typeface.create("sans-serif", Typeface.BOLD)
        val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

        val isVideo = mimeTypes.any { it.startsWith("video/", true) || it.contains("matroska", true) }
        val isImage = mimeTypes.any { it.startsWith("image/", true) }

        fun rounded(fill: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(radiusDp).toFloat()
                setColor(fill)
                if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
            }

        fun focusableBg(fill: Int, radiusDp: Int, borderColor: Int? = null): android.graphics.drawable.Drawable {
            val sld = StateListDrawable().apply {
                // TV: the fill alone says where focus is, no ring.
                addState(intArrayOf(android.R.attr.state_focused),
                    if (BuildConfig.TV_BUILD) rounded(blend(fill, colors.accent, 0.5f), radiusDp)
                    else rounded(blend(fill, colors.accent, 0.28f), radiusDp, Color.WHITE, 3))
                addState(intArrayOf(android.R.attr.state_selected), rounded(blend(fill, colors.accent, 0.18f), radiusDp, colors.accent, 2))
                addState(intArrayOf(), rounded(fill, radiusDp, borderColor, 1))
            }
            return RippleDrawable(ColorStateList.valueOf(withAlpha(colors.text, 44)), sld, rounded(Color.WHITE, radiusDp))
        }

        val places = buildPlaces(activity, mimeTypes, mode)
        // Default to Downloads when opening files (most common place on Android TV boxes), else first readable place.
        val downloadsPlace = places.firstOrNull { it.label == AppI18n.t("Downloads") }
        var activePlace: Place = when {
            mode == Mode.OPEN_FILE && downloadsPlace != null -> downloadsPlace
            else -> places.firstOrNull { it.dir?.canRead() == true } ?: places.first()
        }
        var currentDir: File? = activePlace.dir
        var filterActive = extensions.isNotEmpty()
        var showHidden = false
        var query = ""

        val dlg = Dialog(activity)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(colors.bg, 18, colors.outline, 1)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }

        // Header row
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(activity).apply {
            text = title
            setTextColor(colors.text)
            textSize = 19f
            typeface = tfBold
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val closeBtn = makeChip(activity, AppI18n.t("Close"), colors, dp(10), focusableBg(colors.surface, 999, colors.outline)) {
            dlg.dismiss()
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(closeBtn)
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Places chips bar
        val placesScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val placesRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(8))
        }
        placesScroll.addView(placesRow)
        root.addView(placesScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Permission banner (shown automatically whenever shared storage permission is missing)
        val permBanner = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(blend(colors.surface, colors.accent, 0.16f), 12, colors.accent, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
        }
        val permText = TextView(activity).apply {
            text = "Storage permission is needed to see files in Downloads & USB storage."
            setTextColor(colors.text)
            textSize = 13f
            typeface = tfReg
        }
        val permBtn = TextView(activity).apply {
            text = "Grant access"
            setTextColor(colors.onAccent)
            textSize = 13f
            typeface = tfBold
            isFocusable = true
            isClickable = true
            background = focusableBg(colors.accent, 999)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { requestStorageAccess(activity, isVideo, isImage) }
        }
        permBanner.addView(permText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        permBanner.addView(permBtn)
        root.addView(permBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        // Controls row: Up, Filter toggle, + Folder (in Save mode)
        val navRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(8))
        }
        val pathLabel = TextView(activity).apply {
            setTextColor(colors.muted)
            textSize = 12.5f
            typeface = tfReg
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(dp(8), 0, dp(8), 0)
        }

        val listContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val listScroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
            addView(listContainer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        lateinit var refresh: () -> Unit

        val upBtn = makeChip(activity, "↑ ${AppI18n.t("Up")}", colors, dp(10), focusableBg(colors.surface, 999, colors.outline)) {
            val dir = currentDir
            val parent = dir?.parentFile
            if (parent != null && parent.canRead()) {
                currentDir = parent
                refresh()
            } else {
                Toast.makeText(activity, AppI18n.t("Can't go higher"), Toast.LENGTH_SHORT).show()
            }
        }
        navRow.addView(upBtn)
        navRow.addView(pathLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        var filterBtn: TextView? = null
        if (extensions.isNotEmpty() && mode == Mode.OPEN_FILE) {
            val btn = makeChip(activity, AppI18n.t("Filtered"), colors, dp(10), focusableBg(colors.surface, 999, colors.outline)) {
                filterActive = !filterActive
                refresh()
            }
            filterBtn = btn
            navRow.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6)
            })
        }

        if (mode == Mode.SAVE_FILE) {
            val newDirBtn = makeChip(activity, "+ ${AppI18n.t("Folder")}", colors, dp(10), focusableBg(colors.surface, 999, colors.outline)) {
                val dir = currentDir ?: return@makeChip
                val input = EditText(activity).apply {
                    hint = AppI18n.t("New folder name")
                    setTextColor(colors.text)
                    setHintTextColor(colors.muted)
                    textSize = 15f
                    setSingleLine(true)
                    background = rounded(colors.bg, 12, colors.outline, dp(1))
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                }
                val box = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(22), dp(14), dp(22), dp(14))
                    addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
                AlertDialog.Builder(activity)
                    .setTitle("New folder")
                    .setView(box)
                    .setPositiveButton("Create") { _, _ ->
                        val safe = AndroidFilePickerCore.sanitizeFileName(input.text.toString(), "")
                        if (safe.isNotEmpty()) {
                            val sub = File(dir, safe)
                            if (sub.mkdirs() || sub.isDirectory) {
                                currentDir = sub
                                refresh()
                            } else {
                                Toast.makeText(activity, AppI18n.t("Couldn't create folder"), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            navRow.addView(newDirBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6)
            })
        }
        root.addView(navRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Search filter field
        val searchBox = EditText(activity).apply {
            hint = AppI18n.t("Filter files…")
            setTextColor(colors.text)
            setHintTextColor(colors.muted)
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = focusableBg(colors.surface, 12, colors.outline)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString().orEmpty()
                    refresh()
                }
            })
        }
        root.addView(searchBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        // File list scroll area
        val listWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(colors.surface, 14, colors.outline, 1)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        root.addView(listWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Save footer (for Mode.SAVE_FILE)
        var nameInput: EditText? = null
        if (mode == Mode.SAVE_FILE) {
            val saveRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, 0)
            }
            val edit = EditText(activity).apply {
                setText(AndroidFilePickerCore.sanitizeFileName(suggestedName, "export.json"))
                hint = AppI18n.t("File name")
                setTextColor(colors.text)
                setHintTextColor(colors.muted)
                textSize = 14.5f
                setSingleLine(true)
                background = focusableBg(colors.surface, 12, colors.outline)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            nameInput = edit
            val saveBtn = TextView(activity).apply {
                text = AppI18n.t("Save")
                setTextColor(colors.onAccent)
                textSize = 14.5f
                typeface = tfBold
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                background = focusableBg(colors.accent, 999)
                setPadding(dp(20), dp(10), dp(20), dp(10))
                setOnClickListener {
                    val dir = currentDir
                    if (dir == null) {
                        Toast.makeText(activity, AppI18n.t("Choose a folder first"), Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    if (!dir.exists()) dir.mkdirs()
                    if (!dir.canWrite()) {
                        Toast.makeText(activity, AppI18n.t("This folder is read-only. Pick App Files or Downloads."), Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                    val safe = AndroidFilePickerCore.sanitizeFileName(edit.text.toString(), suggestedName ?: "export.json")
                    val target = File(dir, safe)
                    dlg.dismiss()
                    onPicked(Uri.fromFile(target))
                }
            }
            saveRow.addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
            saveRow.addView(saveBtn)
            root.addView(saveRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun rebuildPlaces() {
            placesRow.removeAllViews()
            for (p in places) {
                val active = p === activePlace
                val bg = if (active) focusableBg(colors.accent, 999) else focusableBg(colors.surface, 999, colors.outline)
                val chip = TextView(activity).apply {
                    text = p.label
                    setTextColor(if (active) colors.onAccent else colors.text)
                    textSize = 13f
                    typeface = tfBold
                    isFocusable = true
                    isClickable = true
                    background = bg
                    setPadding(dp(14), dp(7), dp(14), dp(7))
                    setOnClickListener {
                        activePlace = p
                        currentDir = p.dir
                        refresh()
                    }
                }
                placesRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                })
            }
        }

        fun isAppPrivateDir(dir: File?): Boolean {
            if (dir == null) return false
            val p = dir.absolutePath
            val ext = activity.getExternalFilesDir(null)?.absolutePath
            return p.startsWith(activity.filesDir.absolutePath) || (ext != null && p.startsWith(ext))
        }

        refresh = {
            rebuildPlaces()
            filterBtn?.text = if (filterActive) AppI18n.t("Filtered") else AppI18n.t("All files")
            listContainer.removeAllViews()

            val fullAccess = hasFullStorageAccess(activity)
            val needsPerm = !fullAccess && !isAppPrivateDir(currentDir)
            permBanner.visibility = if (needsPerm) View.VISIBLE else View.GONE

            val mediaKind = activePlace.mediaStoreKind
            if (mediaKind != null && currentDir == null) {
                pathLabel.text = activePlace.label
                upBtn.visibility = View.GONE
                val items = queryMediaStore(activity, mediaKind, extensions, filterActive, query, folderPrefix = null)
                if (items.isEmpty()) {
                    listContainer.addView(emptyMsg(activity, AppI18n.t("No matching files found here"), colors, dp(24)))
                } else {
                    for (entry in items) {
                        listContainer.addView(buildRow(activity, entry, colors, dateFmt, tfBold, tfReg, focusableBg(Color.TRANSPARENT, 10)) {
                            dlg.dismiss()
                            onPicked(Uri.parse(entry.pathOrUri))
                        })
                    }
                }
            } else {
                val dir = currentDir ?: activity.getExternalFilesDir(null) ?: activity.filesDir
                currentDir = dir
                pathLabel.text = dir.absolutePath
                upBtn.visibility = if (dir.parentFile?.canRead() == true) View.VISIBLE else View.GONE

                val rawFiles = runCatching { dir.listFiles() }.getOrNull()
                val seenNames = HashSet<String>()
                val merged = ArrayList<AndroidFilePickerCore.FileEntry>()
                var hiddenByFilterCount = 0

                if (rawFiles != null) {
                    for (f in rawFiles) {
                        if (!showHidden && f.name.startsWith(".")) continue
                        val matches = AndroidFilePickerCore.matchesFilter(
                            name = f.name,
                            isDirectory = f.isDirectory,
                            extensions = extensions,
                            filterActive = filterActive && mode == Mode.OPEN_FILE,
                            query = query,
                            showHidden = showHidden
                        )
                        if (matches) {
                            seenNames.add(f.name.lowercase(Locale.ROOT))
                            merged += AndroidFilePickerCore.FileEntry(
                                name = f.name,
                                isDirectory = f.isDirectory,
                                sizeBytes = if (f.isDirectory) -1L else f.length(),
                                modifiedMs = f.lastModified(),
                                pathOrUri = f.absolutePath
                            )
                        } else if (!f.isDirectory && filterActive && query.isBlank()) {
                            hiddenByFilterCount++
                        }
                    }
                }

                // Under Scoped Storage (Android 11+) without full file access, File.listFiles() on Download/Movies/Pictures
                // hides files created by other apps. Merge MediaStore entries for this folder so they still appear!
                if (mode == Mode.OPEN_FILE && !fullAccess && !isAppPrivateDir(dir)) {
                    val folderKind = mediaKindForDir(dir, isVideo, isImage)
                    if (folderKind != null) {
                        val msItems = queryMediaStore(activity, folderKind, extensions, filterActive, query, folderPrefix = dir.name)
                        for (e in msItems) {
                            if (seenNames.add(e.name.lowercase(Locale.ROOT))) {
                                merged += e
                            }
                        }
                    }
                }

                val sorted = AndroidFilePickerCore.sortEntries(merged)
                if (sorted.isEmpty()) {
                    val msg = when {
                        hiddenByFilterCount > 0 -> "No matching files ($hiddenByFilterCount other file(s) hidden by filter)"
                        !fullAccess && !isAppPrivateDir(dir) ->
                            "Android hides files in ${dir.name} until storage access is granted. Tap \"Grant access\" above."
                        else -> AppI18n.t("No files found")
                    }
                    listContainer.addView(emptyMsg(activity, msg, colors, dp(20)))
                    if (hiddenByFilterCount > 0 && filterActive) {
                        val showAllBtn = makeChip(activity, AppI18n.t("All files"), colors, dp(16), focusableBg(colors.accent, 999)) {
                            filterActive = false
                            refresh()
                        }.apply { setTextColor(colors.onAccent) }
                        val wrap = LinearLayout(activity).apply {
                            gravity = Gravity.CENTER
                            setPadding(0, 0, 0, dp(16))
                            addView(showAllBtn)
                        }
                        listContainer.addView(wrap)
                    }
                } else {
                    for (entry in sorted) {
                        listContainer.addView(buildRow(activity, entry, colors, dateFmt, tfBold, tfReg, focusableBg(Color.TRANSPARENT, 10)) {
                            if (entry.pathOrUri.startsWith("content://")) {
                                dlg.dismiss()
                                onPicked(Uri.parse(entry.pathOrUri))
                            } else {
                                val f = File(entry.pathOrUri)
                                if (f.isDirectory) {
                                    currentDir = f
                                    query = ""
                                    searchBox.setText("")
                                    refresh()
                                } else if (mode == Mode.SAVE_FILE) {
                                    nameInput?.setText(f.name)
                                } else {
                                    dlg.dismiss()
                                    onPicked(Uri.fromFile(f))
                                }
                            }
                        })
                    }
                }
            }
            listScroll.scrollTo(0, 0)
        }

        // Automatically refresh when returning from Android Settings ("All files access") or runtime permission prompt.
        root.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
            if (hasFocus && dlg.isShowing) root.post { if (dlg.isShowing) refresh() }
        }
        activeRefresh = { root.post { if (dlg.isShowing) refresh() } }
        dlg.setOnDismissListener { activeRefresh = null }

        dlg.setContentView(root)
        dlg.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                val parent = currentDir?.parentFile
                if (parent != null && parent.canRead() && currentDir != activePlace.dir) {
                    currentDir = parent
                    refresh()
                    return@setOnKeyListener true
                }
            }
            false
        }

        val dm = activity.resources.displayMetrics
        val dialogW = (dm.widthPixels * 0.92f).toInt().coerceAtMost(dp(720))
        val dialogH = (dm.heightPixels * 0.84f).toInt().coerceAtMost(dp(640))
        dlg.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(dialogW, dialogH)
        }

        refresh()
        dlg.show()

        // On Android 7-10 (API 24-29), prompt immediately for READ_EXTERNAL_STORAGE once if not yet granted.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && !hasFullStorageAccess(activity)) {
            requestRuntimeStoragePermission(activity, isVideo, isImage)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (isVideo || isImage) && !hasMediaPermission(activity, isVideo, isImage)) {
            requestRuntimeStoragePermission(activity, isVideo, isImage)
        }
    }

    private fun mediaKindForDir(dir: File, isVideo: Boolean, isImage: Boolean): MediaKind? {
        val n = dir.name.lowercase(Locale.ROOT)
        return when {
            n == "download" || n == "downloads" -> when {
                isVideo -> MediaKind.VIDEOS
                isImage -> MediaKind.IMAGES
                else -> MediaKind.DOWNLOADS
            }
            n == "movies" || n == "video" || n == "videos" -> MediaKind.VIDEOS
            n == "pictures" || n == "dcim" -> MediaKind.IMAGES
            else -> null
        }
    }

    private fun buildPlaces(ctx: Context, mimeTypes: Array<String>, mode: Mode): List<Place> {
        val out = ArrayList<Place>()
        val seen = HashSet<String>()
        fun addDir(label: String, dir: File?) {
            if (dir == null) return
            val path = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (seen.add(path)) out += Place(label, dir)
        }

        val isVideo = mimeTypes.any { it.startsWith("video/", true) || it.contains("matroska", true) }
        val isImage = mimeTypes.any { it.startsWith("image/", true) }

        @Suppress("DEPRECATION")
        val dl = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
        addDir(AppI18n.t("Downloads"), dl)

        if (isVideo) {
            @Suppress("DEPRECATION")
            val movies = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES) }.getOrNull()
            addDir(AppI18n.t("Movies"), movies)
        }
        if (isImage) {
            @Suppress("DEPRECATION")
            val pics = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES) }.getOrNull()
            addDir(AppI18n.t("Pictures"), pics)
        }

        @Suppress("DEPRECATION")
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        addDir(AppI18n.t("Internal Storage"), extRoot)

        // Discover removable USB / SD card roots (especially useful on Android TV boxes).
        runCatching {
            val dirs = ctx.getExternalFilesDirs(null)
            var usbIdx = 1
            for (d in dirs) {
                val p = d?.absolutePath ?: continue
                val marker = "/Android/data/"
                val idx = p.indexOf(marker)
                if (idx > 0) {
                    val volRoot = File(p.substring(0, idx))
                    if (volRoot.exists()) {
                        val name = volRoot.name
                        if (name != "0" && !volRoot.absolutePath.contains("/emulated/")) {
                            addDir("${AppI18n.t("USB / SD")} $usbIdx", volRoot)
                            usbIdx++
                        }
                    }
                }
            }
        }

        if (mode == Mode.OPEN_FILE) {
            if (isVideo) out += Place(AppI18n.t("Device Videos"), null, MediaKind.VIDEOS)
            else if (isImage) out += Place(AppI18n.t("Device Photos"), null, MediaKind.IMAGES)
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                out += Place(AppI18n.t("Device Downloads"), null, MediaKind.DOWNLOADS)
            }
        }

        val appExt = ctx.getExternalFilesDir(null)
        if (appExt != null) {
            appExt.mkdirs()
            addDir(AppI18n.t("App Files"), appExt)
            val backups = File(appExt, "backups")
            if (backups.exists() || mode == Mode.SAVE_FILE) {
                if (mode == Mode.SAVE_FILE) backups.mkdirs()
                addDir(AppI18n.t("Backups"), backups)
            }
        }

        addDir(AppI18n.t("App Private"), ctx.filesDir)
        return out
    }

    private fun queryMediaStore(
        ctx: Context,
        kind: MediaKind,
        extensions: Set<String>,
        filterActive: Boolean,
        query: String,
        folderPrefix: String?
    ): List<AndroidFilePickerCore.FileEntry> {
        val collection: Uri = when (kind) {
            MediaKind.VIDEOS -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            MediaKind.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            MediaKind.DOWNLOADS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Files.getContentUri("external")
            }
        }
        val cols = ArrayList<String>().apply {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
            }
        }
        val out = ArrayList<AndroidFilePickerCore.FileEntry>()
        runCatching {
            ctx.contentResolver.query(
                collection,
                cols.toTypedArray(),
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val modCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                var count = 0
                while (c.moveToNext() && count < 400) {
                    val name = c.getString(nameCol) ?: continue
                    if (folderPrefix != null && relCol >= 0) {
                        val rel = c.getString(relCol).orEmpty()
                        if (!rel.startsWith(folderPrefix, ignoreCase = true)) continue
                    }
                    if (!AndroidFilePickerCore.matchesFilter(name, false, extensions, filterActive, query, showHidden = false)) {
                        continue
                    }
                    val id = c.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    out += AndroidFilePickerCore.FileEntry(
                        name = name,
                        isDirectory = false,
                        sizeBytes = c.getLong(sizeCol),
                        modifiedMs = c.getLong(modCol) * 1000L,
                        pathOrUri = uri.toString()
                    )
                    count++
                }
            }
        }
        return out
    }

    private fun makeChip(
        ctx: Context,
        label: String,
        colors: Colors,
        padH: Int,
        bg: android.graphics.drawable.Drawable,
        onClick: () -> Unit
    ): TextView = TextView(ctx).apply {
        val d = ctx.resources.displayMetrics.density
        text = label
        setTextColor(colors.text)
        textSize = 13f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        isFocusable = true
        isClickable = true
        background = bg
        setPadding(padH, (7 * d).toInt(), padH, (7 * d).toInt())
        setOnClickListener { onClick() }
    }

    private fun emptyMsg(ctx: Context, msg: String, colors: Colors, pad: Int): TextView = TextView(ctx).apply {
        text = msg
        setTextColor(colors.muted)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(pad, pad, pad, pad)
    }

    private fun buildRow(
        ctx: Context,
        entry: AndroidFilePickerCore.FileEntry,
        colors: Colors,
        dateFmt: SimpleDateFormat,
        tfBold: Typeface,
        tfReg: Typeface,
        bg: android.graphics.drawable.Drawable,
        onClick: () -> Unit
    ): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            background = bg
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { onClick() }
        }
        val badge = TextView(ctx).apply {
            text = if (entry.isDirectory) "📁" else "📄"
            textSize = 16f
            setPadding(0, 0, dp(10), 0)
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(ctx).apply {
            text = entry.name
            setTextColor(colors.text)
            textSize = 14.5f
            typeface = if (entry.isDirectory) tfBold else tfReg
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        val metaParts = ArrayList<String>()
        if (entry.isDirectory) metaParts += AppI18n.t("Folder")
        else if (entry.sizeBytes >= 0) metaParts += AndroidFilePickerCore.formatSize(entry.sizeBytes)
        if (entry.modifiedMs > 0) metaParts += dateFmt.format(Date(entry.modifiedMs))
        if (metaParts.isNotEmpty()) {
            col.addView(TextView(ctx).apply {
                text = metaParts.joinToString(" · ")
                setTextColor(colors.muted)
                textSize = 12f
                typeface = tfReg
            })
        }
        row.addView(badge)
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun blend(a: Int, b: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(a) * inv + Color.red(b) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(a) * inv + Color.green(b) * ratio).toInt().coerceIn(0, 255)
        val bl = (Color.blue(a) * inv + Color.blue(b) * ratio).toInt().coerceIn(0, 255)
        return Color.argb(255, r, g, bl)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
