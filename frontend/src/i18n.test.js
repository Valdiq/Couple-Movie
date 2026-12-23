import {afterEach, describe, expect, it} from 'vitest';
import i18n, {currentLanguage, toSupported, STORAGE_KEY} from '@/i18n';
import api, {translateProblem} from '@/api/axios';

describe('i18n (P5.2)', () => {
    afterEach(async () => {
        await i18n.changeLanguage('en');
    });

    it('maps browser language tags to supported languages', () => {
        expect(toSupported('es-MX')).toBe('es');
        expect(toSupported('fr-CA')).toBe('fr');
        expect(toSupported('uk-UA')).toBe('uk');
        expect(toSupported('en-GB')).toBe('en');
        expect(toSupported('ja')).toBeUndefined();
        // Removed languages fall back to English, also for someone who had saved one.
        for (const tag of ['de', 'it', 'pt-BR']) expect(toSupported(tag)).toBeUndefined();
        expect(toSupported(undefined)).toBeUndefined();
    });

    it('loads another language on demand, saves the choice and sets <html lang>', async () => {
        await i18n.changeLanguage('pl');
        expect(currentLanguage()).toBe('pl');
        expect(localStorage.getItem(STORAGE_KEY)).toBe('pl');
        expect(document.documentElement.lang).toBe('pl');
        expect(i18n.t('common:nav.search')).toBe('Szukaj');
    });

    it('uses the right plural form for Polish and Ukrainian', async () => {
        await i18n.changeLanguage('pl');
        await i18n.loadNamespaces('search');
        expect(i18n.t('search:results', {count: 1})).toBe('Znaleziono 1 wynik');
        expect(i18n.t('search:results', {count: 3})).toBe('Znaleziono 3 wyniki');
        expect(i18n.t('search:results', {count: 5})).toBe('Znaleziono 5 wyników');
        await i18n.changeLanguage('uk');
        await i18n.loadNamespaces('search');
        expect(i18n.t('search:results', {count: 21})).toBe('Знайдено 21 результат');
    });

    it('translates error codes: specific codes always, generic ones only outside English', async () => {
        expect(translateProblem({code: 'USERNAME_TAKEN', message: 'Username is already taken'}))
            .toBe('Username is already taken');
        expect(translateProblem({code: 'NOT_FOUND', message: 'Group not found'})).toBe('Group not found');
        expect(translateProblem({message: 'No code'})).toBe('No code');

        await i18n.changeLanguage('es');
        await i18n.loadNamespaces('errors');
        expect(translateProblem({code: 'USERNAME_TAKEN', message: 'Username is already taken'}))
            .toBe('Ese nombre de usuario ya está en uso');
        expect(translateProblem({code: 'NOT_FOUND', message: 'Group not found'}))
            .toBe('No hemos encontrado lo que buscabas.');
        expect(translateProblem({code: 'SOMETHING_NEW', message: 'Server text'})).toBe('Server text');
    });

    it('sends the interface language as Accept-Language and translates problem bodies', async () => {
        await i18n.changeLanguage('fr');
        await i18n.loadNamespaces('errors');
        let sent;
        api.defaults.adapter = (config) => {
            sent = config.headers['Accept-Language'];
            return Promise.reject(Object.assign(new Error('409'), {
                response: {status: 409, data: {code: 'ALREADY_HAS_PARTNER', message: 'You already have a partner.'}, headers: {}},
            }));
        };
        const error = await api.post('/couple/invite').catch((e) => e);
        expect(sent).toBe('fr');
        expect(error.response.data.message).toBe('Vous avez déjà un partenaire.');
    });
});
