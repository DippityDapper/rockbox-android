package app.dippd.rockbox.sdk

import kotlinx.serialization.json.JsonObject

data class Notice(
    val id: String,
    val text: String,
    val action: NoticeAction? = null,
    val urgent: Boolean = false,
)

sealed interface NoticeAction {
    val label: String

    data class SignIn(val connectionId: String, override val label: String = "Sign in") : NoticeAction

    data class Open(
        val screen: String,
        override val label: String,
        val args: JsonObject = JsonObject(emptyMap()),
    ) : NoticeAction
}
