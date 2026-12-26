package com.sahl.contacts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Collator

object SahlUnionApps {
    private const val ACTION = "com.sahl.action.UNION_APP"
    private const val SHORT_LABEL = "com.sahl.union.short_label"
    private const val ORDER = "com.sahl.union.order"

    private data class LegacyApp(val pkgs: List<String>, val label: Int, val order: Int, val repo: String)
    private val apps = listOf(
        LegacyApp(listOf("com.sahl.phone"), R.string.union_short_phone, 10, "SahlPhone"),
        LegacyApp(listOf("com.sahl.contacts"), R.string.union_short_contacts, 20, "SahlContacts"),
        LegacyApp(listOf("com.sahl.messages"), R.string.union_short_messages, 30, "SahlMessages"),
        LegacyApp(listOf("com.sahl.camera"), R.string.union_short_camera, 40, "SahlCamera"),
        LegacyApp(listOf("com.sahl.gallery"), R.string.union_short_gallery, 50, "SahlGallery"),
        LegacyApp(listOf("com.sahl.adhan"), R.string.union_short_adhan, 60, "SahlAdhan"),
        LegacyApp(listOf("com.sahl.tasks"), R.string.union_short_tasks, 70, "SahlTasks"),
        LegacyApp(listOf("com.sahl.voice"), R.string.union_short_voice, 80, "SahlVoice"),
        LegacyApp(listOf("com.sahl.tools"), R.string.union_short_tools, 90, "SahlTools"),
        LegacyApp(listOf("com.sahl.pdf", "com.aly.sahlpdf"), R.string.union_short_pdf, 100, "SahlPDF"),
        LegacyApp(listOf("com.sahl.files"), R.string.union_short_files, 110, "SahlFiles"),
        LegacyApp(listOf("com.sahl.qibla", "com.aly.trueqibla"), R.string.union_short_qibla, 120, "SahlQibla"),
        LegacyApp(listOf("com.aly.sahlsync"), R.string.union_short_sync, 130, "SahlSync"),
        LegacyApp(listOf("com.sahl.home"), R.string.union_short_theme, 140, "SahlHome")
    )

    internal data class Entry(val pkg: String, val label: String, val order: Int, val component: String? = null)
    internal fun ordered(entries: List<Entry>, self: String, locale: java.util.Locale): List<Entry> {
        val collator = Collator.getInstance(locale)
        return entries.filter { it.pkg != self }.sortedWith { a, b ->
            a.order.compareTo(b.order).takeIf { it != 0 }
                ?: collator.compare(a.label, b.label).takeIf { it != 0 }
                ?: a.pkg.compareTo(b.pkg).takeIf { it != 0 }
                ?: (a.component ?: "").compareTo(b.component ?: "")
        }.distinctBy { it.pkg }
    }

    @Suppress("DEPRECATION")
    internal fun discover(c: Context): List<Entry> {
        val pm = c.packageManager
        val intent = Intent(ACTION).addCategory(Intent.CATEGORY_DEFAULT)
        val flags = PackageManager.GET_META_DATA or PackageManager.MATCH_DEFAULT_ONLY
        val matches = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else pm.queryIntentActivities(intent, flags)
        val entries = matches.mapNotNull { match ->
            val ai = match.activityInfo ?: return@mapNotNull null
            if (!ai.enabled || !ai.exported || ai.packageName == c.packageName) return@mapNotNull null
            val legacy = apps.firstOrNull { ai.packageName in it.pkgs }
            val metadata = ai.metaData
            val labelId = metadata?.getInt(SHORT_LABEL, 0) ?: 0
            val label = if (labelId != 0) runCatching {
                val foreign = c.createPackageContext(ai.packageName, 0)
                val config = Configuration(foreign.resources.configuration).apply {
                    setLocales(c.resources.configuration.locales)
                }
                foreign.createConfigurationContext(config).getString(labelId)
            }.getOrNull() else null
            Entry(ai.packageName, label?.takeIf { it.isNotBlank() }
                ?: legacy?.let { c.getString(it.label) }
                ?: match.loadLabel(pm).toString(),
                metadata?.getInt(ORDER, legacy?.order ?: Int.MAX_VALUE) ?: legacy?.order ?: Int.MAX_VALUE,
                ai.name)
        }.toMutableList()
        for (app in apps) for (pkg in app.pkgs) {
            if (pkg == c.packageName || entries.any { it.pkg == pkg }) continue
            val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
            entries.add(Entry(pkg, c.getString(app.label), app.order, launch.component?.className))
        }
        return ordered(entries, c.packageName, c.resources.configuration.locales[0])
    }

