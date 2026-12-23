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
import en from './texts/en';
import {CONTACT, legalValues, loadTexts} from './documents';
import {SUPPORTED} from '@/i18n';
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
            expect(en[p.doc]).toBeTypeOf('function');
        }
    });

    it('shows a table of contents and the privacy essentials', async () => {
        open('privacy');
        expect(screen.getByRole('heading', {level: 1, name: 'Privacy policy'})).toBeInTheDocument();
        const toc = screen.getByRole('navigation', {name: 'On this page'});
        expect(await within(toc).findByRole('link', {name: 'Your rights'})).toHaveAttribute('href', '#your-rights');
        expect(screen.getAllByRole('link', {name: CONTACT})[0]).toHaveAttribute('href', `mailto:${CONTACT}`);
        const text = document.body.textContent;
        for (const word of ['europe-central2', 'Neon', 'Vertex AI', 'Cloudflare Pages', 'TMDB', 'OMDb', 'Stripe', 'Download my data', 'Delete my account']) {
            expect(text).toContain(word);
        }
    });

    it('terms use the prices of the pricing page and say one trial per account', async () => {
        open('terms');
        await vi.waitFor(() => expect(subs.getPlans).toHaveBeenCalled());
        await screen.findByRole('heading', {level: 2, name: 'Credits'});
        const text = document.body.textContent;
        for (const amount of [PRICES.solo.month, PRICES.solo.year, PRICES.duo.month, PRICES.duo.year, PRICES.group.month, PRICES.group.extraSlot]) {
            expect(text).toContain(formatPrice(amount, 'en'));
        }
        expect(text).toMatch(/start the trial once/);
        expect(text).toMatch(/the host, pays/);
        expect(text).toMatch(/AI features/);
    });

    it('terms end with Credits: the TMDB notice, JustWatch and the OMDb licence (R-25)', async () => {
        open('terms');
        const credits = await screen.findByRole('heading', {level: 2, name: 'Credits'});
        expect(within(screen.getByRole('navigation', {name: 'On this page'})).getByRole('link', {name: 'Credits'}))
            .toHaveAttribute('href', '#credits');
        expect(screen.getAllByRole('heading', {level: 2}).at(-1)).toBe(credits);
        const text = document.body.textContent;
        expect(text).toContain('This product uses the TMDB API but is not endorsed or certified by TMDB.');
        expect(text).toContain('Streaming data provided by JustWatch');
        expect(screen.getByRole('link', {name: 'The Movie Database (TMDB)'})).toHaveAttribute('href', 'https://www.themoviedb.org/');
        expect(screen.getByRole('link', {name: 'CC BY-NC 4.0'})).toHaveAttribute('href', 'https://creativecommons.org/licenses/by-nc/4.0/');
    });

    it.each(SUPPORTED)('%s has all three texts, complete and without open points or a draft note', async (language) => {
        const {language: loaded, texts} = await loadTexts(language);
        expect(loaded).toBe(language);
        const values = legalValues(language);
        for (const {doc} of LEGAL_PAGES) {
            const text = texts[doc](values);
            const english = en[doc](legalValues('en'));
            const count = (t, pattern) => (t.match(pattern) ?? []).length;
            for (const pattern of [/^## /gm, /^- /gm, /\]\(http/g, /`/g]) {
                expect(count(text, pattern), `${doc} ${pattern}`).toBe(count(english, pattern));
            }
            expect(text).not.toMatch(/TO CONFIRM|undefined|\bdraft\b/i);
        }
        for (const price of Object.values(values.price)) expect(texts.terms(values)).toContain(price);
        expect(texts.privacy(values)).toContain(CONTACT);
    });

    it('shows the text in the interface language, with working links in the table of contents', async () => {
        await i18n.changeLanguage('uk');
        await i18n.loadNamespaces('legal');
        open('storage');
        expect(await screen.findByRole('heading', {level: 1, name: 'Файли cookie та дані в браузері'})).toBeInTheDocument();
        const heading = await screen.findByRole('heading', {level: 2, name: 'Що зберігає ваш браузер'});
        expect(heading.closest('[lang]')).toHaveAttribute('lang', 'uk');
        expect(heading.id).toBe('що-зберігає-ваш-браузер');
        expect(screen.getByRole('link', {name: 'Що зберігає ваш браузер'}).getAttribute('href')).toBe(`#${heading.id}`);
    });

    it('footer links point at every legal page', () => {
        render(<MemoryRouter><LegalLinks/></MemoryRouter>);
        const nav = screen.getByRole('navigation', {name: 'Legal'});
        expect(within(nav).getAllByRole('link').map((a) => a.getAttribute('href'))).toEqual(LEGAL_PAGES.map((p) => p.path));
    });
});
