import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';

const svc = vi.hoisted(() => ({
    notForMe: vi.fn(), undoNotForMe: vi.fn(), summary: vi.fn(), setHideDays: vi.fn(), reset: vi.fn(),
}));
vi.mock('@/services/skipService', () => ({skipService: svc}));

import NotForMe from './NotForMe';
import SkipSettings from './SkipSettings';

const SUMMARY = {total: 3, bySource: {LIVE_SWIPE: 2, SURPRISE: 0, NOT_FOR_ME: 1, IMPORT: 0}, hideDays: 30};

describe('NotForMe (F-09)', () => {
    beforeEach(() => vi.clearAllMocks());

    it('hides the card, offers undo with focus on it, and undo brings the card back', async () => {
        svc.notForMe.mockResolvedValue({});
        svc.undoNotForMe.mockResolvedValue({});
        render(<NotForMe movieId="tt1" title="Heat"><p>card Heat</p></NotForMe>);

        fireEvent.click(screen.getByRole('button', {name: 'Not for me: Heat'}));
        expect(await screen.findByText('Got it. Fewer films like Heat.')).toBeInTheDocument();
        expect(svc.notForMe).toHaveBeenCalledWith('tt1');
        expect(screen.queryByText('card Heat')).not.toBeInTheDocument();
        const undo = screen.getByRole('button', {name: 'Undo: show Heat again'});
        await waitFor(() => expect(undo).toHaveFocus());

        fireEvent.click(undo);
        expect(await screen.findByText('card Heat')).toBeInTheDocument();
        expect(svc.undoNotForMe).toHaveBeenCalledWith('tt1');
    });

    it('keeps the card and says so when the call fails', async () => {
        svc.notForMe.mockRejectedValue(new Error('down'));
        render(<NotForMe movieId="tt1" title="Heat"><p>card Heat</p></NotForMe>);
        fireEvent.click(screen.getByRole('button', {name: 'Not for me: Heat'}));
        expect(await screen.findByRole('alert')).toHaveTextContent("That didn't work");
        expect(screen.getByText('card Heat')).toBeInTheDocument();
    });
});

describe('SkipSettings (F-09)', () => {
    beforeEach(() => vi.clearAllMocks());

    it('shows what was learnt, changes how long a skip hides a film, and resets after confirming', async () => {
        svc.summary.mockResolvedValue(SUMMARY);
        svc.setHideDays.mockResolvedValue({...SUMMARY, hideDays: 0});
        svc.reset.mockResolvedValue({total: 0, bySource: {}, hideDays: 0});
        render(<SkipSettings/>);

        expect(await screen.findByText('Learning from 3 skips in the last 6 months')).toBeInTheDocument();
        expect(screen.getByText('2 left swipes in live swipe')).toBeInTheDocument();
        expect(screen.getByText('1 film marked Not for me')).toBeInTheDocument();
        expect(screen.queryByText(/Surprise Me$/)).not.toBeInTheDocument();

        const select = screen.getByLabelText('Keep a skipped film out of your picks for');
        expect(select).toHaveValue('30');
        fireEvent.change(select, {target: {value: '0'}});
        await waitFor(() => expect(svc.setHideDays).toHaveBeenCalledWith(0));
        expect(select).toHaveValue('0');

        fireEvent.click(screen.getByRole('button', {name: "Reset what you've taught us"}));
        expect(svc.reset).not.toHaveBeenCalled();
        fireEvent.click(screen.getByRole('button', {name: 'Yes, reset'}));
        expect(await screen.findByRole('status')).toHaveTextContent('Your recommendations start fresh');
        expect(screen.getByText('Learning from 0 skips in the last 6 months')).toBeInTheDocument();
        expect(screen.getByRole('button', {name: "Reset what you've taught us"})).toBeDisabled();
    });

    it('says when the panel cannot load', async () => {
        svc.summary.mockRejectedValue(new Error('down'));
        render(<SkipSettings/>);
        expect(await screen.findByRole('alert')).toHaveTextContent("We couldn't load this");
    });
});
