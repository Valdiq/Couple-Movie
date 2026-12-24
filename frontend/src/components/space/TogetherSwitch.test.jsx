import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {render, screen, within} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const auth = vi.hoisted(() => ({user: {id: 1}, userFavorites: [], isAuthenticated: true}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth, useAuthUser: () => auth.user}));
vi.mock('@/components/chat/ChatWidget', () => ({default: () => null}));

import Layout from '@/Layout';

const show = (page) => render(<MemoryRouter><Layout currentPageName={page}><p>page</p></Layout></MemoryRouter>);
const tabs = () => within(screen.getByRole('navigation', {name: 'Main pages'})).getAllByRole('link');

describe('the phone tab bar', () => {
    beforeEach(() => localStorage.clear());

    it('has five tabs; Together opens the shared space used last', () => {
        const {unmount} = show('Home');
        expect(tabs().map((a) => a.textContent)).toEqual(['Home', 'Search', 'Swipe', 'Together', 'Favorites']);
        expect(tabs()[3]).toHaveAttribute('href', '/Couple');
        expect(screen.queryByRole('navigation', {name: 'Couple or group'})).toBeNull();
        unmount();

        const group = show('Group');
        expect(tabs()[3]).toHaveAttribute('aria-current', 'page');
        const spaces = within(screen.getByRole('navigation', {name: 'Couple or group'}));
        expect(spaces.getByRole('link', {name: 'Couple'})).toHaveAttribute('href', '/Couple');
        expect(spaces.getByRole('link', {name: 'Group'})).toHaveAttribute('aria-current', 'page');
        group.unmount();

        show('Search');
        expect(tabs()[3]).toHaveAttribute('href', '/Group');
    });
});
