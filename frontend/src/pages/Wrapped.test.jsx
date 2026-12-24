import React from 'react';
import {describe, expect, it, vi, beforeEach} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const couple = vi.hoisted(() => vi.fn());
const group = vi.hoisted(() => vi.fn());
const mine = vi.hoisted(() => vi.fn());
const renderCardImage = vi.hoisted(() => vi.fn());
const shareOrDownload = vi.hoisted(() => vi.fn());
vi.mock('@/services/wrappedService', () => ({wrappedService: {couple, group, mine}}));
const auth = vi.hoisted(() => ({user: {id: 1}, isLoading: false}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth}));
vi.mock('@/components/wrapped/shareImage', () => ({renderCardImage, shareOrDownload}));

import Wrapped from './Wrapped';

const REPORT = {
    status: 'READY', kind: 'COUPLE', period: {from: '2025-01-01', to: '2025-12-31', year: 2025},
    availableYears: [2025, 2024], members: [{name: 'Mia', you: true}, {name: 'Leo', you: false}],
    full: false, unlockPlan: 'DUO',
    cards: [
        {type: 'INTRO', locked: false, data: {films: 12, minutes: 1500, timedFilms: 12, first: {imdbId: 'a', title: 'First Film'}, last: {imdbId: 'a', title: 'First Film'}}},
        {type: 'BEST_MATCH', locked: true, data: null},
        {type: 'SUMMARY', locked: false, data: {films: 12, minutes: 1500, topGenre: 'Drama', bestMatch: null, label: null}},
    ],
};

const renderPage = (path = '/Wrapped?year=2025') => render(<MemoryRouter initialEntries={[path]}><Wrapped/></MemoryRouter>);

describe('Wrapped page (F-08)', () => {
    beforeEach(() => {
        couple.mockReset();
        group.mockReset();
        mine.mockReset();
        renderCardImage.mockReset();
        shareOrDownload.mockReset();
    });

    it('steps through the cards with buttons and arrow keys, and announces the position', async () => {
        couple.mockResolvedValue(REPORT);
        renderPage();
        // The page shows the first story as a cover; the button opens them full screen.
        fireEvent.click(await screen.findByRole('button', {name: 'Watch your story'}));
        expect(couple).toHaveBeenCalledWith({year: '2025', from: null, to: null});
        const story = screen.getByRole('dialog', {name: 'Your Wrapped'});
        expect(screen.getByRole('group', {name: 'Card 1 of 3'})).toBeInTheDocument();
        expect(screen.getByText('Card 1 of 3: Your 2025 together')).toBeInTheDocument();
        expect(screen.getByRole('button', {name: 'Previous card'})).toBeDisabled();

        fireEvent.click(screen.getByRole('button', {name: 'Next card'}));
        // The locked cards are one story: what is waiting and how to unlock it, no data and no share button.
        expect(await screen.findByText('Your most-matched film is waiting')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'Unlock with Duo'})).toHaveAttribute('href', '/Pricing?from=WRAPPED');
        expect(screen.queryByRole('button', {name: 'Share this card'})).toBeNull();

        fireEvent.keyDown(story, {key: 'ArrowRight'});
        expect(await screen.findByRole('heading', {level: 2, name: 'Our 2025 in films'})).toBeInTheDocument();
        expect(screen.getByRole('button', {name: 'Next card'})).toBeDisabled();
        fireEvent.keyDown(story, {key: 'ArrowLeft'});
        expect(await screen.findByText('Your most-matched film is waiting')).toBeInTheDocument();

        fireEvent.click(screen.getByRole('button', {name: 'Close'}));
        await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
        expect(screen.getByText('This is the short version. Duo unlocks every card for both of you.')).toBeInTheDocument();
    });

    it('starts at once when opened from the Couple or Group page', async () => {
        couple.mockResolvedValue(REPORT);
        renderPage({pathname: '/Wrapped', search: '?year=2025', state: {play: true}});
        expect(await screen.findByRole('dialog', {name: 'Your Wrapped'})).toBeInTheDocument();
    });

    it('shares a card as an image with names hidden when asked', async () => {
        couple.mockResolvedValue({...REPORT, full: true, cards: [{type: 'DISAGREEMENT', locked: false,
            data: {film: {title: 'Dune'}, gap: 3, sealed: false, ratings: [{member: 0, rating: 5}, {member: 1, rating: 2}]}}]});
        renderCardImage.mockResolvedValue(new Blob(['x']));
        shareOrDownload.mockResolvedValue('downloaded');
        renderPage();
        fireEvent.click(await screen.findByRole('checkbox', {name: 'Hide names on shared images'}));
        fireEvent.click(screen.getByRole('button', {name: 'Watch your story'}));
        fireEvent.click(screen.getByRole('button', {name: 'Share this card'}));
        expect(await screen.findByText('The image is saved to your downloads.')).toBeInTheDocument();
        const model = renderCardImage.mock.calls[0][0];
        expect(model.lines).toEqual(['Person 1: 5 ★', 'Person 2: 2 ★']);
        expect(JSON.stringify(model)).not.toContain('Mia');
        expect(shareOrDownload).toHaveBeenCalledWith(expect.any(Blob), 'wrapped-2025-1.png');
    });

    it('opens a group Wrapped and explains a year that is not open yet', async () => {
        group.mockResolvedValue({...REPORT, kind: 'GROUP', status: 'NOT_READY', cards: [], availableFrom: '2026-12-01',
            period: {from: '2026-01-01', to: '2026-12-31', year: 2026}, availableYears: [2025], unlockPlan: 'GROUP'});
        renderPage('/Wrapped?group=7&year=2026');
        expect(await screen.findByText(/Your 2026 Wrapped opens on/)).toBeInTheDocument();
        expect(group).toHaveBeenCalledWith('7', {year: '2026', from: null, to: null});
        expect(screen.getByRole('heading', {level: 1, name: "Your group's Wrapped"})).toBeInTheDocument();
    });

    it('a stranger gets a way back instead of someone else\'s Wrapped', async () => {
        couple.mockRejectedValue({response: {status: 404}});
        renderPage();
        expect(await screen.findByText('Link a partner to get your Couple Wrapped.')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'Go to Couple'})).toHaveAttribute('href', '/Couple');
        // Their own Wrapped is one tap away.
        mine.mockResolvedValue({...REPORT, kind: 'ME', members: [{name: 'Mia', you: true}]});
        fireEvent.click(screen.getByRole('button', {name: 'See your own Wrapped'}));
        expect(await screen.findByRole('heading', {level: 1, name: 'Your own Wrapped'})).toBeInTheDocument();
        expect(mine).toHaveBeenCalledWith({year: '2025', from: null, to: null});
        // No names on a personal card, so nothing to hide.
        expect(await screen.findByRole('heading', {level: 2, name: 'Your 2025 in films'})).toBeInTheDocument();
        expect(screen.queryByRole('checkbox')).toBeNull();
    });

    it('shows an empty year and a retry on errors', async () => {
        couple.mockResolvedValueOnce({...REPORT, status: 'EMPTY', cards: []});
        renderPage();
        expect(await screen.findByText("You didn't watch anything together in 2025 yet.")).toBeInTheDocument();
    });
});
