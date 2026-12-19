package vladyslav.stasyshyn.couple_movie.push;

/** F-05: the kinds of push notification; each can be turned off in the user's settings. */
public enum PushCategory {
    /** Everyone in a live swipe session liked the same film (sent to the others, not the last swiper). */
    LIVE_MATCH,
    /** Someone (partner, group member or guest) joined a live swipe session you started. */
    SESSION_JOINED,
    /** Someone accepted your invite link. */
    INVITE_ACCEPTED,
    /** You and someone else are now partners. */
    PARTNER_LINKED,
    /** F-07: someone you watched a film with sealed their rating (the value stays hidden). */
    SEALED_RATING,
    /** F-07: everyone rated (or 7 days passed) and the sealed ratings of a film are revealed. */
    RATINGS_REVEALED
}
