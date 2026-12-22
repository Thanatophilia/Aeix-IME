package org.aeix.ime

internal const val MAX_PREDICTION_CANDIDATES = 49

/** Personal candidates rank first; base-model candidates fill remaining slots without duplicates. */
internal fun mergePredictionCandidates(
    personal: List<String>,
    base: List<String>,
    limit: Int = MAX_PREDICTION_CANDIDATES
): List<String> {
    if (limit <= 0) return emptyList()
    val merged = LinkedHashSet<String>()
    for (candidate in personal) {
        if (candidate.isNotEmpty()) merged.add(candidate)
        if (merged.size >= limit) return merged.toList()
    }
    for (candidate in base) {
        if (candidate.isNotEmpty()) merged.add(candidate)
        if (merged.size >= limit) break
    }
    return merged.toList()
}
