import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {render, screen, within} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import i18n from '@/i18n';

const subs = vi.hoisted(() => ({getPlans: vi.fn()}));
vi.mock('@/services/subscriptionService', () => ({subscriptionService: subs}));

import LegalPage from './LegalPage';
import LegalLinks from './LegalLinks';
import {LEGAL_PAGES} from './links';
import {DOCUMENTS} from './documents';
import {PRICES, formatPrice} from '@/lib/pricing';
import {PUBLIC_PATHS} from '@/lib/publicRoutes';
import {PAGES} from '@/pages.config';

const open = (doc) => render(
    <QueryClientProvider client={new QueryClient({defaultOptions: {queries: {retry: false}}})}>
        <MemoryRouter><LegalPage doc={doc}/></MemoryRouter>
    </QueryClientProvider>);

describe('legal pages (IMP-13)', () => {
    beforeEach(async () => {
        vi.clearAllMocks();
        subs.getPlans.mockResolvedValue({trialDays: 7, group: {includedSlots: 6, maxSlots: 10}});
        await i18n.changeLanguage('en');
    });

    it('every legal page is a public route with a page component', () => {
        for (const p of LEGAL_PAGES) {
            expect(PUBLIC_PATHS).toContain(p.path);
            expect(PAGES[p.path.slice(1)]).toBeTypeOf('function');
            expect(DOCUMENTS[p.doc]).toBeTypeOf('function');
        }
    });

    it('shows the draft warning, a table of contents and the privacy essentials', () => {
        open('privacy');
        expect(screen.getByRole('heading', {level: 1, name: 'Privacy policy'})).toBeInTheDocument();
        expect(screen.getByText(/Draft, not legal advice, review before launch/)).toBeInTheDocument();
        const toc = screen.getByRole('navigation', {name: 'On this page'});
        expect(within(toc).getByRole('link', {name: 'Your rights'})).toHaveAttribute('href', '#your-rights');
        const text = document.body.textContent;
        for (const word of ['europe-central2', 'Neon', 'Vertex AI', 'Cloudflare Pages', 'TMDB', 'OMDb', 'Stripe', 'Download my data', 'Delete my account']) {
            expect(text).toContain(word);
        }
        expect(screen.queryByText(/legal texts are in English for now/)).not.toBeInTheDocument();
    });

    it('terms use the prices of the pricing page and say one trial per account', async () => {
        open('terms');
        await vi.waitFor(() => expect(subs.getPlans).toHaveBeenCalled());
        const text = document.body.textContent;
        for (const amount of [PRICES.solo.month, PRICES.solo.year, PRICES.duo.month, PRICES.duo.year, PRICES.group.month, PRICES.group.extraSlot]) {
            expect(text).toContain(formatPrice(amount, 'en'));
        }
        expect(text).toMatch(/start the trial once/);
        expect(text).toMatch(/the host, pays/);
        expect(text).toMatch(/AI features/);
    });

    it('terms end with Credits: the TMDB notice, JustWatch and the OMDb licence (R-25)', () => {
        open('terms');
        const credits = screen.getByRole('heading', {level: 2, name: 'Credits'});
        expect(within(screen.getByRole('navigation', {name: 'On this page'})).getByRole('link', {name: 'Credits'}))
            .toHaveAttribute('href', '#credits');
        expect(screen.getAllByRole('heading', {level: 2}).at(-1)).toBe(credits);
        const text = document.body.textContent;
        expect(text).toContain('This product uses the TMDB API but is not endorsed or certified by TMDB.');
        expect(text).toContain('Streaming data provided by JustWatch');
        expect(screen.getByRole('link', {name: 'The Movie Database (TMDB)'})).toHaveAttribute('href', 'https://www.themoviedb.org/');
        expect(screen.getByRole('link', {name: 'CC BY-NC 4.0'})).toHaveAttribute('href', 'https://creativecommons.org/licenses/by-nc/4.0/');
        expect(DOCUMENTS.sources).toBeUndefined();
    });

    it('fills the verifiable privacy points: mail provider, log retention, Vertex AI training terms (R-26)', () => {
        const text = DOCUMENTS.privacy();
        expect(text).toContain('**Google** (Gmail SMTP)');
        expect(text).toContain('30 days (Google Cloud Logging default retention)');
        expect(text).toContain('https://cloud.google.com/vertex-ai/generative-ai/docs/data-governance');
        expect(text).not.toMatch(/TO CONFIRM: (email provider|Cloud Logging|Google Cloud's data)/);
    });

    it('other languages translate the page chrome and say the text is English', async () => {
        await i18n.changeLanguage('es');
        await i18n.loadNamespaces('legal');
        open('storage');
        expect(await screen.findByRole('heading', {level: 1, name: 'Cookies y almacenamiento'})).toBeInTheDocument();
        expect(screen.getByText(/solo en inglés/)).toBeInTheDocument();
        expect(screen.getByText(/Borrador, no es asesoramiento legal/)).toBeInTheDocument();
    });

    it('footer links point at every legal page', () => {
        render(<MemoryRouter><LegalLinks/></MemoryRouter>);
        const nav = screen.getByRole('navigation', {name: 'Legal'});
        expect(within(nav).getAllByRole('link').map((a) => a.getAttribute('href'))).toEqual(LEGAL_PAGES.map((p) => p.path));
    });
});
