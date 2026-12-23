import React from 'react';
import {describe, expect, it, vi, beforeEach} from 'vitest';
import {render, screen, fireEvent, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const list = vi.hoisted(() => vi.fn());
const seal = vi.hoisted(() => vi.fn());
vi.mock('@/services/sealedRatingService', () => ({sealedRatingService: {list, seal}}));

import SealedRating, {useSealedRatings} from './SealedRating';

const FILM = {imdbId: 'tt1', title: 'Static Orbit'};
const DUE = '2026-12-26T10:00:00';
const person = (over) => ({userId: 1, name: 'Mia', me: true, sealed: false, rating: null, note: null, ...over});
const round = (state, people, over = {}) => ({imdbId: 'tt1', title: FILM.title, state, openedAt: '2026-12-19T10:00:00',
    revealDueAt: DUE, revealedAt: state === 'REVEALED' ? '2026-12-19T11:00:00' : null, timedOut: false, people, ...over});

function Harness({onRevealed}) {
    const sealed = useSealedRatings({kind: 'couple'}, onRevealed);
    return <SealedRating film={FILM} sealed={sealed}/>;
}

const renderIt = (props = {}, path = '/Couple') => render(<MemoryRouter initialEntries={[path]}><Harness {...props}/></MemoryRouter>);

describe('SealedRating (F-07)', () => {
    beforeEach(() => {
        list.mockReset();
        seal.mockReset();
    });

    it('locked plans see a sample and an unlock link', async () => {
        list.mockResolvedValue({entitled: false, unlockPlan: 'DUO', rounds: []});
        renderIt();
        fireEvent.click(await screen.findByRole('button', {name: 'Rate in secret'}));
        expect(await screen.findByRole('link', {name: 'Unlock with Duo'})).toHaveAttribute('href', '/Pricing?from=SEALED');
        expect(screen.queryByRole('button', {name: 'Seal my rating'})).not.toBeInTheDocument();
    });

    it('seals a rating with a note and shows the partner as waiting, never a value', async () => {
        list.mockResolvedValue({entitled: true, unlockPlan: 'DUO', rounds: []});
        seal.mockResolvedValue(round('SEALED', [person({sealed: true, rating: 4, note: 'Loved it'}),
            person({userId: 2, name: 'Anna', me: false})]));
        renderIt();
        fireEvent.click(await screen.findByRole('button', {name: 'Rate in secret'}));
        fireEvent.click(await screen.findByRole('button', {name: 'Seal my rating'}));
        expect(await screen.findByRole('alert')).toHaveTextContent('Choose at least half a star.');
        expect(seal).not.toHaveBeenCalled();

        fireEvent.click(screen.getByRole('button', {name: 'Rate 4 out of 5'}));
        fireEvent.change(screen.getByLabelText('One line about it (optional)'), {target: {value: ' Loved it '}});
        fireEvent.click(screen.getByRole('button', {name: 'Seal my rating'}));
        await waitFor(() => expect(seal).toHaveBeenCalledWith({kind: 'couple'}, 'tt1', 4, 'Loved it'));
        expect(await screen.findByText('Your sealed rating: 4 ★')).toBeInTheDocument();
        expect(screen.getByText('Waiting…')).toBeInTheDocument();
        expect(screen.getByRole('button', {name: 'Change my rating'})).toBeInTheDocument();
    });

    it('tells whose turn it is and reveals both ratings together', async () => {
        list.mockResolvedValue({entitled: true, unlockPlan: 'DUO', rounds: [round('SEALED', [person(),
            person({userId: 2, name: 'Anna', me: false, sealed: true})])]});
        const revealed = round('REVEALED', [person({sealed: true, rating: 4.5}),
            person({userId: 2, name: 'Anna', me: false, sealed: true, rating: 3, note: 'Too long'})]);
        seal.mockResolvedValue(revealed);
        const onRevealed = vi.fn();
        renderIt({onRevealed});
        fireEvent.click(await screen.findByRole('button', {name: 'Anna sealed · your turn'}));
        fireEvent.click(await screen.findByRole('button', {name: 'Rate 4.5 out of 5'}));
        fireEvent.click(screen.getByRole('button', {name: 'Seal my rating'}));
        expect(await screen.findByRole('heading', {name: 'The reveal'})).toBeInTheDocument();
        expect(screen.getByRole('img', {name: 'Anna: 3 out of 5 stars'})).toBeInTheDocument();
        expect(screen.getByRole('img', {name: 'You: 4.5 out of 5 stars'})).toBeInTheDocument();
        expect(screen.getByText('“Too long”')).toBeInTheDocument();
        expect(screen.getByText('1.5 ★ apart')).toBeInTheDocument();
        expect(onRevealed).toHaveBeenCalled();
    });

    it('opens the film from a notification link and says when nobody else rated in time', async () => {
        list.mockResolvedValue({entitled: true, unlockPlan: 'DUO', rounds: [round('REVEALED', [person({sealed: true, rating: 2}),
            person({userId: 2, name: 'Anna', me: false})], {timedOut: true})]});
        renderIt({}, '/Couple?sealed=tt1');
        expect(await screen.findByRole('heading', {name: 'The reveal'})).toBeInTheDocument();
        expect(screen.getByText('No rating')).toBeInTheDocument();
        expect(screen.getByText('Revealed after 7 days. Not everyone rated.')).toBeInTheDocument();
    });
});
