// F-12: "add to calendar" as a plain .ics file (RFC 5545), built in the browser: no calendar account, no external API.
// The start is written in UTC, which every calendar app shows in the device's own time zone.

const encoder = new TextEncoder();

/** 2026-12-24T19:00:00 (UTC, as the API sends it) -> 20261224T190000Z */
export function icsTime(utc) {
    const d = utc instanceof Date ? utc : new Date(`${String(utc).replace(/Z$/, '')}Z`);
    return d.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '');
}

/** Escapes a TEXT value: backslash, semicolon, comma and line breaks. */
export function icsText(value) {
    return String(value ?? '').replace(/\\/g, '\\\\').replace(/;/g, '\\;').replace(/,/g, '\\,')
        .replace(/\r?\n/g, '\\n');
}

/** Folds a content line to 75 octets, never splitting a UTF-8 character. */
export function fold(line) {
    const out = [];
    let current = '';
    let bytes = 0;
    for (const ch of line) {
        const size = encoder.encode(ch).length;
        const limit = out.length === 0 ? 75 : 74; // continuation lines start with a space
        if (bytes + size > limit) {
            out.push(current);
            current = '';
            bytes = 0;
        }
        current += ch;
        bytes += size;
    }
    out.push(current);
    return out.join('\r\n ');
}

/**
 * @param night {id, startsAt (UTC, no zone suffix)}
 * @param texts {summary, description, url}
 * @param minutes how long the event lasts
 */
export function nightIcs(night, texts, minutes = 150, now = new Date()) {
    const start = new Date(`${String(night.startsAt).replace(/Z$/, '')}Z`);
    const end = new Date(start.getTime() + minutes * 60000);
    const lines = [
        'BEGIN:VCALENDAR',
        'VERSION:2.0',
        'PRODID:-//CoupleMovie//Movie night//EN',
        'CALSCALE:GREGORIAN',
        'METHOD:PUBLISH',
        'BEGIN:VEVENT',
        `UID:movie-night-${night.id}@couplemovie`,
        `DTSTAMP:${icsTime(now)}`,
        `DTSTART:${icsTime(start)}`,
        `DTEND:${icsTime(end)}`,
        `SUMMARY:${icsText(texts.summary)}`,
        texts.description ? `DESCRIPTION:${icsText(texts.description)}` : null,
        texts.url ? `URL:${texts.url}` : null,
        'END:VEVENT',
        'END:VCALENDAR',
    ].filter(Boolean);
    return `${lines.map(fold).join('\r\n')}\r\n`;
}

/** Saves the text as a file through a temporary link. */
export function downloadIcs(filename, text) {
    const url = URL.createObjectURL(new Blob([text], {type: 'text/calendar;charset=utf-8'}));
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
}
