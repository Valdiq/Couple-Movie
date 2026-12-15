package vladyslav.stasyshyn.couple_movie.ai.embedding;

/**
 * Outcome of one re-embed run.
 *
 * @param modelId      the current model label
 * @param embedded     films embedded in this run
 * @param failed       films that could not be embedded (retried by the next run)
 * @param staleDeleted vectors from other models removed after the catalogue was complete
 * @param complete     every catalogue film now has a current-model vector
 */
public record ReembedResult(String modelId, int embedded, int failed, int staleDeleted, boolean complete) {
}
