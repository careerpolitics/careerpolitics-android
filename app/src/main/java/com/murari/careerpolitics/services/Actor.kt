package com.murari.careerpolitics.services

import com.murari.careerpolitics.util.optStringOrNull
import org.json.JSONObject

data class Actor(
    val id: String,
    val username: String,
    val name: String,
    val avatarUrl: String? = null
) {
    companion object {
        /** @return `null` if [json] is null or has no `id`. */
        fun fromJson(json: JSONObject?): Actor? {
            if (json == null) return null

            return Actor(
                id = json.optStringOrNull("id") ?: return null,
                username = json.optString("username"),
                name = json.optString("name"),
                avatarUrl = json.optStringOrNull("avatar_url")
            )
        }
    }
}