    fun strip(c: Context, textColor: Int = c.getColor(R.color.sub), typeface: Typeface? = null): View {
        val pm = c.packageManager
        val density = c.resources.displayMetrics.density
        fun px(v: Float) = (v * density + 0.5f).toInt()
        val gold = Color.rgb(212, 163, 89)
        val installed = discover(c)
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(10f), 0, px(4f))
        }
        fun tile(label: String, icon: android.graphics.drawable.Drawable?, action: () -> Unit) {
            val item = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumWidth = px(72f)
                setPadding(px(6f), px(4f), px(6f), px(4f))
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener { action() }
                foreground = RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.ripple)), null,
                    GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = px(14f).toFloat() })
            }
            item.addView(ImageView(c).apply {
                background = GradientDrawable().apply {
                    setColor(Color.rgb(14, 77, 59))
                    cornerRadius = px(14f).toFloat()
                    setStroke(px(1.5f), gold)
                }
                setPadding(px(8f), px(8f), px(8f), px(8f))
                if (icon != null) setImageDrawable(icon) else {
                    setImageResource(android.R.drawable.stat_sys_download)
                    setColorFilter(gold)
                }
            }, LinearLayout.LayoutParams(px(56f), px(56f)))
            item.addView(TextView(c).apply {
                text = label
                textSize = 12f
                this.typeface = typeface
                setTextColor(textColor)
                gravity = Gravity.CENTER
                setPadding(0, px(4f), 0, 0)
            }, LinearLayout.LayoutParams(-2, -2))
            row.addView(item, LinearLayout.LayoutParams(-2, -2))
        }
        for (entry in installed) {
            val icon = runCatching { pm.getApplicationIcon(entry.pkg) }.getOrNull()
            tile(entry.label, icon) {
                runCatching {
                    val launch = entry.component?.let {
                        Intent(ACTION).addCategory(Intent.CATEGORY_DEFAULT).setComponent(ComponentName(entry.pkg, it))
                    } ?: pm.getLaunchIntentForPackage(entry.pkg)
                    launch?.let { c.startActivity(it) }
                }
            }
        }
        // Keep the existing release-download shortcuts for known, uninstalled apps.
        for (app in apps) {
            if (c.packageName in app.pkgs || installed.any { it.pkg in app.pkgs }) continue
            tile(c.getString(app.label), null) { openLatestApk(c, app) }
        }
        return HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun openLatestApk(c: Context, app: LegacyApp) {
        val appCtx = c.applicationContext
        Toast.makeText(
            appCtx,
            c.getString(R.string.union_downloading, c.getString(app.label)),
            Toast.LENGTH_SHORT
        ).show()

        Sahl.bg {
            val fallback = "https://github.com/AliSherif1309/${app.repo}/releases/latest"
            val target = try {
                val con = (URL("https://api.github.com/repos/AliSherif1309/${app.repo}/releases/latest").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("User-Agent", "SahlUnion")
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                if (con.responseCode in 200..299) {
                    val body = con.inputStream.bufferedReader().readText()
                    val assets = JSONObject(body).optJSONArray("assets")
                    var apkUrl: String? = null
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val a = assets.getJSONObject(i)
                            val name = a.optString("name", "")
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = a.optString("browser_download_url", "").takeIf { it.isNotEmpty() }
                                break
                            }
                        }
                    }
                    apkUrl ?: fallback
                } else fallback
            } catch (_: Exception) {
                fallback
            }

            Sahl.mainHandler.post {
                try {
                    appCtx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) { }
            }
        }
    }
}
