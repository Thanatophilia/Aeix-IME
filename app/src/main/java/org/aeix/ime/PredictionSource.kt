package org.aeix.ime

/** Common read-only interface for prediction models loaded from assets or model packs. */
internal interface PredictionSource {
    /** Return ranked next word/phrase or character candidates after [committedText]. */
    fun nextCandidates(committedText: CharSequence, limit: Int = MAX_PREDICTION_CANDIDATES): List<String>
}
