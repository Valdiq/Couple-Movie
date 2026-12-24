import {describe, expect, it} from 'vitest';
import {pushNotification, safePath} from '@/pwa/pushText';
import en from '@/locales/en/push.json';
import pl from '@/locales/pl/push.json';
import es from '@/locales/es/push.json';

const bundles = {en, pl, es};

describe('push notification texts (F-05)', () => {
    it('fills the film title in the user language', () => {
        const note = pushNotification({type: 'LIVE_MATCH', lang: 'pl', params: {title: 'Dune'}, url: '/LiveSwipe?session=1'}, bundles);
        expect(note).toEqual({title: pl.liveMatch.title, body: 'Oboje chcecie obejrzeć „Dune”.', url: '/LiveSwipe?session=1', tag: 'LIVE_MATCH'});
    });

    it('uses the text without a name when the name is missing', () => {
        const note = pushNotification({type: 'SESSION_JOINED', lang: 'en', params: {name: ' '}}, bundles);
        expect(note.body).toBe(en.sessionJoined.bodyAnonymous);
    });

    it('matches a regional language and falls back to English', () => {
        expect(pushNotification({type: 'PARTNER_LINKED', lang: 'es-MX', params: {name: 'Ana'}}, bundles).title).toBe(es.partnerLinked.title);
        expect(pushNotification({type: 'INVITE_ACCEPTED', lang: 'ja', params: {name: 'Ana'}}, bundles).body).toBe('Ana accepted your invite.');
    });

    it('tells about a sealed rating and the reveal (F-07)', () => {
        const sealed = pushNotification({type: 'SEALED_RATING', lang: 'en', params: {name: 'Anna', title: 'Dune'}, url: '/Couple?sealed=tt1'}, bundles);
        expect(sealed).toEqual({title: en.sealedRating.title, body: 'Anna sealed their rating of Dune. Your turn.', url: '/Couple?sealed=tt1', tag: 'SEALED_RATING'});
        expect(pushNotification({type: 'RATINGS_REVEALED', lang: 'pl', params: {}}, bundles).body).toBe(pl.ratingsRevealed.bodyAnonymous);
    });

    it('tells about a group vote starting, the reminder and the result (F-11)', () => {
        const started = pushNotification({type: 'GROUP_VOTE_STARTED', lang: 'en', params: {name: 'Leo', group: 'Friday'}, url: '/Group?vote=7'}, bundles);
        expect(started).toEqual({title: en.groupVoteStarted.title, body: 'Leo started a vote in Friday. Rank the films before the deadline.', url: '/Group?vote=7', tag: 'GROUP_VOTE_STARTED'});
        expect(pushNotification({type: 'GROUP_VOTE_REMINDER', lang: 'en', params: {group: 'Friday'}}, bundles).body).toBe('30 minutes left to rank the films in Friday.');
        expect(pushNotification({type: 'GROUP_VOTE_RESULT', lang: 'en', params: {title: ''}}, bundles).body).toBe(en.groupVoteResult.bodyAnonymous);
        expect(pushNotification({type: 'GROUP_VOTE_RESULT', lang: 'en', params: {title: 'Dune'}}, bundles).body).toBe('Dune won the vote.');
    });

    it('tells about movie nights: planned, the reminders and the after prompt (F-12)', () => {
        const planned = pushNotification({type: 'MOVIE_NIGHT_PLANNED', lang: 'en', params: {name: 'Mia', at: '2026-12-24T19:00:00Z'}, url: '/Couple?night=3'}, bundles);
        expect(planned).toEqual({title: en.movieNightPlanned.title, body: 'Mia planned a movie night. Are you coming?', url: '/Couple?night=3', tag: 'MOVIE_NIGHT_PLANNED'});
        expect(pushNotification({type: 'MOVIE_NIGHT_HOUR', lang: 'en', params: {title: 'Dune'}}, bundles).body).toBe('Dune starts in an hour.');
        expect(pushNotification({type: 'MOVIE_NIGHT_DAY', lang: 'en', params: {}}, bundles).body).toBe(en.movieNightDay.bodyAnonymous);
        expect(pushNotification({type: 'MOVIE_NIGHT_AFTER', lang: 'pl', params: {}}, bundles).body).toBe(pl.movieNightAfter.bodyAnonymous);
        expect(pushNotification({type: 'MOVIE_NIGHT_CANCELLED', lang: 'en', params: {}}, bundles).body).toBe(en.movieNightCancelled.bodyAnonymous);
    });

    it('tells that the Wrapped is ready (F-08)', () => {
        const ready = pushNotification({type: 'WRAPPED_READY', lang: 'en', params: {year: '2026'}, url: '/Wrapped?year=2026'}, bundles);
        expect(ready).toEqual({title: en.wrappedReady.title, body: 'Your 2026 in films is ready. Look back on it together.', url: '/Wrapped?year=2026', tag: 'WRAPPED_READY'});
        expect(pushNotification({type: 'WRAPPED_READY', lang: 'en', params: {year: '2026', mine: '1'}}, bundles))
            .toMatchObject({title: en.wrappedReadyMine.title, body: 'Your 2026 in films is ready. Take a look back.'});
        expect(pushNotification({type: 'WRAPPED_READY', lang: 'pl', params: {}}, bundles).body).toBe(pl.wrappedReady.bodyAnonymous);
    });

    it('ignores unknown or malformed payloads', () => {
        expect(pushNotification(null, bundles)).toBeNull();
        expect(pushNotification({type: 'SOMETHING'}, bundles)).toBeNull();
        expect(pushNotification('LIVE_MATCH', bundles)).toBeNull();
    });

    it('only opens pages of this site', () => {
        expect(safePath('/Couple')).toBe('/Couple');
        expect(safePath('https://evil.example')).toBe('/');
        expect(safePath('//evil.example')).toBe('/');
        expect(safePath('/\\evil.example')).toBe('/');
        expect(safePath(undefined)).toBe('/');
    });
});
