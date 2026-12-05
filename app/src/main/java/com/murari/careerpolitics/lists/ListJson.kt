package com.murari.careerpolitics.lists

import com.murari.careerpolitics.util.optStringOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

/**
 * Parses the site's `/api/app/…` JSON (plain JVM, unit-tested). Items without a title or a site path are skipped,
 * and only paths on the site (starting with one `/`) are kept: the list only ever opens the site's own pages.
 */
object ListJson {

    /** The response format this app understands (the server's Api::App::BaseController::VERSION). */
    const val VERSION = 1

    class UnsupportedVersion(version: Int) : Exception("List version $version")

    fun jobsPage(json: String): JobsPage {
        val root = JSONObject(json).also(::checkVersion)
        return JobsPage(
            signedIn = root.optBoolean("signed_in"),
            csrfToken = root.optStringOrNull("csrf_token"),
            filters = stringMap(root.optJSONObject("filters")),
            tabs = tabs(root.optJSONArray("tabs")),
            sectionTitle = root.optString("section_title"),
            totalText = root.optString("total_text"),
            featured = objects(root.optJSONArray("featured")).mapNotNull(::jobCard),
            closingSoon = objects(root.optJSONArray("closing_soon")).mapNotNull { item ->
                val path = sitePath(item) ?: return@mapNotNull null
                ClosingSoon(path, item.optString("title"), item.optString("days_text"))
            },
            alerts = root.optJSONObject("alerts")?.let(::alerts),
            jobs = objects(root.optJSONArray("jobs")).mapNotNull(::jobCard),
            nextCursor = root.optStringOrNull("next_cursor")?.takeIf { it.isNotBlank() },
            empty = root.optJSONObject("empty")?.let(::empty)
        )
    }

    fun jobFilterOptions(json: String): JobFilterOptions {
        val root = JSONObject(json).also(::checkVersion)
        fun options(name: String, value: String, label: String) = objects(root.optJSONArray(name)).mapNotNull { item ->
            val v = item.optStringOrNull(value)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            FilterOption(v, item.optStringOrNull(label) ?: v, item.optInt("count", -1).takeIf { it >= 0 })
        }
        return JobFilterOptions(
            types = options("types", "value", "label"),
            tags = options("tags", "name", "name"),
            states = options("states", "name", "name"),
            qualifications = options("qualifications", "value", "label")
        )
    }

    fun mockTestsPage(json: String): MockTestsPage {
        val root = JSONObject(json).also(::checkVersion)
        val options = root.optJSONObject("filter_options")
        return MockTestsPage(
            signedIn = root.optBoolean("signed_in"),
            csrfToken = root.optStringOrNull("csrf_token"),
            filters = stringMap(root.optJSONObject("filters")),
            filterOptions = MockFilterOptions(
                tags = strings(options?.optJSONArray("tags")),
                difficulties = objects(options?.optJSONArray("difficulties")).mapNotNull { item ->
                    val value = item.optStringOrNull("value") ?: return@mapNotNull null
                    FilterOption(value, item.optStringOrNull("label") ?: value)
                },
                fresh = options?.optBoolean("fresh") == true
            ),
            tabs = tabs(root.optJSONArray("tabs")),
            freeTests = root.optJSONObject("free_tests")?.let { item ->
                FreeTests(
                    left = item.optInt("left"),
                    text = item.optString("text"),
                    upgradeText = item.optString("upgrade_text"),
                    upgradePath = item.optStringOrNull("upgrade_path")?.takeIf(::isSitePath) ?: "/subscriptions/new"
                )
            },
            resume = objects(root.optJSONArray("resume")).mapNotNull { item ->
                val path = sitePath(item) ?: return@mapNotNull null
                ResumeTest(
                    path = path,
                    title = item.optString("title"),
                    logoText = item.optString("logo_text"),
                    hint = item.optString("hint"),
                    expiresAtMillis = millis(item.optStringOrNull("expires_at")) ?: return@mapNotNull null
                )
            },
            alerts = root.optJSONObject("alerts")?.let(::alerts),
            hint = root.optStringOrNull("hint"),
            sectionTitle = root.optString("section_title"),
            totalText = root.optString("total_text"),
            tests = objects(root.optJSONArray("tests")).mapNotNull(::testCard),
            nextCursor = root.optStringOrNull("next_cursor")?.takeIf { it.isNotBlank() },
            empty = root.optJSONObject("empty")?.let(::empty)
        )
    }

