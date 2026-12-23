package org.aeix.ime

/** Editor-scoped prediction state. Requests remain distinct even when context repeats. */
internal class PredictionSession {
    data class Request(val generation: Long, val context: String)

    var context = ""
        private set
    var candidates: List<String> = emptyList()
        private set
    var resultFor = ""
        private set
    var closed = false
        private set
    private var generation = 0L
    private var requestedFor: String? = null

    fun reset() {
        context = ""
        invalidate()
    }

    fun append(text: CharSequence) {
        context = PredictionContext.append(context, text)
        invalidate()
    }

    fun invalidate() {
        generation++
        requestedFor = null
        candidates = emptyList()
        resultFor = ""
    }

    fun request(): Request? {
        if (closed || context.isEmpty() || resultFor == context || requestedFor == context) return null
        requestedFor = context
        return Request(generation, context)
    }

    fun complete(request: Request, result: List<String>): Boolean {
        if (closed || request.generation != generation || request.context != context ||
            requestedFor != request.context) return false
        requestedFor = null
        candidates = result.toList()
        resultFor = context
        return true
    }

    fun close() {
        closed = true
        reset()
    }
}
