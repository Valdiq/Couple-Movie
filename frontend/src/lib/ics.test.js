import {describe, expect, it} from 'vitest';
import {fold, icsText, icsTime, nightIcs} from '@/lib/ics';

describe('movie night .ics file (F-12)', () => {
    it('writes the start and end in UTC', () => {
        const text = nightIcs({id: 7, startsAt: '2026-12-24T19:00:00'}, {summary: 'Movie night: Dune'}, 150,
            new Date('2026-12-19T10:00:00Z'));
        expect(text).toContain('DTSTART:20261224T190000Z\r\n');
        expect(text).toContain('DTEND:20261224T213000Z\r\n');
        expect(text).toContain('DTSTAMP:20261219T100000Z\r\n');
        expect(text).toContain('UID:movie-night-7@couplemovie\r\n');
        expect(text.startsWith('BEGIN:VCALENDAR\r\n')).toBe(true);
        expect(text.endsWith('END:VCALENDAR\r\n')).toBe(true);
    });

    it('escapes text values', () => {
        expect(icsText('Hi, there; a\\b\nnext')).toBe('Hi\\, there\\; a\\\\b\\nnext');
        const text = nightIcs({id: 1, startsAt: '2026-12-24T19:00:00'}, {summary: 'Love, Actually', description: 'Line 1\nLine 2'});
        expect(text).toContain('SUMMARY:Love\\, Actually\r\n');
        expect(text).toContain('DESCRIPTION:Line 1\\nLine 2\r\n');
    });

    it('folds long lines at 75 octets without splitting a character', () => {
        const long = `SUMMARY:${'ż'.repeat(60)}`;
        const folded = fold(long);
        const encoder = new TextEncoder();
        for (const line of folded.split('\r\n')) expect(encoder.encode(line).length).toBeLessThanOrEqual(75);
        expect(folded.split('\r\n').map((l, i) => (i === 0 ? l : l.slice(1))).join('')).toBe(long);
        expect(fold('SHORT')).toBe('SHORT');
    });

    it('formats a Date or an API time the same way', () => {
        expect(icsTime('2026-03-29T01:30:00')).toBe('20260329T013000Z');
        expect(icsTime(new Date('2026-03-29T01:30:00Z'))).toBe('20260329T013000Z');
    });
});
