import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const service = vi.hoisted(() => ({
    open: vi.fn(), start: vi.fn(), join: vi.fn(), get: vi.fn(), swipe: vi.fn(), end: vi.fn(), addToList: vi.fn(),
    stream: vi.fn(),
}));
vi.mock('@/services/liveSwipeService', () => ({liveSwipeService: service}));
vi.mock('@/services/watchGroupService', () => ({watchGroupService: {getMyGroups: vi.fn().mockResolvedValue([])}}));
const authValue = vi.hoisted(() => ({
    user: {id: 1, partner_id: 2, entitlements: {me: {upgraded: true}, free: {liveSwipeSessionsPerWeek: 2, liveSwipeCardsPerSession: 30}, us: {upgraded: false, swipeFilters: false}}},
    isLoading: false, noteAdded: vi.fn(),
}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => authValue}));

import LiveSwipe from './LiveSwipe';

const film = (id, title) => ({imdbId: id, title, year: '2001', genre: 'Drama', poster: '', runtime: '100 min', imdbRating: 7.1, plot: 'P'});
const VIEW = {
    id: 's1', kind: 'COUPLE', startedByMe: true, myParticipantId: 10, filters: null,
    cards: [film('tt1', 'Glass Meadow'), film('tt2', 'Salt')], mySwipes: {},
    shared: {status: 'ACTIVE', version: 1, cardCount: 2, matches: [],
        participants: [{id: 10, name: 'Ana', swiped: 0}, {id: 11, name: 'Bo', swiped: 0}]},
};

describe('LiveSwipe', () => {
    it('a free plan can deal series (F-10) while the paid filters stay locked', async () => {
        service.open.mockResolvedValue([]);
        service.start.mockResolvedValue({id: 's9'});
        service.join.mockReturnValue(new Promise(() => {}));
        render(<MemoryRouter initialEntries={['/Swipe']}><LiveSwipe/></MemoryRouter>);
        fireEvent.change(await screen.findByLabelText('Show'), {target: {value: 'series'}});
        fireEvent.click(screen.getByRole('button', {name: 'Start swiping'}));
        await waitFor(() => expect(service.start).toHaveBeenCalledWith({kind: 'COUPLE', filters: {content: 'series'}}));
    });

    it('films stay the default and send no filters', async () => {
        service.open.mockResolvedValue([]);
        service.start.mockClear();
        service.start.mockResolvedValue({id: 's9'});
        service.join.mockReturnValue(new Promise(() => {}));
        render(<MemoryRouter initialEntries={['/Swipe']}><LiveSwipe/></MemoryRouter>);
        fireEvent.click(await screen.findByRole('button', {name: 'Start swiping'}));
        await waitFor(() => expect(service.start).toHaveBeenCalledWith({kind: 'COUPLE', filters: undefined}));
    });

    it('a series card says it is a series and how many seasons', async () => {
        service.join.mockResolvedValue({...VIEW, cards: [{...film('tt3', 'Harbour'), type: 'series', seasons: 3, runtime: '50 min'}]});
        service.stream.mockImplementation(() => new Promise(() => {}));
        render(<MemoryRouter initialEntries={['/Swipe?session=s1']}><LiveSwipe/></MemoryRouter>);
        expect(await screen.findByText(/Series · 3 seasons · 2001 · 50 min/)).toBeInTheDocument();
    });

    it('lobby lists the partner\'s session, explains the free plan and locks filters', async () => {
        service.open.mockResolvedValue([{id: 's1', kind: 'COUPLE', startedBy: 'Bo', startedByMe: false, joined: false}]);
        render(<MemoryRouter initialEntries={['/Swipe']}><LiveSwipe/></MemoryRouter>);
        expect(await screen.findByText('Started by Bo')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'Join'})).toHaveAttribute('href', '/Swipe?session=s1');
        expect(screen.getByText('On the free version: 2 live sessions a week, 30 cards each. Duo lifts the limit for both of you.')).toBeInTheDocument();
        expect(screen.getByText(/Filters for genre, year, runtime and mood come with Duo/)).toBeInTheDocument();
    });

    it('session: buttons and arrow keys swipe, and a match from the stream is announced', async () => {
        service.join.mockResolvedValue(VIEW);
        service.swipe.mockResolvedValue({match: false});
        let push;
        service.stream.mockImplementation(({onState}) => {
            push = onState;
            return new Promise(() => {});
        });
        render(<MemoryRouter initialEntries={['/Swipe?session=s1']}><LiveSwipe/></MemoryRouter>);

        fireEvent.click(await screen.findByRole('button', {name: 'Would watch Glass Meadow'}));
        expect(service.swipe).toHaveBeenCalledWith('s1', 'tt1', true);
        const skip = await screen.findByRole('button', {name: 'Skip Salt'});
        fireEvent.keyDown(skip, {key: 'ArrowLeft'});
        expect(service.swipe).toHaveBeenCalledWith('s1', 'tt2', false);

        await waitFor(() => expect(push).toBeTypeOf('function'));
        push({...VIEW.shared, version: 3, matches: [{film: film('tt1', 'Glass Meadow'), matchedAt: '2026-12-15T10:00:00'}]});
        expect(await screen.findByRole('heading', {name: "It's a match!"})).toBeInTheDocument();
        expect(screen.getByRole('status')).toHaveTextContent("It's a match: Glass Meadow");
        // An older state arriving late does not undo the match.
        push({...VIEW.shared, version: 2});
        service.addToList.mockResolvedValue({});
        fireEvent.click(screen.getAllByRole('button', {name: 'Add to our list'})[0]);
        // The film's own page must say "In Couple List" without a reload.
        await waitFor(() => expect(authValue.noteAdded).toHaveBeenCalledWith('couple', 'tt1'));
    });
});
