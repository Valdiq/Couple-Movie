import React, {useCallback, useEffect, useMemo, useState} from 'react';
import {motion} from 'framer-motion';
import FilmBackdrop from '@/components/movie/FilmBackdrop';
import {useTranslation} from 'react-i18next';
import {Link, useSearchParams} from 'react-router-dom';
import PanelSection, {usePanelOpen} from '@/components/space/PanelSection';
import {CalendarHeart, CalendarPlus, CheckCircle2, Clock, Film, Loader2, Lock, Pencil, Plus, Repeat, Search, SkipForward, Vote, X} from 'lucide-react';
import {Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle} from '@/components/ui/dialog';
import {movieNightService} from '@/services/movieNightService';
import {movieService} from '@/services/movieService';
import {downloadIcs, nightIcs} from '@/lib/ics';
import {createPageUrl} from '@/utils';
import ConfirmDialog from '@/components/ui/ConfirmDialog';
import Poster from '@/components/ui/Poster';
import {pricingUrl} from '@/lib/planPrompt';

// F-12: movie-night planner for a couple (Couple page) or a group (Group page). A night has a local time in a time
// zone, a film or "decide on the night" (a live swipe for a couple, a group vote whose winner fills the film in),
// yes/maybe/no answers, push reminders (planned, 24 h and 1 h before, "how was it" after) and an .ics download.
// After the start it asks "how was it": mark watched, then rate in secret (F-07). Planning needs Duo or the host's
// Group plan, otherwise a locked preview links to Pricing. Motion is opacity and transform only, and the app-wide
// MotionConfig drops movement when the OS asks for reduced motion.

const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl glass px-3 py-2 text-sm font-medium text-foreground transition-colors hover:bg-white/10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50";
const field = "w-full rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring";

export const ANSWERS = ['YES', 'MAYBE', 'NO'];
export const CHANGED_EVENT = 'movie-nights:changed';

/** The device's IANA time zone. */
export function browserZone() {
    try {
        return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    } catch {
        return 'UTC';
    }
}

/** Every zone the browser knows, with the given ones first if missing. */
export function zoneOptions(...extra) {
    let all = [];
    try {
        all = typeof Intl.supportedValuesOf === 'function' ? Intl.supportedValuesOf('timeZone') : [];
    } catch {
        all = [];
    }
    const list = [...all];
    for (const z of [...extra, 'UTC']) if (z && !list.includes(z)) list.unshift(z);
    return list;
}

const pad = (n) => String(n).padStart(2, '0');

/** Today at 20:00 on this device, or tomorrow when that is less than an hour away: {date, time}. */
export function defaultStart(now = new Date()) {
    const d = new Date(now);
    d.setHours(20, 0, 0, 0);
    if (d.getTime() - now.getTime() < 3600000) d.setDate(d.getDate() + 1);
    return {date: `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`, time: '20:00'};
}

/** '2026-12-24T20:00:00' -> {date: '2026-12-24', time: '20:00'} */
export function splitLocal(localStart) {
    const [date, rest = ''] = String(localStart).split('T');
    return {date, time: rest.slice(0, 5)};
}

const at = (utc) => new Date(`${String(utc).replace(/Z$/, '')}Z`);

/** The answers as counts. */
export function tally(people) {
    const out = {yes: 0, maybe: 0, no: 0};
    for (const p of people || []) {
        if (p.answer === 'YES') out.yes += 1;
        else if (p.answer === 'MAYBE') out.maybe += 1;
        else if (p.answer === 'NO') out.no += 1;
    }
    return out;
}

/** Loads the couple's or the group's nights; reloads when a vote got linked elsewhere on the page. */
export function useMovieNights(kind, groupId) {
    const [view, setView] = useState(null);
    const reload = useCallback(async () => {
        if (kind === 'group' && !groupId) return;
        try {
            setView(kind === 'group' ? await movieNightService.group(groupId) : await movieNightService.couple());
        } catch (error) {
            // One failed refresh must not take away what is on the screen.
            if ([403, 404].includes(error?.response?.status)) setView(null);
        }
    }, [kind, groupId]);
    useEffect(() => {
        setView(null); // another couple or group
        reload();
    }, [reload]);
    useEffect(() => {
        window.addEventListener(CHANGED_EVENT, reload);
        return () => window.removeEventListener(CHANGED_EVENT, reload);
    }, [reload]);
    return {view, reload};
}

