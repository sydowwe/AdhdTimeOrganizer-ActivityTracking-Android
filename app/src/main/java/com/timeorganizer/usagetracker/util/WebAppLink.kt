package com.timeorganizer.usagetracker.util

/** **Pure.** The one rule for opening a path the server sent: only ever a page of the web app. */
object WebAppLink {

    /**
     * [path] (`/finance/inbox`) on [webAppRoot], which ends in a slash; `null` when it isn't a plain path on the web app
     * (`//host`, `https:`, no leading slash), so a server field can never open another site. The caller has its own fallback.
     */
    fun of(webAppRoot: String, path: String?): String? =
        path?.takeIf { it.startsWith("/") && !it.startsWith("//") }?.let { webAppRoot + it.removePrefix("/") }
}
