package vladyslav.stasyshyn.couple_movie.skips;

/** F-09: where a skip came from. */
public enum SkipSource {
    /** A left swipe in a live swipe session. */
    LIVE_SWIPE,
    /** "Another one" in Surprise Me: the film shown before was passed over. */
    SURPRISE,
    /** "Not for me" on a recommendation card. */
    NOT_FOR_ME,
    /** A low rating brought in by a Letterboxd or IMDb import. */
    IMPORT
}
