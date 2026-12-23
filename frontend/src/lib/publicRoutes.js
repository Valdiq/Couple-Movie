// Route access rules for the 401 interceptor and the auth gate (IMP-07, T-01, T-02).
// Paths are matched case-insensitively, because createPageUrl keeps the page key's case.

// Pages anyone may open without signing in.
export const PUBLIC_PATHS = [
    '/welcome',
    '/login',
    '/register',
    '/forgot-password',
    '/reset-password',
    '/verify-email',
    '/oauth2/redirect',
    '/pricing',
    '/search',
    '/trending',
    '/invite',
    '/privacy',
    '/terms',
    '/cookies',
];

// Pages that need a signed-in user. Must list every other key of pages.config.js
// (a unit test checks this), so any unknown path is a 404 and stays public.
export const PROTECTED_PATHS = [
    '/',
    '/home',
    '/favorites',
    '/couple',
    '/profile',
    '/group',
    '/import',
    '/swipe',
    '/wrapped',
    '/statistics',
];

const normalize = (pathname) => {
    const p = (pathname || '/').toLowerCase().replace(/\/+$/, '');
    return p === '' ? '/' : p;
};

export const isPublicPath = (pathname) => !PROTECTED_PATHS.includes(normalize(pathname));

export const isKnownPublicPath = (pathname) => PUBLIC_PATHS.includes(normalize(pathname));

// Where a signed-out visitor goes from a page that needs an account: the site root shows the
// public landing page (marketing for new visitors), every other account page asks to log in.
export const signedOutRedirect = (pathname) => (normalize(pathname) === '/' ? '/welcome' : '/login');

// The landing page needs no account, so a visitor without a token gets it at once, also from the site root,
// instead of a spinner until the server answers (it may be waking up) and then a glimpse of Home.
export const isLandingForVisitor = (pathname, hasToken) => !hasToken && ['/', '/welcome'].includes(normalize(pathname));

// On these pages the floating install card would cover the main buttons or the form on a phone.
const NO_INSTALL_CARD = ['/welcome', '/login', '/register', '/forgot-password', '/reset-password'];
export const canOfferInstall = (pathname) => !NO_INSTALL_CARD.includes(normalize(pathname));

// True when the request never reached a working server: no response at all
// (offline, DNS, CORS, refused) or a 5xx from the server or a proxy in front of it.
export const isServerUnreachable = (error) => {
    if (!error) return false;
    if (!error.response) return true;
    return error.response.status >= 500;
};
