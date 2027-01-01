package com.openminis.app.ui.chat

import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.RetryBudget
import com.openminis.app.data.model.RetryKind
import com.openminis.app.provider.DsmlLeak

/** Only called before an assistant turn is committed, with no executable tool call.
 * On exhaustion keep the original partial reply / hint unless explicitly switching.
 */
internal fun RetryBudget.terminalFailure(
    finish: String?, text: Boolean, reasoning: String, exemptEmpty: Boolean,
): LLMError.TransientError? {
    val kind = when {
        text && finish == null -> RetryKind.STREAM
        text -> return null
        DsmlLeak.isLeak(false, false, finish, reasoning) -> RetryKind.DSML
        !exemptEmpty && EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, finish) -> RetryKind.EMPTY
        else -> return null
    }
    if (!available(kind) && !forceSwitch(kind)) return null
    val detail = when (kind) {
        RetryKind.STREAM -> "Stream closed before the final event"
        RetryKind.DSML -> "Malformed tool call in reasoning (DSML)"
        else -> "Model returned an empty reply"
    }
    return LLMError.TransientError(detail, retryKind = kind, terminal = true)
}
