import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';

const svc = vi.hoisted(() => ({forFilm: vi.fn(), settings: vi.fn(), saveSettings: vi.fn(), catalog: vi.fn()}));
vi.mock('@/services/watchService', () => ({watchService: svc}));

import WhereToWatch from './WhereToWatch';
import WatchSettings from './WatchSettings';

const LINK = 'https://www.themoviedb.org/movie/949/watch?locale=PL';
const NETFLIX = {id: 8, name: 'Netflix', logoUrl: 'https://image.tmdb.org/t/p/w92/n.jpg', mine: true};
const PLAYER = {id: 505, name: 'Player', logoUrl: null, mine: false};
const APPLE = {id: 2, name: 'Apple TV', logoUrl: null, mine: false};
const FILM = {available: true, country: 'PL', link: LINK, stream: [NETFLIX], free: [], rent: [PLAYER], buy: [],
    onMyServices: true, attribution: 'Streaming data provided by JustWatch'};

describe('WhereToWatch (F-03)', () => {
    beforeEach(() => vi.clearAllMocks());

    it('lists providers by group, links known services to their search, others to TMDB, marks yours, credits JustWatch', async () => {
        svc.forFilm.mockResolvedValue(FILM);
        render(<WhereToWatch imdbId="tt0113277" title="Gorączka"/>);
        const netflix = await screen.findByRole('link', {name: /Find this title on Netflix/});
        expect(netflix).toHaveAttribute('href', 'https://www.netflix.com/search?q=Gor%C4%85czka');
        expect(netflix).toHaveAttribute('target', '_blank');
        expect(netflix).toHaveAttribute('rel', 'noopener noreferrer');
        expect(netflix).toHaveAccessibleName(/Yours$/);
        expect(screen.getByRole('link', {name: /Player: see the offer on TMDB/})).toHaveAttribute('href', LINK);
        expect(screen.getByRole('heading', {name: 'Stream'})).toBeInTheDocument();
        expect(screen.getByRole('heading', {name: 'Rent'})).toBeInTheDocument();
        expect(screen.queryByRole('heading', {name: 'Buy'})).not.toBeInTheDocument();
        expect(screen.getByText('in Poland')).toBeInTheDocument();
        expect(screen.getByText('On your services')).toBeInTheDocument();
        expect(screen.getByText(/Streaming data provided by/)).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'JustWatch'})).toHaveAttribute('href', 'https://www.justwatch.com/');
        expect(svc.forFilm.mock.calls[0][0]).toBe('tt0113277');
    });

    it('one row for the same shops to rent and buy, and long rows open on a tap', async () => {
        const shops = Array.from({length: 8}, (_, i) => ({id: 100 + i, name: `Shop ${i}`, logoUrl: null, mine: false}));
        svc.forFilm.mockResolvedValue({...FILM, rent: shops, buy: [...shops].reverse()});
        render(<WhereToWatch imdbId="tt0113277" title="Heat"/>);
        expect(await screen.findByRole('heading', {name: 'Rent or buy'})).toBeInTheDocument();
        expect(screen.queryByRole('heading', {name: 'Buy'})).toBeNull();
        expect(screen.queryByRole('link', {name: /Shop 7/})).toBeNull();
        fireEvent.click(screen.getByRole('button', {name: '+2 more'}));
        expect(screen.getByRole('link', {name: /Shop 7/})).toBeInTheDocument();
    });

    it('says so when nothing is offered, still with the credit', async () => {
        svc.forFilm.mockResolvedValue({...FILM, stream: [], rent: [], onMyServices: false});
        render(<WhereToWatch imdbId="tt1"/>);
        expect(await screen.findByText('Not available to stream, rent or buy in Poland right now.')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'JustWatch'})).toBeInTheDocument();
    });

    it('shows nothing without provider data (no TMDB key) and a quiet line when loading fails', async () => {
        svc.forFilm.mockResolvedValue({available: false, country: 'US'});
        const {container} = render(<WhereToWatch imdbId="tt1"/>);
        await waitFor(() => expect(container).toBeEmptyDOMElement());

        svc.forFilm.mockRejectedValue(new Error('down'));
        render(<WhereToWatch imdbId="tt2"/>);
        expect(await screen.findByText("We couldn't load where to watch right now.")).toBeInTheDocument();
    });
});

describe('WatchSettings (F-03)', () => {
    beforeEach(() => vi.clearAllMocks());

    it('saves the country and toggles services', async () => {
        svc.settings.mockResolvedValue({available: true, country: null, services: []});
        svc.catalog.mockResolvedValue({available: true, country: 'US', countries: ['PL', 'US'], providers: [NETFLIX, APPLE]});
        svc.saveSettings.mockImplementation(async (country, services) => ({available: true, country, services}));
        render(<WatchSettings/>);

        fireEvent.click(await screen.findByRole('checkbox', {name: 'Netflix'}));
        await waitFor(() => expect(svc.saveSettings).toHaveBeenCalledWith(null, [NETFLIX]));
        expect(screen.getByRole('checkbox', {name: 'Netflix'})).toBeChecked();
        expect(screen.getByText('1 selected')).toBeInTheDocument();

        fireEvent.change(screen.getByLabelText('Country'), {target: {value: 'PL'}});
        await waitFor(() => expect(svc.saveSettings).toHaveBeenLastCalledWith('PL', [NETFLIX]));
        await waitFor(() => expect(svc.catalog).toHaveBeenLastCalledWith('PL'));

        fireEvent.change(screen.getByLabelText('Find a service'), {target: {value: 'zzz'}});
        expect(screen.getByText('No service matches.')).toBeInTheDocument();
    });

    it('keeps the old choice and says so when saving fails', async () => {
        svc.settings.mockResolvedValue({available: true, country: null, services: []});
        svc.catalog.mockResolvedValue({available: true, country: 'US', countries: ['US'], providers: [NETFLIX]});
        svc.saveSettings.mockRejectedValue(new Error('down'));
        render(<WatchSettings/>);
        fireEvent.click(await screen.findByRole('checkbox', {name: 'Netflix'}));
        expect(await screen.findByRole('alert')).toHaveTextContent("That didn't work");
        expect(screen.getByRole('checkbox', {name: 'Netflix'})).not.toBeChecked();
    });

    it('explains when streaming information is unavailable', async () => {
        svc.settings.mockResolvedValue({available: false, country: null, services: []});
        render(<WatchSettings/>);
        expect(await screen.findByText("Streaming information isn't available right now.")).toBeInTheDocument();
        expect(svc.catalog).not.toHaveBeenCalled();
    });
});
