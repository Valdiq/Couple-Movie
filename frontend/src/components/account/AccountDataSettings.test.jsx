import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter, Route, Routes} from 'react-router-dom';

const svc = vi.hoisted(() => ({exportData: vi.fn(), deleteAccount: vi.fn(), download: vi.fn()}));
vi.mock('@/services/accountService', () => ({
    accountService: {exportData: svc.exportData, deleteAccount: svc.deleteAccount},
    downloadJson: svc.download,
}));
const auth = vi.hoisted(() => ({user: {email: 'sam@example.com'}, logout: vi.fn()}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth}));

import AccountDataSettings from './AccountDataSettings';

const open = () => render(
    <MemoryRouter initialEntries={['/Profile']}>
        <Routes>
            <Route path="/Profile" element={<AccountDataSettings/>}/>
            <Route path="/" element={<p>start page</p>}/>
        </Routes>
    </MemoryRouter>);

describe('Your data panel (IMP-13)', () => {
    beforeEach(() => vi.clearAllMocks());

    it('downloads the export as a JSON file', async () => {
        svc.exportData.mockResolvedValue({format: 'couple-movie-export', data: {}});
        open();
        fireEvent.click(screen.getByRole('button', {name: 'Download my data'}));
        expect(await screen.findByText('Your data file is downloading.')).toBeInTheDocument();
        expect(svc.download).toHaveBeenCalledWith({format: 'couple-movie-export', data: {}}, expect.stringMatching(/^couple-movie-data-.*\.json$/));
    });

    it('says so when the export fails', async () => {
        svc.exportData.mockRejectedValue(new Error('down'));
        open();
        fireEvent.click(screen.getByRole('button', {name: 'Download my data'}));
        expect(await screen.findByText("We couldn't prepare your data. Please try again.")).toBeInTheDocument();
    });

    it('deletes only after the account email is typed, then signs out', async () => {
        svc.deleteAccount.mockResolvedValue({});
        open();
        fireEvent.click(screen.getByRole('button', {name: 'Delete my account'}));
        const dialog = await screen.findByRole('alertdialog', {name: 'Delete your account?'});
        // Outside the glass card, or the card clips the window and later sections cover it.
        expect(dialog.closest('.glass')).toBeNull();
        const confirm = screen.getByRole('button', {name: 'Delete for good'});
        expect(confirm).toBeDisabled();

        fireEvent.change(screen.getByLabelText(/Type your email sam@example.com/), {target: {value: 'other@example.com'}});
        expect(confirm).toBeDisabled();
        fireEvent.change(screen.getByLabelText(/Type your email/), {target: {value: ' SAM@example.com '}});
        expect(confirm).toBeEnabled();
        fireEvent.click(confirm);

        expect(await screen.findByText('start page')).toBeInTheDocument();
        expect(svc.deleteAccount).toHaveBeenCalledWith('SAM@example.com');
        expect(auth.logout).toHaveBeenCalled();
        expect(dialog).not.toBeInTheDocument();
    });

    it('keeps the account and explains when deletion fails', async () => {
        svc.deleteAccount.mockRejectedValue({response: {status: 503, data: {code: 'UPSTREAM_UNAVAILABLE'}}});
        open();
        fireEvent.click(screen.getByRole('button', {name: 'Delete my account'}));
        fireEvent.change(await screen.findByLabelText(/Type your email/), {target: {value: 'sam@example.com'}});
        fireEvent.click(screen.getByRole('button', {name: 'Delete for good'}));
        expect(await screen.findByRole('alert')).toHaveTextContent('Nothing was deleted');
        expect(auth.logout).not.toHaveBeenCalled();
    });

    it('Cancel closes the dialog without deleting', async () => {
        open();
        fireEvent.click(screen.getByRole('button', {name: 'Delete my account'}));
        fireEvent.click(await screen.findByRole('button', {name: 'Cancel'}));
        await waitFor(() => expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument());
        expect(svc.deleteAccount).not.toHaveBeenCalled();
    });
});
