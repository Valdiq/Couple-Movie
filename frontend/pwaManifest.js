// F-05: the web app manifest (written to dist/manifest.webmanifest by vite-plugin-pwa). Colours are the app's dark
// background (--background, hsl 260 30% 6%) so the splash screen and the status bar match the app.
export const THEME_COLOR = '#0e0b14';

export const pwaManifest = {
    id: '/',
    name: 'CoupleMovie',
    short_name: 'CoupleMovie',
    start_url: '/',
    scope: '/',
    display: 'standalone',
    orientation: 'portrait',
    background_color: THEME_COLOR,
    theme_color: THEME_COLOR,
    categories: ['entertainment', 'lifestyle'],
    icons: [
        {src: '/icons/icon-192.png', sizes: '192x192', type: 'image/png', purpose: 'any'},
        {src: '/icons/icon-512.png', sizes: '512x512', type: 'image/png', purpose: 'any'},
        // The mark sits well inside the 80% safe zone on a full-bleed background, so the same image is maskable.
        {src: '/icons/icon-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable'},
    ],
};
