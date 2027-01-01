package com.openminis.app.provider.openai

import com.openminis.app.provider.ModelStreamError
import org.json.JSONObject

internal object ResponsesFailure {
    fun from(event: JSONObject) = ModelStreamError.from(event)
}
