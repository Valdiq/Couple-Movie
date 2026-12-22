import {describe, expect, it} from 'vitest';
import {providerLink} from './providerLinks';

const TMDB = 'https://www.themoviedb.org/movie/949/watch?locale=PL';

describe('providerLink (R-10)', () => {
    it.each([
        [{id: 8, name: 'Netflix'}, 'https://www.netflix.com/search?q=Gor%C4%85czka'],
        [{id: 9999, name: 'Netflix basic with Ads'}, 'https://www.netflix.com/search?q=Gor%C4%85czka'],
        [{id: 119, name: 'Amazon Prime Video'}, 'https://www.primevideo.com/search?phrase=Gor%C4%85czka'],
        [{id: 350, name: 'Apple TV+'}, 'https://tv.apple.com/search?term=Gor%C4%85czka'],
        [{id: 337, name: 'Disney Plus'}, 'https://www.disneyplus.com/search?q=Gor%C4%85czka'],
        [{id: 1899, name: 'Max'}, 'https://play.max.com/search?q=Gor%C4%85czka'],
        [{id: 1773, name: 'SkyShowtime'}, 'https://www.skyshowtime.com/search?q=Gor%C4%85czka'],
        [{id: 381, name: 'Canal+'}, 'https://www.canalplus.com/search?q=Gor%C4%85czka'],
        [{id: 192, name: 'YouTube'}, 'https://www.youtube.com/results?search_query=Gor%C4%85czka'],
        [{id: 3, name: 'Google Play Movies'}, 'https://play.google.com/store/search?q=Gor%C4%85czka&c=movies'],
        [{id: 35, name: 'Rakuten TV'}, 'https://www.rakuten.tv/search?q=Gor%C4%85czka'],
    ])('links %o to its own search for the title', (provider, href) => {
        expect(providerLink(provider, 'Gorączka', TMDB)).toEqual({href, search: true});
    });

    it('encodes the title so it cannot break out of the query', () => {
        expect(providerLink({id: 8, name: 'Netflix'}, 'Tom & Jerry?x=1#y', TMDB).href)
            .toBe('https://www.netflix.com/search?q=Tom%20%26%20Jerry%3Fx%3D1%23y');
    });

    it('keeps the TMDB page for unknown services or without a title', () => {
        expect(providerLink({id: 505, name: 'Player'}, 'Heat', TMDB)).toEqual({href: TMDB, search: false});
        expect(providerLink({id: 8, name: 'Netflix'}, '  ', TMDB)).toEqual({href: TMDB, search: false});
        expect(providerLink({id: 505, name: 'Player'}, 'Heat', null)).toEqual({href: null, search: false});
    });
});