    /** `{"saved": true}` from the site's save toggles. */
    fun saved(json: String): Boolean? = runCatching { JSONObject(json) }.getOrNull()
        ?.takeIf { it.has("saved") }?.optBoolean("saved")

    fun isSitePath(path: String): Boolean = path.startsWith("/") && !path.startsWith("//")

    private fun jobCard(item: JSONObject): JobCard? {
        val path = sitePath(item) ?: return null
        val title = item.optStringOrNull("title")?.takeIf { it.isNotBlank() } ?: return null
        val status = item.optJSONObject("status")
        return JobCard(
            id = item.optLong("id"),
            path = path,
            title = title,
            organization = item.optStringOrNull("organization")?.takeIf { it.isNotBlank() },
            logoText = item.optString("logo_text"),
            statusText = status?.optString("text").orEmpty(),
            statusKind = status?.optString("kind").orEmpty(),
            isNew = item.optBoolean("new"),
            closed = item.optBoolean("closed"),
            meta = strings(item.optJSONArray("meta")),
            freshness = item.optStringOrNull("freshness")?.takeIf { it.isNotBlank() },
            tags = strings(item.optJSONArray("tags")),
            saved = item.optBoolean("saved")
        )
    }

    private fun testCard(item: JSONObject): TestCard? {
        val path = sitePath(item) ?: return null
        val title = item.optStringOrNull("title")?.takeIf { it.isNotBlank() } ?: return null
        val running = item.optJSONObject("running")?.let { running ->
            val runningPath = sitePath(running) ?: return@let null
            val expires = millis(running.optStringOrNull("expires_at")) ?: return@let null
            RunningTest(runningPath, running.optString("text"), expires)
        }
        return TestCard(
            id = item.optLong("id"),
            path = path,
            title = title,
            logoText = item.optString("logo_text"),
            meta = strings(item.optJSONArray("meta")),
            running = running,
            best = item.optStringOrNull("best")?.takeIf { it.isNotBlank() },
            tag = item.optStringOrNull("tag")?.takeIf { it.isNotBlank() },
            languages = item.optString("languages"),
            setsText = item.optString("sets_text"),
            saved = item.optBoolean("saved")
        )
    }

    private fun tabs(array: JSONArray?): List<ListTab> = objects(array).mapNotNull { item ->
        val key = item.optStringOrNull("key") ?: return@mapNotNull null
        val params = item.optJSONObject("params")?.let { params ->
            params.keys().asSequence().associateWith { params.optStringOrNull(it) }
        } ?: mapOf("tab" to key)
        ListTab(
            key = key,
            label = item.optString("label"),
            count = if (item.isNull("count")) null else item.optInt("count"),
            params = params,
            selected = item.optBoolean("selected")
        )
    }

    private fun alerts(item: JSONObject): TagAlerts? {
        val tag = item.optStringOrNull("tag")?.takeIf { it.isNotBlank() } ?: return null
        return TagAlerts(tag, item.optString("kind"), item.optBoolean("on"), item.optString("text"), item.optString("button"))
    }

    private fun empty(item: JSONObject) = EmptyList(item.optStringOrNull("title"), item.optString("text"))

    private fun checkVersion(root: JSONObject) {
        val version = root.optInt("version", 0)
        if (version != VERSION) throw UnsupportedVersion(version)
    }

    private fun sitePath(item: JSONObject): String? = item.optStringOrNull("path")?.takeIf(::isSitePath)

    private fun millis(iso: String?): Long? =
        iso?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull(array::optJSONObject)

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList()
        else (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }

    private fun stringMap(item: JSONObject?): ListFilters =
        item?.keys()?.asSequence()?.mapNotNull { key ->
            item.optStringOrNull(key)?.takeIf { it.isNotBlank() }?.let { key to it }
        }?.toMap().orEmpty()
}
