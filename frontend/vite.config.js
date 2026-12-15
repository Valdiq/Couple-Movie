import react from '@vitejs/plugin-react'
import {defineConfig, loadEnv} from 'vite'
import {readFileSync, writeFileSync, existsSync} from 'node:fs'
import {resolve} from 'node:path'
import {fillHeaders} from './cloudflareHeaders.js'

// IMP-11: write the API origin into dist/_headers (Cloudflare Pages CSP connect-src).
const cloudflareHeaders = (apiUrl) => ({
    name: 'cloudflare-headers',
    apply: 'build',
    closeBundle() {
        const file = resolve(process.cwd(), 'dist/_headers');
        if (existsSync(file)) {
            writeFileSync(file, fillHeaders(readFileSync(file, 'utf8'), apiUrl));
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
