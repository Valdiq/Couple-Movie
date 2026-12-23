import React from 'react';
import {afterEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';

const auth = vi.hoisted(() => ({current: {}}));
vi.mock('@/lib/AuthContext', () => ({
    useAuth: () => auth.current,
    AuthProvider: ({children}) => children,
}));
vi.mock('./pages.config', () => ({
    pagesConfig: {
        mainPage: 'Home',
        Pages: {
            Home: () => <p>home page</p>,
            Favorites: () => <p>favorites page</p>,
            Welcome: () => <p>welcome page</p>,
            Pricing: () => <p>pricing page</p>,
            'reset-password': () => <p>reset page</p>,
        },
        Layout: ({children}) => <>{children}</>,
    },
}));

import {AuthenticatedApp} from './App';

const renderAt = (path) => render(
    <QueryClientProvider client={new QueryClient()}>
        <MemoryRouter initialEntries={[path]}><AuthenticatedApp/></MemoryRouter>
    </QueryClientProvider>,
);

describe('AuthenticatedApp', () => {
    afterEach(() => localStorage.clear());

    it.each([
        ['while the server has not answered', {isLoadingAuth: true}],
        ['after the server said "not signed in"', {isLoadingAuth: false}],
        ['when the server is unreachable', {isLoadingAuth: false, isServerUnreachable: true}],
    ])('shows a new visitor at the base address the welcome page %s', (_, state) => {
        auth.current = {isServerUnreachable: false, user: null, isAuthenticated: false, ...state};
        renderAt('/');
        expect(screen.getByText('welcome page')).toBeInTheDocument();
        expect(screen.queryByText('home page')).not.toBeInTheDocument();
    });

    it('shows a signed-in user at the base address Home, never the welcome page', () => {
        localStorage.setItem('jwt', 'dummy-token');
        auth.current = {isLoadingAuth: true, isServerUnreachable: false, user: null, isAuthenticated: false};
        const {unmount} = renderAt('/');
        expect(screen.queryByText('welcome page')).not.toBeInTheDocument();
        unmount();
        auth.current = {isLoadingAuth: false, isServerUnreachable: false, user: {}, isAuthenticated: true};
        renderAt('/');
        expect(screen.getByText('home page')).toBeInTheDocument();
    });

    it('shows a retry state on account pages when the server is unreachable', () => {
        const retryAuth = vi.fn();
        auth.current = {isLoadingAuth: false, isServerUnreachable: true, retryAuth};
        renderAt('/Favorites');
        expect(screen.getByText("Can't reach the server")).toBeInTheDocument();
        expect(screen.queryByText(/log in/i)).not.toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: /try again/i}));
        expect(retryAuth).toHaveBeenCalledOnce();
    });

    it.each([['/Pricing', 'pricing page'], ['/reset-password', 'reset page']])(
        'still renders public page %s when the server is unreachable', (path, text) => {
            auth.current = {isLoadingAuth: false, isServerUnreachable: true, retryAuth: vi.fn()};
            renderAt(path);
            expect(screen.getByText(text)).toBeInTheDocument();
        });

    it('renders the 404 page for an unknown path without needing an account', () => {
        auth.current = {isLoadingAuth: false, isServerUnreachable: false, user: null, isAuthenticated: false};
        renderAt('/no-such-page');
        expect(screen.getByText('Page Not Found')).toBeInTheDocument();
    });
});
