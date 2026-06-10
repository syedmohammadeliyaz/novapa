package com.nova.assistant.ai

import org.json.JSONObject

/**
 * Contract between the LLM and the device:
 *   {"action":"open_app","args":{"app":"vlc"}}
 *   {"action":"answer","args":{"text":"It is 7:42 PM."}}
 */
data class AssistantIntent(
    val action: String,
    val args: Map<String, String>
) {
    fun arg(name: String): String = args[name] ?: ""

    companion object {
        fun fromJson(obj: JSONObject): AssistantIntent {
            val action = obj.optString("action", "answer")
            val argsObj = obj.optJSONObject("args") ?: JSONObject()
            val map = mutableMapOf<String, String>()
            for (k in argsObj.keys()) map[k] = argsObj.opt(k)?.toString() ?: ""
            return AssistantIntent(action, map)
        }
    }
}

object ActionCatalogue {
    const val ANSWER = "answer"               // args: text
    const val WEB_ANSWER = "web_answer"        // args: query — grounded, source-cited
    const val DEEP_ANSWER = "deep_answer"      // args: query — multi-model deep thinking
    const val OPEN_APP = "open_app"            // args: app
    const val CLOSE_SESSION = "close_session"
    const val GET_TIME = "get_time"
    const val GET_DATE = "get_date"

    const val GMAIL_OVERVIEW = "gmail_overview"
    const val GMAIL_OPEN = "gmail_open"        // args: index | query
    const val GMAIL_SEND = "gmail_send"        // args: to, subject, body
    const val GMAIL_DELETE = "gmail_delete"    // args: index | query

    const val SCREEN_READ = "screen_read"
    const val TAP_TEXT = "tap_text"            // args: text
    const val TYPE_TEXT = "type_text"          // args: text
    const val SCROLL = "scroll"                // args: direction
    const val BACK = "press_back"
    const val HOME = "press_home"

    const val MEDIA_PLAY = "media_play"        // args: query
    const val MEDIA_PAUSE = "media_pause"
    const val MEDIA_NEXT = "media_next"
}
