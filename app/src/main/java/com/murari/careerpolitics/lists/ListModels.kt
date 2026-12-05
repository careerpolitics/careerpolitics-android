package com.murari.careerpolitics.lists

/**
 * The site's Jobs and Mock tests lists as the app shows them natively (`GET /api/app/jobs`, `/api/app/mock_exams`).
 * Texts ("Closes in 3 days", "Best 14/20") come from the site, so the app and the web list read the same.
 */

/** A list's filters: the web list's URL parameters (`type`, `tag`, `state`, `filter`, `tab`, …). */
typealias ListFilters = Map<String, String>

/** A tab above the list ("For you", "All", "Online forms 12"); [params] are what selecting it changes (null: removed). */
data class ListTab(
    val key: String,
    val label: String,
    val count: Int?,
    val params: Map<String, String?>,
    val selected: Boolean
)

/** "Get alerts for #tag" (follow + pushes in one tap) on a list filtered by a tag. [kind]: "jobs" or "mock_tests". */
data class TagAlerts(val tag: String, val kind: String, val on: Boolean, val text: String, val button: String)

data class EmptyList(val title: String?, val text: String)

data class JobCard(
    val id: Long,
    val path: String,
    val title: String,
    val organization: String?,
    val logoText: String,
    val statusText: String,
    /** The site's chip kind: closed, closing-soon, open, exam, awaiting, tba, out, stage. */
    val statusKind: String,
    val isNew: Boolean,
    val closed: Boolean,
    /** "1,200 posts", "Graduate", "Last date 20 Dec", "Bihar". */
    val meta: List<String>,
    /** "Updated 2 days ago: admit card" / "Posted 3 hours ago". */
    val freshness: String?,
    val tags: List<String>,
    val saved: Boolean
)

data class ClosingSoon(val path: String, val title: String, val daysText: String)

data class JobsPage(
    val signedIn: Boolean,
    val csrfToken: String?,
    val filters: ListFilters,
    val tabs: List<ListTab>,
    val sectionTitle: String,
    val totalText: String,
    val featured: List<JobCard>,
    val closingSoon: List<ClosingSoon>,
    val alerts: TagAlerts?,
    val jobs: List<JobCard>,
    val nextCursor: String?,
    val empty: EmptyList?
)

data class FilterOption(val value: String, val label: String, val count: Int? = null)

/** The jobs filter sheet's choices (`GET /api/app/jobs/filters`). */
data class JobFilterOptions(
    val types: List<FilterOption>,
    val tags: List<FilterOption>,
    val states: List<FilterOption>,
    val qualifications: List<FilterOption>
)

/** A test in progress: the timer keeps running until [expiresAtMillis]. */
data class RunningTest(val path: String, val text: String, val expiresAtMillis: Long)

data class ResumeTest(
    val path: String,
    val title: String,
    val logoText: String,
    val hint: String,
    val expiresAtMillis: Long
)

data class FreeTests(val left: Int, val text: String, val upgradeText: String, val upgradePath: String)

data class TestCard(
    val id: Long,
    val path: String,
    val title: String,
    val logoText: String,
    /** "10 questions", "30 min", "+2 / −0.67", "Mixed". */
    val meta: List<String>,
    val running: RunningTest?,
    /** "Best 14/20". */
    val best: String?,
    val tag: String?,
    /** "English" / "English, Hindi". */
    val languages: String,
    /** "3 sets · 120 taken". */
    val setsText: String,
    val saved: Boolean
)

data class MockFilterOptions(val tags: List<String>, val difficulties: List<FilterOption>, val fresh: Boolean)

data class MockTestsPage(
    val signedIn: Boolean,
    val csrfToken: String?,
    val filters: ListFilters,
    val filterOptions: MockFilterOptions,
    val tabs: List<ListTab>,
    val freeTests: FreeTests?,
    val resume: List<ResumeTest>,
    val alerts: TagAlerts?,
    val hint: String?,
    val sectionTitle: String,
    val totalText: String,
    val tests: List<TestCard>,
    val nextCursor: String?,
    val empty: EmptyList?
)
