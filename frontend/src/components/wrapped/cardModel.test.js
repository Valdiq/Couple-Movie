import {describe, expect, it} from 'vitest';
import i18n from '@/i18n';
import {cardModel, memberName, storiesOf} from './cardModel';
import {wrapText} from './shareImage';
import {latestWrappedYear} from './WrappedEntry';

const t = i18n.getFixedT('en', ['wrapped', 'common']);
const REPORT = {
    kind: 'COUPLE', period: {from: '2025-01-01', to: '2025-12-31', year: 2025},
    members: [{name: 'Mia', you: true}, {name: 'Leo', you: false}],
};

describe('Wrapped card text (F-08)', () => {
    it('says the intro in numbers and films', () => {
        const m = cardModel({type: 'INTRO', locked: false, data: {films: 64, minutes: 7260, timedFilms: 60,
            first: {imdbId: 'tt1', title: 'Static Orbit', year: '1999'}, last: {imdbId: 'tt2', title: 'Dune', year: '2021'}}}, REPORT, t);
        expect(m).toEqual({title: 'Your 2025 together', big: '64', caption: 'films watched together',
            lines: ['About 121 hours of film', 'It started with Static Orbit (1999)', 'and ended with Dune (2021)']});
    });

    it('names people as "You" on screen, by first name on an image, and anonymously with hide names', () => {
        const card = {type: 'DISAGREEMENT', locked: false, data: {film: {title: 'Dune'}, gap: 3.5, sealed: true,
            ratings: [{member: 0, rating: 5}, {member: 1, rating: 1.5}]}};
        expect(cardModel(card, REPORT, t).lines).toEqual(['You: 5 ★', 'Leo: 1.5 ★', 'Rated in secret, revealed together']);
        expect(cardModel(card, REPORT, t, {forImage: true}).lines.slice(0, 2)).toEqual(['Mia: 5 ★', 'Leo: 1.5 ★']);
        expect(cardModel(card, REPORT, t, {forImage: true, hideNames: true}).lines.slice(0, 2)).toEqual(['Person 1: 5 ★', 'Person 2: 1.5 ★']);
        expect(memberName({...REPORT, members: [{name: null, you: true}, {name: null, you: false}]}, 1, t, {forImage: true})).toBe('Your partner');
    });

    it('tells the longest night and the stricter critic', () => {
        expect(cardModel({type: 'LONGEST_NIGHT', locked: false, data: {date: '2025-03-02', minutes: 215, films: [{title: 'Dune', year: '2021'}]}}, REPORT, t))
            .toEqual({title: 'Your longest film night', big: '3 h 35 min', caption: 'March 2', lines: ['Dune (2021)']});
        const critic = {type: 'CRITIC', locked: false, data: {averages: [{member: 1, average: 2.8, count: 5}, {member: 0, average: 4.1, count: 6}]}};
        expect(cardModel(critic, REPORT, t)).toEqual({title: 'Who is the stricter critic?', big: 'Leo',
            caption: 'The stricter critic of you two', lines: ['Leo: 2.8 ★ on average', 'You: 4.1 ★ on average']});
        expect(cardModel(critic, REPORT, t, {forImage: true, hideNames: true}).big).toBe('Person 2');
    });

    it('words a group for everyone in it, not for two', () => {
        const group = {...REPORT, kind: 'GROUP', members: [{name: 'Mia', you: true}, {name: 'Leo'}, {name: 'Kai'}]};
        const critic = {type: 'CRITIC', locked: false, data: {averages: [{member: 2, average: 2.1}, {member: 1, average: 3}, {member: 0, average: 4}]}};
        expect(cardModel(critic, group, t)).toEqual({title: 'Who is the strictest critic?', big: 'Kai',
            caption: 'The strictest critic in the group', lines: ['Kai: 2.1 ★', 'Leo: 3 ★', 'You: 4 ★']});
        expect(cardModel({type: 'LABELS', locked: false, data: {labels: ['OPPOSITES_ATTRACT']}}, group, t))
            .toMatchObject({title: 'Your group is…', big: 'To each their own'});
    });

    it('words a personal Wrapped for one person', () => {
        const me = {...REPORT, kind: 'ME', members: [{name: 'Mia', you: true}]};
        const say = (type, data) => cardModel({type, locked: false, data}, me, t);
        expect(say('INTRO', {films: 3, minutes: 300, timedFilms: 3})).toMatchObject({title: 'Your 2025 in films', caption: 'films watched'});
        expect(say('FAVORITE_FILM', {film: {title: 'Dune', year: '2021'}, rating: 4.5}))
            .toMatchObject({big: 'Dune (2021)', caption: 'Your rating: 4.5 ★'});
        expect(say('PEOPLE', {director: {name: 'Ada Maker', films: 2}, actor: {name: 'Sam Star', films: 3}}))
            .toMatchObject({big: 'Ada Maker', caption: 'Films you saw by this director: 2', lines: ['On screen most often: Sam Star (3)']});
        expect(say('PEOPLE', {director: null, actor: {name: 'Sam Star', films: 3}}))
            .toMatchObject({big: 'Sam Star', caption: 'Films you saw with this actor: 3', lines: []});
        expect(say('BUSIEST_MONTH', {month: '2025-03', films: 4, months: []})).toMatchObject({big: 'March', caption: 'Films watched: 4'});
        expect(say('OWN_RATING', {average: 4.2, count: 12}).lines).toEqual(["You're generous with stars.", 'Films rated: 12']);
        expect(say('LABELS', {labels: ['MOVIE_BUDDIES']})).toMatchObject({title: 'Your film type is…', big: 'Cinema at heart'});
        expect(say('SUMMARY', {films: 3, minutes: 300, bestMatch: {title: 'Dune'}}))
            .toMatchObject({title: 'My 2025 in films', lines: ['About 5 hours', 'Favourite film: Dune']});
        expect(cardModel(storiesOf({cards: [{type: 'INTRO'}, {type: 'PEOPLE', locked: true}, {type: 'SUMMARY'}]})[1], me, t).lines)
            .toEqual(['Your most-watched director and actor']);
    });

    it('all locked cards are one story before the last', () => {
        const cards = [{type: 'INTRO', locked: false}, {type: 'MOODS', locked: true}, {type: 'CRITIC', locked: true}, {type: 'SUMMARY', locked: false}];
        const stories = storiesOf({cards});
        expect(stories.map((c) => c.type)).toEqual(['INTRO', 'LOCKED', 'SUMMARY']);
        expect(cardModel(stories[1], REPORT, t).lines).toEqual([t('cards.MOODS.locked'), t('cards.CRITIC.locked')]);
        expect(storiesOf({cards: [cards[0], cards[3]]})).toHaveLength(2);
    });

    it('a locked card says only what is waiting', () => {
        expect(cardModel({type: 'BEST_MATCH', locked: true, data: null}, REPORT, t))
            .toEqual({title: 'Your most-matched film', big: '', caption: 'Your most-matched film is waiting', lines: []});
    });

    it('words labels, genres and the summary', () => {
        expect(cardModel({type: 'LABELS', locked: false, data: {labels: ['TASTE_TWINS', 'SWIPE_SYNC']}}, REPORT, t))
            .toEqual({title: 'You two are…', big: 'Taste twins', caption: 'Your taste match ended the year at 80% or more.', lines: ['Swipe sync']});
        expect(cardModel({type: 'TOP_GENRES', locked: false, data: {items: [{key: 'Drama', count: 2, percent: 50}]}}, REPORT, t).lines)
            .toEqual(['Drama: 2 films (50%)']);
        expect(cardModel({type: 'SUMMARY', locked: false, data: {films: 4, minutes: 310, topGenre: 'Drama',
            bestMatch: {title: 'Swipe Star', year: '2010'}, label: 'TASTE_TWINS'}}, REPORT, t))
            .toEqual({title: 'Our 2025 in films', big: '4', caption: 'films',
                lines: ['About 5 hours', 'Top genre: Drama', 'Best match: Swipe Star (2010)', 'Taste twins']});
    });
});

describe('share image text wrapping', () => {
    const ctx = {measureText: (s) => ({width: s.length * 10})};
    it('breaks at spaces and inside words that are too long', () => {
        expect(wrapText(ctx, 'one two three four', 90)).toEqual(['one two', 'three', 'four']);
        expect(wrapText(ctx, 'abcdefghijklmnop', 50)).toEqual(['abcde', 'fghij', 'klmno', 'p']);
        expect(wrapText(ctx, '', 50)).toEqual([]);
    });
});

describe('the Wrapped entry year', () => {
    it('is this year from December 1 (UTC), otherwise last year', () => {
        expect(latestWrappedYear(new Date('2026-11-30T23:59:00Z'))).toBe(2025);
        expect(latestWrappedYear(new Date('2026-12-01T00:00:00Z'))).toBe(2026);
    });
});
