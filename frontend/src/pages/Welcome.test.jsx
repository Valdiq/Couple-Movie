import React from 'react';
import {beforeAll, describe, expect, it, vi} from 'vitest';
import {render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';
import Welcome from './Welcome';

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
});
