// F-05: turns a push payload {type, lang, params, url} into the notification the service worker shows. The texts
// live in src/locales/<lang>/push.json like every other string; the service worker bundles all of them (small).

const KNOWN = ['LIVE_MATCH', 'SESSION_JOINED', 'INVITE_ACCEPTED', 'PARTNER_LINKED', 'SEALED_RATING', 'RATINGS_REVEALED',
    'GROUP_VOTE_STARTED', 'GROUP_VOTE_REMINDER', 'GROUP_VOTE_RESULT', 'MOVIE_NIGHT_PLANNED', 'MOVIE_NIGHT_CHANGED',
    'MOVIE_NIGHT_CANCELLED', 'MOVIE_NIGHT_DAY', 'MOVIE_NIGHT_HOUR', 'MOVIE_NIGHT_AFTER', 'WRAPPED_READY'];
const TEXT_KEYS = {
    LIVE_MATCH: 'liveMatch',
    SESSION_JOINED: 'sessionJoined',
    INVITE_ACCEPTED: 'inviteAccepted',
    PARTNER_LINKED: 'partnerLinked',
    SEALED_RATING: 'sealedRating',
    RATINGS_REVEALED: 'ratingsRevealed',
    GROUP_VOTE_STARTED: 'groupVoteStarted',
    GROUP_VOTE_REMINDER: 'groupVoteReminder',
    GROUP_VOTE_RESULT: 'groupVoteResult',
    MOVIE_NIGHT_PLANNED: 'movieNightPlanned',
    MOVIE_NIGHT_CHANGED: 'movieNightChanged',
    MOVIE_NIGHT_CANCELLED: 'movieNightCancelled',
    MOVIE_NIGHT_DAY: 'movieNightDay',
    MOVIE_NIGHT_HOUR: 'movieNightHour',
    MOVIE_NIGHT_AFTER: 'movieNightAfter',
    WRAPPED_READY: 'wrappedReady',
};
// The value a text needs; without it the text without that value is used.
const NEEDS = {LIVE_MATCH: 'title', RATINGS_REVEALED: 'title', GROUP_VOTE_REMINDER: 'group', GROUP_VOTE_RESULT: 'title',
    MOVIE_NIGHT_DAY: 'title', MOVIE_NIGHT_HOUR: 'title', MOVIE_NIGHT_AFTER: 'title', WRAPPED_READY: 'year'};

function fill(text, params) {
    return String(text).replace(/\{\{\s*(\w+)\s*\}\}/g, (_, key) => {
        const value = params?.[key];
        return typeof value === 'string' ? value : '';
    });
}

function pick(bundles, lang) {
    if (lang && bundles[lang]) return bundles[lang];
    const base = String(lang || '').split('-')[0];
    const match = Object.keys(bundles).find((code) => code.split('-')[0] === base);
    return bundles[match] || bundles.en;
}

/** Only paths inside this site; anything else opens the home page. */
export function safePath(url) {
    return typeof url === 'string' && url.startsWith('/') && !url.startsWith('//') && !url.includes('\\') ? url : '/';
}

/**
 * @param bundles {lang: push.json contents}
 * @returns {{title, body, url, tag}} or null for an unknown or malformed payload
 */
export function pushNotification(payload, bundles) {
    if (!payload || typeof payload !== 'object' || !KNOWN.includes(payload.type)) return null;
    const params = payload.params && typeof payload.params === 'object' ? payload.params : {};
    // A person's own Wrapped has its own words; "together" would be wrong.
    const textKey = payload.type === 'WRAPPED_READY' && params.mine ? 'wrappedReadyMine' : TEXT_KEYS[payload.type];
    const texts = pick(bundles, payload.lang)[textKey];
    const english = bundles.en[textKey];
    // A missing name or title falls back to the text without it.
    const hasValue = (key) => typeof params[key] === 'string' && params[key].trim() !== '';
    const needs = NEEDS[payload.type] || 'name';
    const bodyKey = hasValue(needs) ? 'body' : 'bodyAnonymous';
    return {
        title: fill(texts?.title ?? english.title, params),
        body: fill(texts?.[bodyKey] ?? english[bodyKey], params),
        url: safePath(payload.url),
        tag: payload.type,
    };
}
