package com.purerust.tube.data

import org.json.JSONArray
import org.json.JSONObject

internal data class HomePage(
    val items: List<FeedItem>,
    val topics: List<HomeTopic> = emptyList(),
    val signedOut: Boolean = false,
)

internal data class HomeTopic(
    val label: String,
    val browseId: String? = null,
    val params: String? = null,
    val continuation: String? = null,
    val visitorData: String? = null,
) {
    // Keep the signed WEB request's origin and headers. Only use opaque filter parameters.
    fun applyTo(base: InnerTubeRequestSpec): InnerTubeRequestSpec {
        val body = JSONObject(base.bodyJson)
        body.remove("browseId")
        body.remove("continuation")
        body.remove("params")
        if (continuation != null) {
            body.put("continuation", continuation)
        } else {
            body.put("browseId", browseId ?: "FEwhat_to_watch")
            if (params != null) body.put("params", params)
        }
        return base.withVisitorData(body, visitorData)
    }

    companion object {
        val ALL = HomeTopic("Tất cả")
    }
}

internal fun InnerTubeRequestSpec.withVisitorData(body: JSONObject, visitorData: String?): InnerTubeRequestSpec {
    val visitor = visitorData ?: headers["X-Goog-Visitor-Id"]
    if (visitor != null) body.optJSONObject("context")?.optJSONObject("client")?.put("visitorData", visitor)
    val updated = if (visitor == null) headers else headers + ("X-Goog-Visitor-Id" to visitor)
    return copy(bodyJson = body.toString(), headers = updated)
}

internal fun JSONObject.isSignedOutResponse(): Boolean =
    optJSONObject("responseContext")?.optJSONObject("mainAppWebResponseContext")
        ?.optBoolean("loggedOut", false) == true

internal fun parseHomeTopics(root: JSONObject): List<HomeTopic> {
    val topics = linkedMapOf(HomeTopic.ALL.label to HomeTopic.ALL)
    val visitor = root.optJSONObject("responseContext")?.valueOrNull("visitorData")

    fun readChip(chip: JSONObject) {
        if (chip.optBoolean("isSelected") || chip.optBoolean("selected")) return
        val label = when (val text = chip.opt("text")) {
            is String -> text
            is JSONObject -> text.valueOrNull("simpleText") ?: text.valueOrNull("content") ?: buildString {
                val runs = text.optJSONArray("runs") ?: return@buildString
                for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
            }
            else -> return
        }.trim()
        if (label.isEmpty() || label in topics || label.equals("All", true)) return
        val command = chip.optJSONObject("navigationEndpoint")
            ?: chip.optJSONObject("tapCommand")
            ?: chip.optJSONObject("onTap")
            ?: return
        val filter = findFilterCommand(command) ?: return
        val browse = filter.optJSONObject("browseEndpoint")
        val id = browse?.valueOrNull("browseId")
        val params = browse?.valueOrNull("params")
        val token = filter.optJSONObject("continuationCommand")?.valueOrNull("token")
        if (id == null && params == null && token == null) return
        topics[label] = HomeTopic(label, id, params, token, visitor)
    }

    fun visit(node: Any?) {
        when (node) {
            is JSONObject -> {
                val chip = node.optJSONObject("chipCloudChipRenderer") ?: node.optJSONObject("chipViewModel")
                if (chip != null) readChip(chip)
                else node.keys().forEach { visit(node.opt(it)) }
            }
            is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i))
        }
    }
    visit(root)
    return topics.values.toList()
}

private fun findFilterCommand(node: JSONObject): JSONObject? {
    if (node.has("browseEndpoint") || node.has("continuationCommand")) return node
    node.optJSONObject("innertubeCommand")?.let { return findFilterCommand(it) }
    val commands = node.optJSONObject("commandExecutorCommand")?.optJSONArray("commands") ?: return null
    for (i in 0 until commands.length()) {
        val command = commands.optJSONObject(i) ?: continue
        findFilterCommand(command)?.let { return it }
    }
    return null
}

private fun JSONObject.valueOrNull(key: String): String? =
    (opt(key) as? String)?.takeIf { it.isNotBlank() }
