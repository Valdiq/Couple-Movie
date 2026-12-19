// Playwright end-to-end suite (IMP-09, D-08, T-19). See README "Tests" for how to run it.
// Needs the backend from e2e/start-backend.sh on :8080 and a build made with
// VITE_API_URL=http://localhost:8080; the config serves that build with `vite preview` on :4173.
import {defineConfig, devices} from '@playwright/test';

const baseURL = process.env.E2E_BASE_URL || 'http://localhost:4173';

const chromiumPath = process.env.PW_CHROMIUM_PATH;

export default defineConfig({
    testDir: './e2e',
    globalSetup: './e2e/global-setup.js',
    fullyParallel: false,
    workers: 1,
    retries: process.env.CI ? 1 : 0,
    timeout: 60_000,
    expect: {timeout: 10_000},
    reporter: process.env.CI ? [['list'], ['html', {open: 'never'}]] : 'list',
    use: {
        baseURL,
        // F-05: the "install the app" card is dismissed, so it never covers what a test clicks (e2e/pwa.spec.js
        // starts without it).
        storageState: {cookies: [], origins: [{origin: new URL(baseURL).origin,
            localStorage: [{name: 'cm_install_dismissed', value: String(Date.now())}]}]},
        trace: 'off',
        screenshot: 'only-on-failure',
    },
    projects: [{
        name: 'chromium',
        use: {...devices['Desktop Chrome'], ...(chromiumPath ? {launchOptions: {executablePath: chromiumPath}} : {})},
    }],
    webServer: process.env.E2E_BASE_URL ? undefined : {
        command: 'npm run preview -- --port 4173 --strictPort',
        url: 'http://localhost:4173',
        reuseExistingServer: !process.env.CI,
        timeout: 60_000,
    },
});
