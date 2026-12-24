import i18n from '@/i18n';

// F-08: what each Wrapped card says, as plain text, so the story on screen and the shared image say the same thing.
// Only first names and film titles ever appear; with hideNames even the names become "Person 1", "Person 2".

const SUFFIX = {GROUP: 'Group', ME: 'Me'};

/** t() that prefers the wording for this kind of Wrapped: `titleGroup` or `titleMe`, and else `title` (a couple's). */
export const wordsFor = (t, kind) => (key, options) => t(SUFFIX[kind] ? [`${key}${SUFFIX[kind]}`, key] : key, options);

/** The name of member i: "You" on screen, the first name (or a neutral fallback) on a shared image. */
export function memberName(report, index, t, {hideNames = false, forImage = false} = {}) {
    const m = report.members?.[index];
    if (!m) return t('anonymous', {n: index + 1});
    if (hideNames) return t('anonymous', {n: index + 1});
    if (m.you && !forImage) return t('you');
    if (m.name) return m.name;
    return report.kind === 'GROUP' ? t('anonymous', {n: index + 1}) : t(m.you ? 'you' : 'partner');
}

export function periodLabel(report, t) {
    const p = report.period || {};
    if (p.year) return String(p.year);
    return t('customPeriod', {from: p.from, to: p.to});
}

/** The stories of a report: one per card, and a single one for all locked cards together, before the last card. */
export function storiesOf(report) {
    const cards = report?.cards || [];
    const locked = cards.filter((c) => c.locked);
    if (locked.length === 0) return cards;
    const open = cards.filter((c) => !c.locked);
    const waiting = {type: 'LOCKED', locked: true, data: null, types: locked.map((c) => c.type)};
    return [...open.slice(0, -1), waiting, ...open.slice(-1)];
}

const LOCKED_SHOWN = 5;

function longDate(iso) {
    return new Intl.DateTimeFormat(i18n.language, {day: 'numeric', month: 'long', timeZone: 'UTC'}).format(new Date(`${iso}T12:00:00Z`));
}

const hours = (minutes) => Math.round((minutes || 0) / 60);
const genre = (t, key) => t(`common:genres.${key}`, {defaultValue: key});
const mood = (t, key) => t(`common:moods.${key}`, {defaultValue: key});
const decade = (t, key) => t('decade', {decade: String(key).slice(0, 4)});
const label = (say, code) => say(`labels.${code}.name`, {defaultValue: code});
const monthName = (month) => {
    const name = new Intl.DateTimeFormat(i18n.language, {month: 'long', timeZone: 'UTC'}).format(new Date(`${month}-15T12:00:00Z`));
    return name.charAt(0).toLocaleUpperCase(i18n.language) + name.slice(1);
};
const filmTitle = (f) => (f ? (f.year ? `${f.title} (${String(f.year).slice(0, 4)})` : f.title) : '');

/**
 * @returns {{title: string, big: string, caption: string, lines: string[]}}
 */
