
package com.murari.careerpolitics.util

import com.murari.careerpolitics.util.NavigationLinks.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationLinksTest {

    private val base = "https://careerpolitics.com/"

    // Shape of the platform's async_info/navigation_links (search button, main nav, "Other" nav)
    private val html = """
        <a href="/search" class="sidebar-navigation-link c-link c-link--block c-link--icon-left mb-2 crayons-btn">
          <svg><title>Search</title></svg> Search...
        </a>
        <nav class="mb-4" data-testid="main-nav">
          <ul class="default-navigation-links sidebar-navigation-links">
            <li>
              <a href="/" class="sidebar-navigation-link c-link c-link--block c-link--icon-left">
                <span class="c-link__icon"><svg xmlns="http://www.w3.org/2000/svg"><title>Home</title><path d="M1"/></svg></span>
                Home
              </a>
            </li>
            <li>
              <a href="https://careerpolitics.com/jobs" class="sidebar-navigation-link c-link c-link--block c-link--icon-left">
                <span class="c-link__icon"><img src="https://cdn.example/jobs.png" alt="Jobs icon" style="width: 24px;"></span>
                Jobs
              </a>
            </li>
            <li>
              <a href="/readinglist" class="sidebar-navigation-link c-link c-link--block c-link--icon-left">
                <span class="c-link__icon"><svg><path d="M2"/></svg></span>
                Reading List
                <span class="js-reading-list-count c-indicator ml-2 self-center"></span>
              </a>
            </li>
            <li>
              <a href="/cp-plus" class="sidebar-navigation-link c-link c-link--block c-link--icon-left">
                <span class="c-link__icon"></span>
                CP++ &amp; more
              </a>
            </li>
          </ul>
        </nav>
        <nav class="mb-4" data-testid="other-nav">
          <h2 class="crayons-subtitle-3 py-2 pl-3">Other</h2>
          <ul class="other-navigation-links sidebar-navigation-links">
            <li>
              <a href="/code-of-conduct" class="sidebar-navigation-link c-link c-link--block c-link--icon-left">
                <span class="c-link__icon"><svg><path d="M3"/></svg></span>
                Code of Conduct
              </a>
            </li>
          </ul>
        </nav>
        <a href="https://twitter.com/x" class="crayons-btn crayons-btn--ghost">Twitter</a>
    """.trimIndent()

    @Test
    fun `parses names, absolute urls and sections`() {
        val links = NavigationLinks.parse(html, base)

        assertEquals(
            listOf("Home", "Jobs", "Reading List", "CP++ & more", "Code of Conduct"),
            links.map { it.name }
        )
        assertEquals("https://careerpolitics.com/", links[0].url)
        assertEquals("https://careerpolitics.com/jobs", links[1].url)
        assertEquals("https://careerpolitics.com/readinglist", links[2].url)
        assertEquals(
            listOf(
                Section.MAIN,
                Section.MAIN,
                Section.MAIN,
                Section.MAIN,
                Section.OTHER
            ),
            links.map { it.section }
        )
    }

    @Test
    fun `skips the search button and links that aren't sidebar links`() {
        val urls = NavigationLinks.parse(html, base).map { it.url }

        assertTrue(urls.none { it.endsWith("/search") })
        assertTrue(urls.none { it.contains("twitter.com") })
    }

    @Test
    fun `without an Other section everything is main`() {
        val links = NavigationLinks.parse(
            """<a href="/tags" class="sidebar-navigation-link c-link">Tags</a>""",
            base
        )

        assertEquals(
            listOf(
                NavigationLinks.Link(
                    "Tags",
                    "https://careerpolitics.com/tags",
                    Section.MAIN
                )
            ),
            links
        )
    }

    @Test
    fun `ignores empty and fragment-only links`() {
        val links = NavigationLinks.parse(
            """<a href="" class="sidebar-navigation-link">Empty</a><a href="#top" class="sidebar-navigation-link">Top</a>""",
            base
        )

        assertTrue(links.isEmpty())
    }

    // Shape of the platform's shared/_auth_widget, rendered into the fragment when signed out
    private val signedOutHtml = """
        <a href="/search" class="sidebar-navigation-link c-link c-link--block c-link--icon-left mb-2 crayons-btn">Search...</a>
        <div class="crayons-card crayons-card--secondary p-4">
          <h2 class="crayons-subtitle-2 lh-tight mb-4">
            CareerPolitics is a community of 12,345 amazing <a href="/members">aspirants</a>
          </h2>
          <p class="color-base-70 mb-4">
            Learn, prepare &amp; grow together.
          </p>
          <div>
            <a href="/enter?state=new-user" data-tracking-id="ca_hamburger_home_page" data-tracking-source="mobile_hamburger_nav" class="c-cta c-cta--branded justify-center w-100 mb-1" aria-label="Create new account">Create account</a>
            <a href="/enter" class="c-link c-link--block justify-center" aria-label="Log in">Log in</a>
          </div>
        </div>
        <nav class="mb-4" data-testid="main-nav">
          <a href="/" class="sidebar-navigation-link c-link c-link--block c-link--icon-left">Home</a>
        </nav>
    """.trimIndent()

    @Test
    fun `parses the sign-up prompt`() {
        val prompt = NavigationLinks.parseAuthPrompt(signedOutHtml, base)

        assertEquals(
            NavigationLinks.AuthPrompt(
                title = "CareerPolitics is a community of 12,345 amazing aspirants",
                tagline = "Learn, prepare & grow together.",
                createAccountLabel = "Create account",
                createAccountUrl = "https://careerpolitics.com/enter?state=new-user",
                logInLabel = "Log in",
                logInUrl = "https://careerpolitics.com/enter"
            ),
            prompt
        )

        // The prompt's buttons aren't menu links
        assertEquals(
            listOf("Home"),
            NavigationLinks.parse(signedOutHtml, base).map { it.name }
        )
    }

    @Test
    fun `sign-up prompt without a tagline`() {
        val html = signedOutHtml.replace(
            Regex(
                """<p class="color-base-70.*?</p>""",
                RegexOption.DOT_MATCHES_ALL
            ),
            ""
        )

        val prompt = NavigationLinks.parseAuthPrompt(html, base)

        assertNull(prompt?.tagline)
        assertEquals("Create account", prompt?.createAccountLabel)
    }

    @Test
    fun `no sign-up prompt when signed in`() {
        assertNull(NavigationLinks.parseAuthPrompt(html, base))
    }
}
