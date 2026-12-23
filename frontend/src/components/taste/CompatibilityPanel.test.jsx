import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const couple = vi.hoisted(() => vi.fn());
const group = vi.hoisted(() => vi.fn());
vi.mock('@/services/tasteService', () => ({tasteService: {couple, group}}));

import CompatibilityPanel from './CompatibilityPanel';

const MEMBERS = [
    {id: 1, name: 'Mia', films: 12, ready: true, you: true},
    {id: 2, name: 'Anna', films: 9, ready: true, you: false},
];
const READY = {
    status: 'READY', score: 78, change: 4, members: MEMBERS, minFilms: 5,
    reasons: [{type: 'SHARED_GENRE', genre: 'Thriller'}, {type: 'SHARED_DECADE', decade: '1990s'}],
    history: [{day: '2026-12-01', score: 74}, {day: '2026-12-19', score: 78}],
    unlockPlan: 'DUO',
};

const renderPanel = (props = {}) => render(<MemoryRouter><CompatibilityPanel {...props}/></MemoryRouter>);

describe('CompatibilityPanel', () => {
    it('shows the score, why, and how it changed', async () => {
        couple.mockResolvedValueOnce({...READY, insightsUnlocked: false, insights: null,
            teaser: {sharedGenres: 3, bridges: 2, people: 1}});
        renderPanel();
        expect(await screen.findByRole('img', {name: '78% taste match'})).toBeInTheDocument();
        expect(screen.getByText('You both love Thriller films.')).toBeInTheDocument();
        expect(screen.getByText('You share a soft spot for films from the 1990s.')).toBeInTheDocument();
        expect(screen.getByText('+4 since last week')).toBeInTheDocument();
        expect(screen.getByRole('img', {name: 'Taste match over the last 2 days, from 74% to 78%'})).toBeInTheDocument();
    });

    it('locked insights show what is waiting and an unlock link, not a dead end', async () => {
        couple.mockResolvedValueOnce({...READY, insightsUnlocked: false, insights: null,
            teaser: {sharedGenres: 3, bridges: 2, people: 1}});
        renderPanel();
        expect(await screen.findByText('Shared genres: 3 · Bridge films: 2 · Shared directors and actors: 1')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'Unlock with Duo'})).toHaveAttribute('href', '/Pricing?from=TASTE');
        expect(screen.queryByText('Taste insights')).not.toBeInTheDocument();
    });

    it('unlocked insights show overlaps, bridges, people and the match of the week', async () => {
        couple.mockResolvedValueOnce({...READY, insightsUnlocked: true, teaser: null, insights: {
            genres: [{key: 'Thriller', percents: [60, 40]}],
            moods: [{key: 'thrilling', percents: [70, 50]}],
            decades: [{key: '1990s', percents: [80, 30]}],
            bridges: [{imdbId: 'tt1', title: 'Heat', year: '1995', lovedBy: 1}],
            people: [{name: 'Jo Director', role: 'DIRECTOR', counts: [2, 1]}],
            matchOfTheWeek: {imdbId: 'tt2', title: 'Zodiac', year: '2007', genres: ['Thriller']},
        }});
        renderPanel();
        expect(await screen.findByText('Taste insights')).toBeInTheDocument();
        expect(screen.getByText('You: 60%')).toBeInTheDocument();
        expect(screen.getByText('Anna: 40%')).toBeInTheDocument();
        expect(screen.getByText('Thrilling')).toBeInTheDocument();
        expect(screen.getByText('1990s')).toBeInTheDocument();
        expect(screen.getByText('Heat (1995)')).toBeInTheDocument();
        expect(screen.getByText('Anna loved it')).toBeInTheDocument();
        expect(screen.getByText('Jo Director')).toBeInTheDocument();
        expect(screen.getByText('Zodiac (2007)')).toBeInTheDocument();
        expect(screen.queryByRole('link', {name: 'Unlock with Duo'})).not.toBeInTheDocument();
    });

    it('a cold start asks to rate or import, with each person\'s progress', async () => {
        couple.mockResolvedValueOnce({status: 'COLD_START', score: null, members: [
            {...MEMBERS[0], films: 6}, {...MEMBERS[1], films: 2, ready: false}], minFilms: 5, reasons: [],
        history: [], insightsUnlocked: false, unlockPlan: 'DUO', insights: null, teaser: null});
        renderPanel();
        expect(await screen.findByText('Not enough films yet')).toBeInTheDocument();
        expect(screen.getByText('You: 5 of 5 films')).toBeInTheDocument();
        expect(screen.getByText('Anna: 2 of 5 films')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'Rate films'})).toHaveAttribute('href', '/Favorites');
        expect(screen.getByRole('link', {name: 'Import from Letterboxd or IMDb'})).toHaveAttribute('href', '/Import');
    });

    it('loads a group by id and offers the Group plan', async () => {
        group.mockResolvedValueOnce({...READY, unlockPlan: 'GROUP', reasons: [{type: 'SHARED_GENRE', genre: 'Comedy'}],
            insightsUnlocked: false, insights: null, teaser: {sharedGenres: 1, bridges: 0, people: 0}});
        renderPanel({groupId: 7});
        expect(await screen.findByText('You all love Comedy films.')).toBeInTheDocument();
        expect(group).toHaveBeenCalledWith(7);
        expect(screen.getByRole('link', {name: 'Unlock with the Group plan'})).toBeInTheDocument();
    });

    it('renders nothing without a partner (404) and offers a retry on other errors', async () => {
        couple.mockRejectedValueOnce({response: {status: 404}});
        const {container} = renderPanel();
        await vi.waitFor(() => expect(container).toBeEmptyDOMElement());

        couple.mockRejectedValueOnce({response: {status: 500}});
        renderPanel();
        expect(await screen.findByRole('button', {name: 'Try again'})).toBeInTheDocument();
    });
});
