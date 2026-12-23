// F-05: the web app manifest (written to dist/manifest.webmanifest by vite-plugin-pwa). Colours are the app's dark
// background (--night) so the splash screen and the status bar match the app.
export const THEME_COLOR = '#0b1130';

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
    // Browsers keep icons for a week (public/_headers): raise ?v= here, in index.html, sw.js and PwaPrompts.jsx when
    // an icon changes.
    icons: [
        {src: '/icons/icon-192.png?v=2', sizes: '192x192', type: 'image/png', purpose: 'any'},
        {src: '/icons/icon-512.png?v=2', sizes: '512x512', type: 'image/png', purpose: 'any'},
        // Smaller mark: Android cuts up to 20% off the edges of a maskable icon.
        {src: '/icons/icon-maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable'},
    ],
};
