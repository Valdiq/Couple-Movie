import React from 'react';
import {beforeAll, describe, expect, it, vi} from 'vitest';
import {render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';
import Welcome from './Welcome';
import {LANGUAGES} from '@/i18n';

// Signed-out visitors at "/" land here (signedOutRedirect), so it must render without an account.
describe('Welcome landing', () => {
    beforeAll(() => {
        // jsdom has no IntersectionObserver; framer-motion's whileInView needs one.
        vi.stubGlobal('IntersectionObserver', class {
            observe() {}
            unobserve() {}
            disconnect() {}
        });
    });

    it('renders for a signed-out visitor with sign-up and log-in links', () => {
        render(<MemoryRouter><Welcome/></MemoryRouter>);
        const hrefs = screen.getAllByRole('link').map((a) => a.getAttribute('href').toLowerCase());
        expect(hrefs).toContain('/register');
        expect(hrefs).toContain('/login');
    });

    it('shows the ambient scene, one h1, the pricing link and the languages stat', () => {
        render(<MemoryRouter><Welcome/></MemoryRouter>);
        expect(screen.getByTestId('ambient-loop')).toHaveAttribute('aria-hidden', 'true');
        expect(screen.getAllByRole('heading', {level: 1})).toHaveLength(1);
        const hrefs = screen.getAllByRole('link').map((a) => a.getAttribute('href').toLowerCase());
        expect(hrefs).toContain('/pricing');
        expect(screen.getByText(String(LANGUAGES.length))).toBeInTheDocument();
    });
});
