// R-10: TMDB's watch-providers data has no deep links, only one TMDB page per film. For services we know, link to the
// service's own search for the title instead; unknown services keep the TMDB link. Matched by TMDB provider id first,
// then by name (TMDB adds regional variants with new ids, e.g. "Netflix basic with Ads").
// shortcut: search pages, not title pages; revisit if a free deep-link source appears (no paid data, plan R-10).
const q = encodeURIComponent;

const SERVICES = [
    {ids: [8, 175, 1796], name: /^netflix/i, url: (t) => `https://www.netflix.com/search?q=${q(t)}`},
    {ids: [9, 10, 119, 2100], name: /^amazon (prime )?video/i, url: (t) => `https://www.primevideo.com/search?phrase=${q(t)}`},
    {ids: [2, 350], name: /^apple tv/i, url: (t) => `https://tv.apple.com/search?term=${q(t)}`},
    {ids: [337], name: /^disney/i, url: (t) => `https://www.disneyplus.com/search?q=${q(t)}`},
    {ids: [384, 1899], name: /^(hbo )?max\b/i, url: (t) => `https://play.max.com/search?q=${q(t)}`},
    {ids: [1773], name: /^skyshowtime/i, url: (t) => `https://www.skyshowtime.com/search?q=${q(t)}`},
    {ids: [381], name: /^canal\+/i, url: (t) => `https://www.canalplus.com/search?q=${q(t)}`},
    {ids: [192, 188], name: /^youtube/i, url: (t) => `https://www.youtube.com/results?search_query=${q(t)}`},
    {ids: [3], name: /^google play/i, url: (t) => `https://play.google.com/store/search?q=${q(t)}&c=movies`},
    {ids: [35], name: /^rakuten/i, url: (t) => `https://www.rakuten.tv/search?q=${q(t)}`},
    {ids: [15], name: /^hulu/i, url: (t) => `https://www.hulu.com/search?q=${q(t)}`},
    {ids: [531], name: /^paramount/i, url: (t) => `https://www.paramountplus.com/search/?q=${q(t)}`},
    {ids: [386], name: /^peacock/i, url: (t) => `https://www.peacocktv.com/search?q=${q(t)}`},
    {ids: [11], name: /^mubi/i, url: (t) => `https://mubi.com/search/films?query=${q(t)}`},
    {ids: [283], name: /^crunchyroll/i, url: (t) => `https://www.crunchyroll.com/search?q=${q(t)}`},
];

/**
 * The link for one provider of a film.
 * @param provider {id, name} from the watch-providers answer
 * @param title the title in the user's language, or the original title when there is none
 * @param fallback the film's TMDB watch page (may be null)
 * @returns {{href: string|null, search: boolean}} search = true when it is the service's own search page
 */
export function providerLink(provider, title, fallback) {
    const name = (provider?.name || '').trim();
    const service = SERVICES.find((s) => s.ids.includes(provider?.id)) || SERVICES.find((s) => s.name.test(name));
    const text = (title || '').trim();
    if (service && text) return {href: service.url(text), search: true};
    return {href: fallback || null, search: false};
}
