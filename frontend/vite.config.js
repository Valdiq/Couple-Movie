import react from '@vitejs/plugin-react'
import {defineConfig, loadEnv} from 'vite'
import {readFileSync, writeFileSync, existsSync} from 'node:fs'
import {resolve} from 'node:path'
import {fillHeaders} from './cloudflareHeaders.js'
import {VitePWA} from 'vite-plugin-pwa'
import {pwaManifest} from './pwaManifest.js'

// IMP-11: write the API origin into dist/_headers (CSP connect-src) and dist/_redirects (Google sign-in callback).
const cloudflareHeaders = (apiUrl) => ({
    name: 'cloudflare-headers',
    apply: 'build',
    closeBundle() {
        for (const name of ['_headers', '_redirects']) {
            const file = resolve(process.cwd(), 'dist', name);
            if (existsSync(file)) {
                writeFileSync(file, fillHeaders(readFileSync(file, 'utf8'), apiUrl));
            }
        }
    },
});

export default defineConfig(({command, mode}) => {
    // IMP-11: a production bundle must know where the API is; fail the build instead of shipping a broken app.
    const apiUrl = loadEnv(mode, process.cwd(), 'VITE_').VITE_API_URL;
    if (command === 'build' && !apiUrl) {
        throw new Error('VITE_API_URL is not set (backend origin, e.g. https://api.example.com)');
    }
    return {
        logLevel: 'error',
        plugins: [
            react(),
            cloudflareHeaders(apiUrl),
            // F-05: installable app. Our own service worker (src/sw.js): app-shell precache, offline fallback and
            // push notifications. Only the built files are cached; API responses (another origin) never are.
            VitePWA({
                strategies: 'injectManifest',
                srcDir: 'src',
                filename: 'sw.js',
                registerType: 'prompt',
                injectRegister: false,
                manifest: pwaManifest,
                injectManifest: {
                    globPatterns: ['**/*.{js,css,html,svg,png,woff2}'],
                    // The full-size logo and the large icons are fetched on demand, not on install.
                    globIgnores: ['logo.png', 'icons/icon-512.png', 'icons/icon-maskable-512.png'],
                },
                devOptions: {enabled: false},
            }),
        ],
        server: {
            proxy: {
                '/api': {
                    target: 'http://localhost:8082',
                    changeOrigin: true,
                }
            }
        },
        resolve: {
            alias: {
                "@": "/src",
            },
        },
    };
});
