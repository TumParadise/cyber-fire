package com.cyberfile.app.ui.navigation

import android.net.Uri
import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.ui.search.SearchMode

/** Full-screen pages that sit on top of the bottom-nav tabs. */
const val ANALYZER_ROUTE = "analyzer"

object SearchRoute {
    const val PATTERN = "search/{mode}?category={category}&path={path}"

    /**
     * [category] only matters for [SearchMode.CATEGORY]. [path] is the folder a free search was
     * opened from, so the search can be limited to it.
     */
    fun build(mode: SearchMode, category: FileCategory? = null, path: String? = null): String =
        buildString {
            append("search/").append(mode.name)
            val query = buildList {
                if (category != null) add("category=" + category.name)
                if (!path.isNullOrEmpty()) add("path=" + Uri.encode(path))
            }
            if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
        }
}
