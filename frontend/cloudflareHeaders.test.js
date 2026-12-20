import {describe, expect, it} from 'vitest';
import {readFileSync} from 'node:fs';
import {resolve} from 'node:path';
import {fillHeaders} from './cloudflareHeaders';

const template = readFileSync(resolve(process.cwd(), 'public/_headers'), 'utf8');

describe('Cloudflare Pages _headers', () => {
    it('allows API calls only to the VITE_API_URL origin', () => {
        const headers = fillHeaders(template, 'https://api.example.test/some/path');
        expect(headers).toContain("connect-src 'self' https://api.example.test;");
        expect(headers).not.toContain('__API_ORIGIN__');
    });

    it('sends the security headers', () => {
        expect(template).toContain("frame-ancestors 'none'");
        expect(template).toContain('Strict-Transport-Security: max-age=31536000');
        expect(template).toContain('X-Content-Type-Options: nosniff');
        expect(template).toContain('Referrer-Policy: strict-origin-when-cross-origin');
        expect(template).toMatch(/script-src 'self';/);
    });

    it('loads fonts and styles only from our own origin (IMP-12: self-hosted font, no Google Fonts)', () => {
        expect(template).toMatch(/font-src 'self';/);
        expect(template).toMatch(/style-src 'self' 'unsafe-inline';/);
        expect(template).not.toMatch(/fonts\.(googleapis|gstatic)\.com/);
    });

    it('never lets a browser keep an old service worker or manifest (F-05)', () => {
        expect(template).toMatch(/\/sw\.js\n\s+Cache-Control: no-cache/);
        expect(template).toMatch(/\/manifest\.webmanifest\n\s+Cache-Control: no-cache/);
    });

    it('refuses a plain-http API outside localhost', () => {
        expect(() => fillHeaders(template, 'http://api.example.test')).toThrow(/https/);
    });
});
