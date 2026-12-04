package com.murari.careerpolitics.util

import org.json.JSONException
import org.json.JSONObject

/**
 * Someone just turned on alerts for a tag on the site ("Get alerts for #bpsc" on a job or mock test page): the bridge
 * message `notificationPermissionMessage` with `{"kind": "jobs" | "mock_tests", "tag": "bpsc"}`. The app then asks for
 * Android's notification permission, so the alerts they asked for can actually arrive.
 */
data class AlertPermissionRequest(val kind: Kind, val tag: String?) {

    enum class Kind { JOBS, MOCK_TESTS }

    companion object {
        private val TAG_FORMAT = Regex("^[\\p{L}\\p{N}_]{1,40}$")

        /** The bridge message's JSON, or null when it isn't one of ours. */
        fun parse(json: String): AlertPermissionRequest? = try {
            val data = JSONObject(json)
            val kind = when (data.optString("kind")) {
                "jobs" -> Kind.JOBS
                "mock_tests" -> Kind.MOCK_TESTS
                else -> null
            }
            // Shown in the dialog: only a plain tag name, never markup from the page
            kind?.let { AlertPermissionRequest(it, data.optString("tag").takeIf(TAG_FORMAT::matches)) }
        } catch (_: JSONException) {
            null
        }
    }
}
