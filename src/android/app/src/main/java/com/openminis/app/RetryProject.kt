package com.openminis.app

import java.net.URLEncoder

/** Build a draft; the user submits it in their own browser or mail app. */
internal object RetryProject {
    const val repo = "https://github.com/" + BuildConfig.RELEASE_REPO
    const val upstream = "https://github.com/OpenMinis/OpenMinis"
    const val releases = "$repo/releases"
    const val feed = "https://api.github.com/repos/" + BuildConfig.RELEASE_REPO + "/releases"
    const val cache = "retry-stable:" + BuildConfig.RELEASE_REPO
    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun identity(name: String, defaultName: String, appName: String): String =
        if (name.isBlank() || name.trim() == defaultName) appName else name

    enum class Target(val project: String, val inbox: String) {
        RETRY(repo, "cqrxcx@163.com"), ORIGINAL(upstream, "dev@openminis.app");

        fun issue(body: String): String {
            val template = if (this == ORIGINAL) "template=bug_report.md&" else ""
            return "$project/issues/new?${template}title=%5BBug%5D%20&body=${encode(body)}"
        }
        fun mail(body: String): String {
            val title = if (this == RETRY) "Minis Retry Feedback" else "Minis Feedback"
            return "mailto:$inbox?subject=${encode(title)}&body=${encode(body)}"
        }
    }
}
