package com.murari.careerpolitics.util

import com.murari.careerpolitics.config.AppConfig
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * "Share to CareerPolitics": turns shared text into the editor's `/new?prefill=` value.
 * The platform (Articles::Builder#prefill_user_editor_v2) reads front matter — the body is
 * everything after the last `---`, the title comes from a `title:` line.
 */
object SharePrefill {

    private const val MAX_TITLE_LENGTH = 128

    fun build(subject: String?, text: String): String {
        val title = subject
            ?.lineSequence()?.firstOrNull()
            ?.replace("---", "—")
            ?.trim()
            ?.take(MAX_TITLE_LENGTH)
        return buildString {
            append("---\n")
            if (!title.isNullOrEmpty()) append("title: ").append(title).append('\n')
            append("published: false\n")
            append("---\n\n")
            append(text.trim())
        }
    }

    fun newPostUrl(subject: String?, text: String): String =
        AppConfig.url("new").toHttpUrl().newBuilder()
            .addQueryParameter("prefill", build(subject, text))
            .build()
            .toString()
}