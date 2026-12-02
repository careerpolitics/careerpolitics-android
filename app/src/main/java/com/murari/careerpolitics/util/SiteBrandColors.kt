package com.murari.careerpolitics.util

import android.content.Context

/**
 * The site's branded button colours (its Create account button: admin brand colour and the text
 * colour that goes with it), read from the site's pages so the app's buttons match. Kept per site
 * theme, light and dark.
 */
object SiteBrandColors {

    data class Colors(val background: Int, val content: Int)

    fun cached(context: Context, dark: Boolean): Colors? =
        AppPreferences.siteBrandColors(context, dark)?.let(::parse)

    /** Saves [value] as read by WebViewManager.readSiteBrandColors, if it's usable. */
    fun save(context: Context, dark: Boolean, value: String) {
        if (parse(value) != null) AppPreferences.setSiteBrandColors(context, dark, value)
    }

    /** `background|text` CSS colours, e.g. `rgb(59, 73, 223)|rgb(255, 255, 255)`. */
    internal fun parse(value: String): Colors? {
        val parts = value.split('|')
        if (parts.size != 2) return null
        val background = parseCssColor(parts[0]) ?: return null
        val content = parseCssColor(parts[1]) ?: return null
        return if (background == content) null else Colors(background, content)
    }

    private val RGB = Regex("""^rgba?\(\s*(\d{1,3})[\s,]+(\d{1,3})[\s,]+(\d{1,3})\s*(?:[,/]\s*([\d.]+%?)\s*)?\)$""")

    /** An opaque `rgb()` / `rgba()` colour (what getComputedStyle returns) as ARGB, else `null`. */
    internal fun parseCssColor(css: String): Int? {
        val match = RGB.matchEntire(css.trim().lowercase()) ?: return null
        val (r, g, b) = match.destructured.toList().take(3).map { it.toInt() }
        if (r > 255 || g > 255 || b > 255) return null
        // Transparent or see-through: the site's styles hadn't loaded, nothing to match
        match.groupValues[4].takeIf { it.isNotEmpty() }?.let { alpha ->
            val opaque = if (alpha.endsWith("%")) alpha.dropLast(1).toDoubleOrNull() == 100.0 else alpha.toDoubleOrNull() == 1.0
            if (!opaque) return null
        }
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}