function Locked({plan, t}) {
    return (
        <div className="space-y-3">
            <ul className="pointer-events-none select-none space-y-1 rounded-xl border border-border bg-secondary/40 p-3 blur-[2px]" aria-hidden="true">
                <li className="text-sm text-foreground">{t('locked.sample1')}</li>
                <li className="text-sm text-foreground">{t('locked.sample2')}</li>
                <li className="text-sm text-foreground">{t('locked.sample3')}</li>
            </ul>
            <p className="flex items-center gap-2 text-sm font-semibold text-foreground">
                <Lock className="h-4 w-4 text-primary" aria-hidden="true"/>{t('locked.title')}
            </p>
            <p className="text-sm text-muted-foreground">{t('locked.body')}</p>
            <Link to={pricingUrl('NIGHTS')} className={primaryButton}>{t(plan === 'GROUP' ? 'locked.unlockGroup' : 'locked.unlockDuo')}</Link>
        </div>
    );
}

function PlanDialog({open, onOpenChange, kind, groupId, night, films, onSaved, t}) {
    const [date, setDate] = useState('');
    const [time, setTime] = useState('20:00');
    const [zone, setZone] = useState(browserZone());
    const [film, setFilm] = useState(null);
    const [decide, setDecide] = useState(true);
    const [repeat, setRepeat] = useState(false);
    const [query, setQuery] = useState('');
    const [results, setResults] = useState([]);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);
    const zones = useMemo(() => zoneOptions(browserZone(), night?.timeZone), [night]);

    useEffect(() => {
        if (!open) return;
        const start = night ? splitLocal(night.localStart) : defaultStart();
        setDate(start.date);
        setTime(start.time);
        setZone(night?.timeZone || browserZone());
        setFilm(night?.film || null);
        setDecide(!night?.film);
        setRepeat(Boolean(night?.repeatWeekly));
        setQuery('');
        setResults([]);
        setError(null);
    }, [open, night]);

    useEffect(() => {
        const q = query.trim();
        if (q.length < 2) {
            setResults([]);
            return undefined;
        }
        const timer = setTimeout(async () => {
            try {
                const found = await movieService.autocomplete(q, 5);
                setResults(Array.isArray(found) ? found : []);
            } catch {
                setResults([]);
            }
        }, 300);
        return () => clearTimeout(timer);
    }, [query]);

    const listFilms = (films || []).filter((m) => m.watchStatus !== 'WATCHED' && m.title).slice(0, 12);

    const submit = async (e) => {
        e.preventDefault();
        setBusy(true);
        setError(null);
        const plan = {localStart: `${date}T${time}`, timeZone: zone, imdbId: decide ? null : film?.imdbId ?? null,
            repeatWeekly: repeat};
        try {
            const saved = night ? await movieNightService.update(night.id, plan)
                : kind === 'group' ? await movieNightService.planGroup(groupId, plan)
                    : await movieNightService.planCouple(plan);
            onSaved(saved);
        } catch (err) {
            const code = err?.response?.data?.code;
            setError(t(`plan.errors.${code}`, {defaultValue: t('plan.errors.default')}));
        }
        setBusy(false);
    };

    const pickReady = decide || film;
    return (
        <Dialog open={open} onOpenChange={onOpenChange}>
            <DialogContent className="max-h-[90vh] max-w-lg overflow-y-auto">
                <DialogHeader>
                    <DialogTitle>{night ? t('plan.editTitle') : t('plan.title')}</DialogTitle>
                    <DialogDescription>{t('plan.intro')}</DialogDescription>
                </DialogHeader>
                <form className="space-y-5" onSubmit={submit}>
                    <div className="grid grid-cols-2 gap-3">
                        <div className="space-y-1">
                            <label htmlFor="night-date" className="text-sm font-semibold text-foreground">{t('plan.date')}</label>
                            <input id="night-date" type="date" required value={date} onChange={(e) => setDate(e.target.value)} className={field}/>
                        </div>
                        <div className="space-y-1">
                            <label htmlFor="night-time" className="text-sm font-semibold text-foreground">{t('plan.time')}</label>
                            <input id="night-time" type="time" required value={time} onChange={(e) => setTime(e.target.value)} className={field}/>
                        </div>
                    </div>
                    <div className="space-y-1">
                        <label htmlFor="night-zone" className="text-sm font-semibold text-foreground">{t('plan.zone')}</label>
                        <select id="night-zone" value={zone} onChange={(e) => setZone(e.target.value)} className={`${field} cursor-pointer`}>
                            {zones.map((z) => <option key={z} value={z}>{z.replace(/_/g, ' ')}</option>)}
                        </select>
                    </div>

                    <fieldset className="space-y-2">
                        <legend className="mb-1 text-sm font-semibold text-foreground">{t('plan.film')}</legend>
                        <label className="flex cursor-pointer items-center gap-2 text-sm text-foreground">
                            <input type="radio" name="night-film" checked={decide} onChange={() => setDecide(true)} className="h-4 w-4 cursor-pointer accent-primary"/>
                            {t('plan.decide')}
                        </label>
                        <label className="flex cursor-pointer items-center gap-2 text-sm text-foreground">
                            <input type="radio" name="night-film" checked={!decide} onChange={() => setDecide(false)} className="h-4 w-4 cursor-pointer accent-primary"/>
                            {t('plan.pick')}
                        </label>
                        {!decide && (
                            <div className="space-y-3 rounded-xl border border-border bg-secondary/30 p-3">
                                {film ? (
                                    <div className="flex items-center gap-2">
                                        <Film className="h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>
                                        <span className="line-clamp-2 min-w-0 flex-1 break-words text-sm text-foreground">{t('plan.chosen', {title: film.title})}</span>
                                        <button type="button" className={secondaryButton} onClick={() => setFilm(null)}>{t('plan.clear')}</button>
                                    </div>
                                ) : (
                                    <>
                                        {listFilms.length > 0 && (
                                            <div>
                                                <p className="mb-2 text-xs font-semibold text-muted-foreground">{t('plan.fromList')}</p>
                                                <div className="flex flex-wrap gap-2">
                                                    {listFilms.map((m) => (
                                                        <button key={m.imdbId} type="button" onClick={() => setFilm(m)}
                                                                className="max-w-full cursor-pointer truncate rounded-full border border-border px-3 py-1 text-xs font-medium text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
                                                            {m.title}
                                                        </button>
                                                    ))}
                                                </div>
                                            </div>
                                        )}
                                        <div className="relative">
                                            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true"/>
                                            <input type="search" value={query} onChange={(e) => setQuery(e.target.value)}
                                                   aria-label={t('plan.searchLabel')} placeholder={t('plan.searchPlaceholder')} className={`${field} pl-9`}/>
                                        </div>
                                        {results.length > 0 && (
                                            <ul className="space-y-1">
                                                {results.map((m) => (
                                                    <li key={m.imdbId}>
                                                        <button type="button" onClick={() => setFilm(m)}
                                                                className="flex w-full cursor-pointer items-center gap-2 rounded-lg px-2 py-1.5 text-left text-sm text-foreground hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                                                                aria-label={t('plan.add', {title: m.title})}>
                                                            <Plus className="h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>
                                                            <span className="truncate">{m.title}{m.year ? ` (${m.year})` : ''}</span>
                                                        </button>
                                                    </li>
                                                ))}
                                            </ul>
                                        )}
                                    </>
                                )}
                            </div>
                        )}
                    </fieldset>

                    <label className="flex cursor-pointer items-center gap-2 text-sm text-foreground">
                        <input type="checkbox" checked={repeat} onChange={(e) => setRepeat(e.target.checked)} className="h-4 w-4 cursor-pointer accent-primary"/>
                        {t('plan.repeat')}
                    </label>

                    {error && <p role="alert" className="text-sm text-red-400">{error}</p>}
                    <button type="submit" className={`${primaryButton} w-full`} disabled={busy || !date || !time || !pickReady}>
                        {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <CalendarHeart className="h-4 w-4" aria-hidden="true"/>}
                        {night ? t('plan.saveEdit') : t('plan.save')}
                    </button>
                </form>
            </DialogContent>
        </Dialog>
    );
}