export function cardModel(card, report, t, options = {}) {
    const say = wordsFor(t, report.kind);
    const period = periodLabel(report, t);
    const d = card.data || {};
    const title = say(`cards.${card.type}.title`, {period});
    if (card.type === 'LOCKED') {
        return {title, big: '', caption: '', lines: card.types.slice(0, LOCKED_SHOWN).map((type) => say(`cards.${type}.locked`))};
    }
    if (card.locked) {
        return {title, big: '', caption: say(`cards.${card.type}.locked`), lines: []};
    }
    switch (card.type) {
        case 'INTRO': {
            const lines = [];
            if (d.timedFilms > 0) lines.push(t('cards.INTRO.hours', {hours: hours(d.minutes)}));
            if (d.first) lines.push(t('cards.INTRO.first', {title: filmTitle(d.first)}));
            if (d.last && d.last.imdbId !== d.first?.imdbId) lines.push(t('cards.INTRO.last', {title: filmTitle(d.last)}));
            return {title, big: String(d.films), caption: say('cards.INTRO.caption'), lines};
        }
        case 'TOP_GENRES':
        case 'MOODS':
        case 'DECADES': {
            const name = card.type === 'TOP_GENRES' ? genre : card.type === 'MOODS' ? mood : decade;
            const items = d.items || [];
            return {title, big: items[0] ? name(t, items[0].key) : '', caption: say(`cards.${card.type}.caption`),
                lines: items.map((s) => t('shareLine', {name: name(t, s.key), count: s.count, percent: s.percent}))};
        }
        case 'BEST_MATCH':
            return {title, big: filmTitle(d.film), caption: t('cards.BEST_MATCH.caption', {times: d.times}),
                lines: [t('cards.BEST_MATCH.totals', {matches: d.matches, sessions: d.sessions})]};
        case 'DISAGREEMENT':
            return {title, big: filmTitle(d.film), caption: t('cards.DISAGREEMENT.caption', {gap: d.gap}),
                lines: [...(d.ratings || []).map((r) => t('rating', {name: memberName(report, r.member, t, options), rating: r.rating})),
                    ...(d.sealed ? [t('cards.DISAGREEMENT.sealed')] : [])]};
        case 'COMPATIBILITY':
            return {title, big: `${d.last}%`, caption: say('cards.COMPATIBILITY.caption'),
                lines: [t('cards.COMPATIBILITY.first', {score: d.first}), t('cards.COMPATIBILITY.high', {score: d.high})]};
        case 'VOTES':
            return {title, big: String(d.count), caption: t('cards.VOTES.caption'),
                lines: (d.winners || []).map((w) => t('cards.VOTES.winner', {title: filmTitle(w)}))};
        case 'NIGHTS':
            return {title, big: String(d.held), caption: say('cards.NIGHTS.caption'), lines: []};
        case 'LONGEST_NIGHT':
            return {title, big: t('cards.LONGEST_NIGHT.length', {hours: Math.floor(d.minutes / 60), minutes: d.minutes % 60}),
                caption: longDate(d.date), lines: (d.films || []).map(filmTitle)};
        case 'CRITIC': {
            const averages = d.averages || [];
            return {title, big: averages[0] ? memberName(report, averages[0].member, t, options) : '',
                caption: say('cards.CRITIC.caption'),
                // A whole group's averages stand in two narrow columns, so they are short there.
                lines: averages.map((a) => t(averages.length > 2 ? 'rating' : 'cards.CRITIC.average', {name: memberName(report, a.member, t, options), rating: a.average}))};
        }
        case 'FAVORITE_FILM':
            return {title, big: filmTitle(d.film), caption: t('cards.FAVORITE_FILM.caption', {rating: d.rating}), lines: []};
        case 'PEOPLE': {
            const {director, actor} = d;
            if (!director) {
                return {title, big: actor?.name || '', caption: t('cards.PEOPLE.actor', {count: actor?.films}), lines: []};
            }
            return {title, big: director.name, caption: t('cards.PEOPLE.director', {count: director.films}),
                lines: actor ? [t('cards.PEOPLE.actorLine', {name: actor.name, count: actor.films})] : []};
        }
        case 'BUSIEST_MONTH':
            return {title, big: monthName(d.month), caption: t('cards.BUSIEST_MONTH.caption', {count: d.films}), lines: []};
        case 'OWN_RATING':
            return {title, big: String(d.average), caption: t('cards.OWN_RATING.caption'),
                lines: [t(`cards.OWN_RATING.${d.average >= 4 ? 'high' : d.average > 2.5 ? 'middle' : 'low'}`), t('cards.OWN_RATING.count', {count: d.count})]};
        case 'LABELS': {
            const [first, ...rest] = d.labels || [];
            return {title, big: first ? label(say, first) : '',
                caption: first ? say(`labels.${first}.why`, {defaultValue: ''}) : '', lines: rest.map((c) => label(say, c))};
        }
        case 'SUMMARY': {
            const lines = [t('cards.SUMMARY.hours', {hours: hours(d.minutes)})];
            if (d.topGenre) lines.push(t('cards.SUMMARY.genre', {genre: genre(t, d.topGenre)}));
            if (d.bestMatch) lines.push(say('cards.SUMMARY.match', {title: filmTitle(d.bestMatch)}));
            if (d.label) lines.push(label(say, d.label));
            return {title, big: String(d.films), caption: t('cards.SUMMARY.caption'), lines};
        }
        default:
            return {title, big: '', caption: '', lines: []};
    }
}
