import {describe, expect, it} from 'vitest';
import {browserCountry, countryName} from './region';

describe('browserCountry (F-03)', () => {
    it('takes the region of the first tag that has one', () => {
        expect(browserCountry(['pl', 'en-GB', 'de-DE'])).toBe('GB');
        expect(browserCountry(['zh-Hant-TW'])).toBe('TW');
    });

    it('falls back to the usual country of the language, else nothing', () => {
        expect(browserCountry(['uk'])).toBe('UA');
        expect(browserCountry(['pt'])).toBe('BR');
        expect(browserCountry(['en'])).toBeUndefined();
        expect(browserCountry([])).toBeUndefined();
    });

    it('names countries and survives bad codes', () => {
        expect(countryName('PL', 'en')).toBe('Poland');
        expect(countryName('', 'en')).toBe('');
    });
});
