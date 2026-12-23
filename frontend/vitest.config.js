import {defineConfig, mergeConfig} from 'vitest/config'
import viteConfig from './vite.config.js'

export default mergeConfig(viteConfig({command: 'serve', mode: 'test'}), defineConfig({
    test: {
        environment: 'jsdom',
        setupFiles: ['./src/test/setup.js'],
        include: ['src/**/*.test.{js,jsx}', 'cloudflareHeaders.test.js', 'old-address/*.test.js'],
        restoreMocks: true,
    },
}));
