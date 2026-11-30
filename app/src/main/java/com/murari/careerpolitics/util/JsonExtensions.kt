package com.murari.careerpolitics.util

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Like [JSONObject.optString], but `null` when the key is missing or JSON `null`. */
fun JSONObject.optStringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name)

/** Parses this string as a JSON object, or `null` if it isn't one. */
fun String.toJsonObjectOrNull(): JSONObject? =
    try {
        JSONObject(this)
    } catch (e: JSONException) {
        null
    }

/** Parses this string as a JSON array, or `null` if it isn't one. */
fun String.toJsonArrayOrNull(): JSONArray? =
    try {
        JSONArray(this)
    } catch (e: JSONException) {
        null
    }