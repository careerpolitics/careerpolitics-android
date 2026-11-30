package com.murari.careerpolitics.services

import com.murari.careerpolitics.util.toJsonArrayOrNull
import com.murari.careerpolitics.util.toJsonObjectOrNull

data class NotificationData(
    val notificationType: String,
    val category: NotificationCategory,
    val priority: String,
    val title: String,
    val body: String,
    val actor: Actor?,
    val target: Target?,
    val actionContext: String?,
    val groupKey: String?,
    val color: String?,
    val actions: List<NotificationAction>,
    val url: String?,
    val notificationId: String?
) {
    companion object {

        fun fromDataPayload(data: Map<String, String>?): NotificationData? {
            if (data.isNullOrEmpty()) return null

            // -------------------------
            // Core fields
            // -------------------------
            val notificationType = data["notification_type"] ?: "default"
            // The platform's `channel` names match our channel ids; fall back to the type/category
            val category = listOf(data["channel"], notificationType, data["category"])
                .map(NotificationCategory::fromString)
                .firstOrNull { it != NotificationCategory.DEFAULT }
                ?: NotificationCategory.DEFAULT

            val priority = data["priority"] ?: "normal"
            val title = data["title"].orEmpty()
            val body = data["body"].orEmpty()

            val groupKey = data["group_key"]
            val color = data["color"]
            val url = data["url"]
            val notificationId = data["notification_id"]

            // -------------------------
            // Actor / Target / Actions (malformed JSON → null / skipped)
            // -------------------------
            val actor = data["actor"]?.toJsonObjectOrNull()?.let(Actor::fromJson)
            val target = data["target"]?.toJsonObjectOrNull()?.let(Target::fromJson)
            val actions = data["actions"]?.toJsonArrayOrNull()?.let { array ->
                (0 until array.length()).mapNotNull { i ->
                    array.optJSONObject(i)?.let(NotificationAction::fromJson)
                }
            }.orEmpty()

            return NotificationData(
                notificationType = notificationType,
                category = category,
                priority = priority,
                title = title,
                body = body,
                actor = actor,
                target = target,
                actionContext = data["action_context"],
                groupKey = groupKey,
                color = color,
                actions = actions,
                url = url,
                notificationId = notificationId
            )
        }
    }
}