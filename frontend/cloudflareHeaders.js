// IMP-11: fills the API origin into the Cloudflare Pages files _headers (Content-Security-Policy connect-src)
// and _redirects (Google sign-in callback).
export const API_ORIGIN_PLACEHOLDER = '__API_ORIGIN__';

export function apiOrigin(apiUrl) {
    const url = new URL(apiUrl);
    if (url.protocol !== 'https:' && url.hostname !== 'localhost' && url.hostname !== '127.0.0.1') {
        throw new Error(`VITE_API_URL must use https: ${apiUrl}`);
    }
    return url.origin;
}

export function fillHeaders(template, apiUrl) {
    return template.replaceAll(API_ORIGIN_PLACEHOLDER, apiOrigin(apiUrl));
}
