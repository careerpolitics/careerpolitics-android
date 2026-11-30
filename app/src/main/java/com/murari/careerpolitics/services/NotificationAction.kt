package com.murari.careerpolitics.services

import com.murari.careerpolitics.util.optStringOrNull
import org.json.JSONObject

data class NotificationAction(
    val id: String,
    val label: String,
    val type: String,
    val icon: String? = null
) {
    companion object {
        /** @return `null` if `id`, `label` or `type` is missing. */
        fun fromJson(json: JSONObject): NotificationAction? {
            return NotificationAction(
                id = json.optStringOrNull("id") ?: return null,
                label = json.optStringOrNull("label") ?: return null,
                type = json.optStringOrNull("type") ?: return null,
                icon = json.optStringOrNull("icon")
            )
        }
    }
}