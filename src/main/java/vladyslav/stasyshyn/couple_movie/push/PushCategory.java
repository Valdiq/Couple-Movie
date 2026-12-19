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
    RATINGS_REVEALED,
    /** F-11: a group member started a vote night. */
    GROUP_VOTE_STARTED,
    /** F-11: 30 minutes left and you have not ranked the films yet. */
    GROUP_VOTE_REMINDER,
    /** F-11: the vote is counted and the winner is in. */
    GROUP_VOTE_RESULT,
    /** F-12: someone planned a movie night with you. */
    MOVIE_NIGHT_PLANNED,
    /** F-12: a movie night moved, got its film, or a weekly one was skipped to next week. */
    MOVIE_NIGHT_CHANGED,
    /** F-12: a movie night was cancelled. */
    MOVIE_NIGHT_CANCELLED,
    /** F-12: the movie night is tomorrow (24 hours before). */
    MOVIE_NIGHT_DAY,
    /** F-12: the movie night starts in an hour. */
    MOVIE_NIGHT_HOUR,
    /** F-12: after the night: mark it watched and rate in secret. */
    MOVIE_NIGHT_AFTER,
    /** F-08: the couple's or group's Wrapped (year in review) is ready, on December 1. */
    WRAPPED_READY
}
