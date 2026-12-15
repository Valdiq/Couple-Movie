import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const invites = vi.hoisted(() => ({preview: vi.fn(), joinAsGuest: vi.fn(), accept: vi.fn(), guestClient: vi.fn()}));
const guest = vi.hoisted(() => ({guest: true, load: vi.fn(), swipe: vi.fn(), stream: vi.fn()}));
vi.mock('@/services/inviteService', async (original) => ({
    ...(await original()), inviteService: invites,
}));
vi.mock('@/services/liveSwipeService', () => ({liveSwipeService: {}, streamEvents: vi.fn()}));
vi.mock('@/services/watchGroupService', () => ({watchGroupService: {getMyGroups: vi.fn().mockResolvedValue([])}}));
const authValue = vi.hoisted(() => ({user: null}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => authValue}));

import Invite from './Invite';

const film = (id, title) => ({imdbId: id, title, year: '2001', genre: 'Drama', poster: '', runtime: '100 min', imdbRating: 7.1, plot: 'P'});
const VIEW = {
    id: 's1', kind: 'INVITE', startedByMe: false, myParticipantId: 11, filters: null,
    cards: [film('tt1', 'Glass Meadow')], mySwipes: {},
    shared: {status: 'ACTIVE', version: 1, cardCount: 1, matches: [{film: film('tt9', 'Old Match'), matchedAt: '2026-12-15T10:00:00'}],
        participants: [{id: 10, name: 'Ana', swiped: 0, guest: false}, {id: 11, name: 'Sam', swiped: 0, guest: true}]},
};

const open = (hash = '#tok123') => render(<MemoryRouter initialEntries={[`/invite${hash}`]}><Invite/></MemoryRouter>);

describe('Invite (F-01)', () => {
    beforeEach(() => {
        localStorage.clear();
        vi.clearAllMocks();
        authValue.user = null;
        invites.guestClient.mockReturnValue(guest);
        guest.load.mockResolvedValue(VIEW);
        guest.stream.mockReturnValue(new Promise(() => {}));
    });

    it('a guest gives only a name, then swipes without end, list or invite controls, and is offered sign-up', async () => {
        invites.preview.mockResolvedValue({inviterName: 'Ana', kind: 'INVITE'});
        invites.joinAsGuest.mockResolvedValue({guestToken: 'g1', sessionId: 's1', expiresAt: '2099-01-01T00:00:00', view: VIEW});
        open();
        expect(await screen.findByRole('heading', {name: 'Ana invited you to swipe films'})).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: 'Join as a guest'}));
        expect(await screen.findByRole('alert')).toHaveTextContent('Enter your name.');
        fireEvent.change(screen.getByLabelText('Your name'), {target: {value: 'Sam'}});
        fireEvent.click(screen.getByRole('button', {name: 'Join as a guest'}));

        await waitFor(() => expect(invites.joinAsGuest).toHaveBeenCalledWith('tok123', 'Sam'));
        expect(invites.guestClient).toHaveBeenCalledWith('g1');
        expect(JSON.parse(localStorage.getItem('cm_guest_invite'))).toMatchObject({inviteToken: 'tok123', guestToken: 'g1'});
        expect(await screen.findByRole('button', {name: 'Would watch Glass Meadow'})).toBeInTheDocument();
        expect(screen.getByText('(guest)')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'Sign up with email'})).toHaveAttribute('href', '/register');
        expect(screen.queryByRole('button', {name: 'End session'})).toBeNull();
        expect(screen.queryByRole('button', {name: 'Add to our list'})).toBeNull();
        expect(screen.queryByRole('button', {name: 'Create invite link'})).toBeNull();

        fireEvent.click(screen.getByRole('button', {name: 'Would watch Glass Meadow'}));
        expect(guest.swipe).toHaveBeenCalledWith('s1', 'tt1', true);
    });

    it('an unusable link says so without details', async () => {
        invites.preview.mockRejectedValue({response: {status: 404}});
        open();
        expect(await screen.findByRole('heading', {name: 'This link does not work'})).toBeInTheDocument();
    });

    it('a signed-in invitee joins as themselves', async () => {
        authValue.user = {id: 5};
        invites.preview.mockResolvedValue({inviterName: 'Ana', kind: 'COUPLE'});
        invites.accept.mockResolvedValue({sessionId: 's1', partnerLinked: false});
        open();
        fireEvent.click(await screen.findByRole('button', {name: 'Join'}));
        await waitFor(() => expect(invites.accept).toHaveBeenCalledWith('tok123'));
    });
});
