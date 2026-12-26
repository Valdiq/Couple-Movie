import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const register = vi.hoisted(() => vi.fn(async () => {}));
vi.mock('@/entities/User', () => ({User: {register}}));

import Register from './Register';

const fill = (firstname) => {
    const {container} = render(<MemoryRouter><Register/></MemoryRouter>);
    const values = {firstname, lastname: "O'Neil-Kowalska ", username: 'olena', email: 'olena@example.com', password: 'long enough'};
    Object.entries(values).forEach(([id, value]) => fireEvent.change(container.querySelector(`#${id}`), {target: {value}}));
    fireEvent.submit(container.querySelector('form'));
};

describe('Register', () => {
    beforeEach(() => register.mockClear());

    it.each(['Олена', 'Łucja', 'José', 'Anna Maria'])('accepts the name %s', async (name) => {
        fill(name);
        await waitFor(() => expect(register).toHaveBeenCalledWith(name, "O'Neil-Kowalska", 'olena', 'olena@example.com', 'long enough'));
    });

    it.each(['R2D2', 'evil.com', '<b>'])('refuses the name %s', async (name) => {
        fill(name);
        expect(await screen.findByText(/First name can contain only letters/)).toBeInTheDocument();
        expect(register).not.toHaveBeenCalled();
    });
});