function NightCard({night, kind, index, t, lang, onChanged, onEdit, onWatched}) {
    const [busy, setBusy] = useState(null);
    const [error, setError] = useState(null);
    const [askCancel, setAskCancel] = useState(false);
    const when = at(night.startsAt);
    const whenText = when.toLocaleString(lang, {weekday: 'long', day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit'});
    const otherZone = night.timeZone !== browserZone();
    const counts = tally(night.people);
    const others = night.people.filter((p) => !p.me);

    const act = async (name, call) => {
        setBusy(name);
        setError(null);
        try {
            const updated = await call();
            onChanged(updated);
            return updated;
        } catch {
            setError(t('card.error'));
            return null;
        } finally {
            setBusy(null);
        }
    };

    const calendar = () => {
        const title = night.film?.title;
        const text = nightIcs(night, {
            summary: title ? t('ics.summary', {title}) : t('ics.summaryNoFilm'),
            description: t('ics.description'),
            url: `${window.location.origin}${createPageUrl(kind === 'group' ? 'Group' : 'Couple')}?night=${night.id}`,
        });
        downloadIcs(`movie-night-${night.id}.ics`, text);
    };

    const watched = async () => {
        const updated = await act('watched', () => movieNightService.watched(night.id));
        if (updated?.film) onWatched(updated.film.imdbId);
    };

    return (
        <motion.li id={`night-${night.id}`} tabIndex={-1}
                   initial={{opacity: 0, y: 8}} animate={{opacity: 1, y: 0}}
                   transition={{duration: 0.2, ease: 'easeOut', delay: Math.min(index, 5) * 0.04}}
                   className="relative isolate space-y-3 overflow-hidden rounded-xl glass p-3 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring sm:p-4">
            <div className="flex gap-3">
                <Poster src={night.film?.poster} imdbId={night.film?.imdbId} className="h-20 w-14 shrink-0 rounded-lg shadow-lg shadow-black/50 ring-1 ring-white/10"/>
                <div className="min-w-0 flex-1 space-y-1">
                    <h3 className="text-sm font-semibold text-foreground">
                        <time dateTime={`${night.startsAt}Z`}>{whenText}</time>
                    </h3>
                    {otherZone && (
                        <p className="text-xs text-muted-foreground">
                            {t('card.zoneNote', {time: splitLocal(night.localStart).time, zone: night.timeZone.replace(/_/g, ' ')})}
                        </p>
                    )}
                    <p className="line-clamp-2 break-words text-sm text-foreground">{night.film ? night.film.title : t('card.decide')}</p>
                    <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-muted-foreground">
                        {night.repeatWeekly && <span className="inline-flex items-center gap-1"><Repeat className="h-3.5 w-3.5" aria-hidden="true"/>{t('card.weekly')}</span>}
                        <span>{night.createdByMe ? t('card.plannedByMe') : t('card.plannedBy', {name: night.createdBy})}</span>
                    </p>
                </div>
            </div>

            {!night.film && !night.started && (
                kind === 'group' ? (
                    night.voteId && night.voteOpen ? (
                        <Link to={`${createPageUrl('Group')}?vote=${night.voteId}`} className={secondaryButton}>
                            <Vote className="h-4 w-4" aria-hidden="true"/>{t('card.voteOpen')}
                        </Link>
                    ) : (
                        <Link to={`${createPageUrl('Group')}?voteFor=${night.id}`} className={secondaryButton}>
                            <Vote className="h-4 w-4" aria-hidden="true"/>{t('card.startVote')}
                        </Link>
                    )
                ) : (
                    <Link to={createPageUrl('Swipe')} className={secondaryButton}>
                        <Film className="h-4 w-4" aria-hidden="true"/>{t('card.swipe')}
                    </Link>
                )
            )}

            {night.started ? (
                <div className="space-y-2 rounded-lg border border-primary/40 bg-background/60 p-3">
                    <p className="text-sm font-semibold text-foreground">{t('card.startedTitle')}</p>
                    {night.film ? (
                        <button type="button" className={primaryButton} onClick={watched} disabled={busy !== null}>
                            {busy === 'watched' ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <CheckCircle2 className="h-4 w-4" aria-hidden="true"/>}
                            {t('card.watched')}
                        </button>
                    ) : night.canEdit ? (
                        <button type="button" className={secondaryButton} onClick={() => onEdit(night)}>
                            <Film className="h-4 w-4" aria-hidden="true"/>{t('card.pickFilm')}
                        </button>
                    ) : (
                        <p className="text-sm text-muted-foreground">{t('card.askPlanner')}</p>
                    )}
                </div>
            ) : (
                <div className="space-y-2">
                    <div role="group" aria-label={t('rsvp.label')} className="flex flex-wrap gap-2">
                        {ANSWERS.map((a) => (
                            <button key={a} type="button" aria-pressed={night.myAnswer === a} disabled={busy !== null}
                                    onClick={() => act(`rsvp-${a}`, () => movieNightService.rsvp(night.id, a))}
                                    className={`min-h-9 cursor-pointer rounded-md border px-4 py-1 text-sm font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed ${night.myAnswer === a ? 'border-primary bg-primary/15 text-primary' : 'border-border text-foreground hover:bg-secondary'}`}>
                                {t(`rsvp.${a}`)}
                            </button>
                        ))}
                    </div>
                    <p className="text-xs text-muted-foreground">{t('rsvp.summary', counts)}</p>
                    {others.length > 0 && (
                        <ul className="flex flex-wrap gap-1.5" aria-label={t('rsvp.who')}>
                            {others.map((p) => (
                                <li key={p.userId} className={`rounded-full border px-2.5 py-0.5 text-xs ${p.answer === 'YES' ? 'border-primary/40 bg-primary/10 text-primary' : 'border-border text-muted-foreground'}`}>
                                    {p.name} · {p.answer ? t(`rsvp.${p.answer}`) : t('rsvp.none')}
                                </li>
                            ))}
                        </ul>
                    )}
                </div>
            )}

            <div className="flex flex-wrap gap-2">
                {!night.started && (
                    <button type="button" className={secondaryButton} onClick={calendar}>
                        <CalendarPlus className="h-4 w-4" aria-hidden="true"/>{t('card.calendar')}
                    </button>
                )}
                {night.canEdit && !night.started && (
                    <button type="button" className={secondaryButton} onClick={() => onEdit(night)}>
                        <Pencil className="h-4 w-4" aria-hidden="true"/>{t('card.edit')}
                    </button>
                )}
                {night.canEdit && night.repeatWeekly && (
                    <button type="button" className={secondaryButton} disabled={busy !== null}
                            onClick={() => act('skip', () => movieNightService.skip(night.id))}>
                        <SkipForward className="h-4 w-4" aria-hidden="true"/>{t('card.skip')}
                    </button>
                )}
                {night.canEdit && (
                    <button type="button" className={secondaryButton} disabled={busy !== null}
                            onClick={() => setAskCancel(true)}>
                        <X className="h-4 w-4" aria-hidden="true"/>{t('card.cancel')}
                    </button>
                )}
            </div>
            {error && <p role="alert" className="text-sm text-red-400">{error}</p>}
            <ConfirmDialog open={askCancel} onClose={() => setAskCancel(false)} title={t('cancelDialog.title')}
                           body={night.repeatWeekly ? `${t('cancelDialog.body')} ${t('cancelDialog.weekly')}` : t('cancelDialog.body')}
                           action={t('card.cancel')} onConfirm={() => act('cancel', () => movieNightService.cancel(night.id))}/>
            {/* P5.4: a planned film's own image, blurred, behind its night (last child, so space-y is unaffected). */}
            {night.film && <FilmBackdrop film={night.film} className="-z-10 !mt-0"/>}
        </motion.li>
    );
}

/**
 * The movie nights card.
 * @param kind      'couple' or 'group'
 * @param group     the active group ({id}) for kind 'group'
 * @param films     the shared or group list, offered when picking a film
 * @param onWatched runs with the film's IMDb id after a night was marked watched (the page shows its watched films)
 */
export default function MovieNights({kind, group, films, onWatched}) {
    const {t, i18n} = useTranslation('nights');
    const [params, setParams] = useSearchParams();
    const {view, reload} = useMovieNights(kind, group?.id);
    const [dialogOpen, setDialogOpen] = useState(false);
    const [editing, setEditing] = useState(null);
    // R-18: open by default when a night is planned or a notification points at one.
    const panel = usePanelOpen(`nights-${kind}`, Boolean(view?.upcoming?.length) || params.has('night'));
    const [panelOpen, setPanelOpen] = panel;

    // A notification opens the page with ?night=<id>: bring that night into view once.
    useEffect(() => {
        const id = params.get('night');
        if (!view || !id) return;
        if (!panelOpen) {
            setPanelOpen(true);
            return;
        }
        const next = new URLSearchParams(params);
        next.delete('night');
        setParams(next, {replace: true});
        const card = document.getElementById(`night-${id}`);
        if (card) {
            card.scrollIntoView({block: 'center'});
            card.focus({preventScroll: true});
        }
    }, [view, params, setParams, panelOpen, setPanelOpen]);

    if (!view) return null;
    const upcoming = view.upcoming || [];
    const watched = view.watched || [];

    const afterWatched = async (imdbId) => {
        await reload();
        await onWatched?.(imdbId);
        const next = new URLSearchParams(window.location.search);
        next.set('sealed', imdbId);
        setParams(next, {replace: true});
    };

    return (
        <PanelSection id={`nights-${kind}`} titleId="nights-title" title={t('title')} icon={CalendarHeart} state={panel}
                      summary={upcoming.length || null}
                      actions={view.entitled && (
                          <button type="button" className={primaryButton} onClick={() => { setEditing(null); setDialogOpen(true); }}>
                              <Plus className="h-4 w-4" aria-hidden="true"/>{t('planButton')}
                          </button>
                      )}>

            {upcoming.length > 0 ? (
                <ul className="space-y-3">
                    {upcoming.map((night, i) => (
                        <NightCard key={night.id} night={night} kind={kind} index={i} t={t} lang={i18n.language}
                                   onChanged={reload} onWatched={afterWatched}
                                   onEdit={(n) => { setEditing(n); setDialogOpen(true); }}/>
                    ))}
                </ul>
            ) : view.entitled ? (
                <p className="text-sm text-muted-foreground">{t('empty')}</p>
            ) : null}

            {!view.entitled && upcoming.length === 0 && <Locked plan={view.unlockPlan} t={t}/>}

            {watched.length > 0 && (
                <div className="mt-4 border-t border-border pt-3">
                    <h3 className="mb-2 flex items-center gap-1.5 text-sm font-semibold text-foreground">
                        <Clock className="h-4 w-4 text-muted-foreground" aria-hidden="true"/>{t('watched.title')}
                    </h3>
                    <ul className="space-y-1">
                        {watched.map((n) => (
                            <li key={n.id} className="truncate text-sm text-muted-foreground">
                                {t('watched.item', {title: n.film?.title ?? '', date: at(n.startsAt).toLocaleDateString(i18n.language, {day: 'numeric', month: 'short'})})}
                            </li>
                        ))}
                    </ul>
                </div>
            )}

            {(view.entitled || editing) && (
                <PlanDialog open={dialogOpen} onOpenChange={setDialogOpen} kind={kind} groupId={group?.id}
                            night={editing} films={films} t={t}
                            onSaved={() => { setDialogOpen(false); setEditing(null); reload(); }}/>
            )}
        </PanelSection>
    );
}
