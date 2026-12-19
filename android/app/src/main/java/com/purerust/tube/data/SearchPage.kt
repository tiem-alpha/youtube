package com.purerust.tube.data

import org.json.JSONArray
import org.json.JSONObject

internal data class SearchCursor(val token: String, val visitorData: String?)

internal data class SearchPage(
    val items: List<FeedItem>,
    val refinements: List<String> = emptyList(),
    val next: SearchCursor? = null,
    val signedOut: Boolean = false,
)

// Only the primary list carries the video ranking. Side panels and shelf carousels
// may include the same videos and their own unrelated pagination tokens.
internal fun JSONObject.searchSections(): JSONArray? {
    val contents = optJSONObject("contents")
    val primary = contents?.optJSONObject("twoColumnSearchResultsRenderer")?.optJSONObject("primaryContents")
        ?: contents?.optJSONObject("singleColumnSearchResultsRenderer")?.optJSONObject("primaryContents")
        ?: contents
    primary?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.let { return it }
    optJSONArray("contents")?.let { return it }
    for (key in listOf("onResponseReceivedCommands", "onResponseReceivedActions", "onResponseReceivedEndpoints")) {
        val actions = optJSONArray(key) ?: continue
        for (index in 0 until actions.length()) {
            val action = actions.optJSONObject(index) ?: continue
            val update = action.optJSONObject("appendContinuationItemsAction")
                ?: action.optJSONObject("reloadContinuationItemsCommand") ?: continue
            if (update.optString("slot").endsWith("_HEADER")) continue
            update.optJSONArray("continuationItems")?.let { return it }
        }
    }
    return null
}

internal fun JSONArray.nextSearchToken(): String? {
    for (index in length() - 1 downTo 0) {
        val token = optJSONObject(index)?.optJSONObject("continuationItemRenderer")
            ?.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")
            ?.optString("token", "")
        if (!token.isNullOrBlank()) return token
    }
    return null
}

internal fun JSONObject.searchRefinements(): List<String> {
    val labels = optJSONArray("refinements") ?: return emptyList()
    return (0 until labels.length()).mapNotNull { (labels.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
        .distinct()
}
