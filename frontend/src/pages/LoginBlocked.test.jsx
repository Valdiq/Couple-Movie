import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const login = vi.hoisted(() => vi.fn());
vi.mock('@/lib/AuthContext', () => ({useAuth: () => ({login})}));

import Login from './Login';

const open = (address) => render(<MemoryRouter initialEntries={[address]}><Login/></MemoryRouter>);

describe('Signing in to a paused or banned account', () => {
    beforeEach(() => {
        login.mockReset();
    });

    it('says until when after Google sign-in, and where to write', () => {
        open('/login?error=account_paused&until=2026-12-28T12:00:00Z');
        expect(screen.getByRole('alert')).toHaveTextContent(/paused until .*28/);
        expect(screen.getByRole('link', {name: 'couplemovie.info@gmail.com'})).toHaveAttribute('href', 'mailto:couplemovie.info@gmail.com');
    });

    it('copes with a broken date in the address', () => {
        open('/login?error=account_paused&until=<b>x');
        expect(screen.getByRole('alert')).toHaveTextContent('Your account is paused.');
    });

    it('explains a ban after the form', async () => {
        login.mockRejectedValue({response: {data: {code: 'ACCOUNT_BANNED'}}});
        open('/login');
        fireEvent.change(screen.getByLabelText('Email'), {target: {value: 'a@example.com'}});
        fireEvent.change(screen.getByLabelText('Password'), {target: {value: 'secret-word'}});
        fireEvent.submit(screen.getByLabelText('Password').closest('form'));
        expect(await screen.findByRole('alert')).toHaveTextContent('Your account is closed.');
    });
});
