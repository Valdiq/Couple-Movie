import react from '@vitejs/plugin-react'
import {defineConfig} from 'vite'

export default defineConfig({
    logLevel: 'error',
    plugins: [
        react(),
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
});