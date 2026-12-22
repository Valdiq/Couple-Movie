import {describe, expect, it} from 'vitest';
import i18n from '../i18n';
import {genreNames, runtimeText} from './filmText';

describe('film texts', () => {
    it('translates genres and the length', async () => {
        await i18n.changeLanguage('uk');
        const t = i18n.getFixedT('uk', 'movie');
        expect(genreNames(t, 'Drama, Romance, Cooking')).toEqual(['Драма', 'Мелодрама', 'Cooking']);
        expect(runtimeText(t, '101 min')).toBe('101 хв');
        expect(runtimeText(t, '1h 41m')).toBe('1h 41m');
        expect(genreNames(t, 'N/A')).toEqual([]);
        expect(runtimeText(t, 'N/A')).toBe('');
        await i18n.changeLanguage('en');
    });
});
