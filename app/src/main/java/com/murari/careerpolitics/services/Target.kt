package com.murari.careerpolitics.services

import com.murari.careerpolitics.util.optStringOrNull
import org.json.JSONObject

data class Target(
    val id: String,
    val type: String,
    val title: String?,
    val url: String?
) {
    companion object {
        /** @return `null` if [json] is null or is missing `id` or `type`. */
        fun fromJson(json: JSONObject?): Target? {
            if (json == null) return null

            return Target(
                id = json.optStringOrNull("id") ?: return null,
                type = json.optStringOrNull("type") ?: return null,
                title = json.optStringOrNull("title"),
                url = json.optStringOrNull("url")
            )
        }
    }
}