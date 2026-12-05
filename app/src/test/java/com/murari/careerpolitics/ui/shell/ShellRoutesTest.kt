package com.murari.careerpolitics.ui.shell

import com.murari.careerpolitics.ui.shell.ShellRoutes.FocusedPage
import com.murari.careerpolitics.ui.shell.ShellRoutes.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which tab a page is in, which pages are focused, and what a mock test page is. */
class ShellRoutesTest {

    private val site = "https://careerpolitics.com"

    private fun tab(path: String) = ShellRoutes.tabFor(path, mockExamsPath = "/mock_exams", jobsPath = "/jobs")

    private fun focused(path: String) = ShellRoutes.focusedPageFor("$site$path", jobsPath = "/jobs")

    @Test
    fun `paths have no trailing slash and other schemes have none`() {
        assertEquals("", ShellRoutes.pathOf("$site/"))
        assertEquals("/jobs", ShellRoutes.pathOf("$site/jobs/?tag=ssc"))
        assertEquals("", ShellRoutes.pathOf("file:///android_asset/offline.html"))
        assertEquals("", ShellRoutes.pathOf(null))
    }

    @Test
    fun `each page is in its tab, and only its own pages`() {
        assertEquals(Tab.HOME, tab(""))
        assertEquals(Tab.READING_LIST, tab("/readinglist"))
        assertEquals(Tab.JOBS, tab("/jobs"))
        assertEquals(Tab.JOBS, tab("/jobs/ssc-cgl-2026"))
        assertEquals(Tab.MOCK_EXAMS, tab("/mock_exams/ssc-cgl-tier-1"))
        assertNull(tab("/jobseeker"))
        assertNull(tab("/the_cp_team/an-article"))
    }

    @Test
    fun `a moved tab follows the site's link`() {
        assertEquals(Tab.JOBS, ShellRoutes.tabFor("/careers/upsc", mockExamsPath = "/mock_exams", jobsPath = "/careers"))
        assertNull(ShellRoutes.tabFor("/jobs", mockExamsPath = "/mock_exams", jobsPath = "/careers"))
    }

    @Test
    fun `a test being taken is a mock test page, its result isn't`() {
        assertTrue(ShellRoutes.isMockTestUrl("$site/mock_exams/ssc-cgl-tier-1/attempts/42"))
        assertFalse(ShellRoutes.isMockTestUrl("$site/mock_exams/ssc-cgl-tier-1/attempts/42/results"))
        assertFalse(ShellRoutes.isMockTestUrl("https://evil.example/mock_exams/x/attempts/42"))
        assertTrue(ShellRoutes.isResultPath("/mock_exams/ssc-cgl-tier-1/attempts/42/results"))
    }

    @Test
    fun `editors, sign-in and the mock test are focused pages`() {
        assertEquals(FocusedPage.CREATE_POST, focused("/new"))
        assertEquals(FocusedPage.SUGGEST_JOB, focused("/jobs/new"))
        assertEquals(FocusedPage.EDIT_JOB, focused("/jobs/ssc-cgl-2026/edit"))
        assertEquals(FocusedPage.EDIT_POST, focused("/ana/my-post/edit"))
        assertEquals(FocusedPage.SIGN_OUT, focused("/signout_confirm"))
        assertEquals(FocusedPage.MOCK_TEST, focused("/mock_exams/ssc-cgl-tier-1/attempts/42"))
        assertEquals(FocusedPage.CREATE_ACCOUNT, focused("/enter?state=new-user"))
        assertEquals(FocusedPage.CREATE_ACCOUNT, focused("/users/sign_up"))
        assertEquals(FocusedPage.LOG_IN, focused("/enter"))
        assertNull(focused("/jobs/ssc-cgl-2026"))
        assertNull(ShellRoutes.focusedPageFor("https://github.com/login", jobsPath = "/jobs"))
    }

    @Test
    fun `no pull-to-refresh in editors`() {
        assertTrue(ShellRoutes.isEditorPath("/new"))
        assertTrue(ShellRoutes.isEditorPath("/jobs/new"))
        assertTrue(ShellRoutes.isEditorPath("/ana/my-post/edit"))
        assertFalse(ShellRoutes.isEditorPath("/news-today"))
        assertFalse(ShellRoutes.isEditorPath("/jobs"))
    }
}
