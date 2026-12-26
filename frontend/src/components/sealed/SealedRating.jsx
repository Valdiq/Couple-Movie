import React, {useCallback, useEffect, useMemo, useState} from 'react';
import {motion} from 'framer-motion';
import {useTranslation} from 'react-i18next';
import {Link, useSearchParams} from 'react-router-dom';
import {Loader2, Lock, Star, Stamp} from 'lucide-react';
import {Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle} from '@/components/ui/dialog';
import {sealedRatingService} from '@/services/sealedRatingService';
import {pricingUrl} from '@/lib/planPrompt';

// F-07: sealed post-film ratings. Everyone who watched rates privately; the scores stay sealed until everyone has
// rated (or 7 days pass), then a reveal shows them together. Duo unlocks it for a couple, the host's Group plan for a
// group; otherwise the dialog shows a sample and an unlock link. The reveal animates only opacity and transform, and
// the app-wide MotionConfig drops the movement when the OS asks for reduced motion.

const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl glass px-4 py-2 text-sm font-medium text-foreground transition-colors hover:bg-white/10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring";

/**
 * Loads the rounds of a couple ({kind: 'couple'}) or a group ({kind: 'group', groupId}). onRevealed runs after a
 * rating of this user completed a round (the open ratings on the page changed).
 */
export function useSealedRatings(scope, onRevealed) {
    const [view, setView] = useState(null);
    const enabled = scope.enabled !== false;
    const key = `${scope.kind === 'group' ? `g${scope.groupId}` : 'c'}:${enabled}`;
    const reload = useCallback(async () => {
        if (!enabled) {
            setView(null);
            return;
        }
        try {
            setView(await sealedRatingService.list(scope));
        } catch (error) {
            // One failed refresh must not take away what is on the screen.
            if ([403, 404].includes(error?.response?.status)) setView(null);
        }
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [key]);
    useEffect(() => {
        setView(null); // another couple or group
        reload();
    }, [reload]);
    const byId = useMemo(() => Object.fromEntries((view?.rounds || []).map((r) => [r.imdbId, r])), [view]);
    const update = useCallback((round) => {
        setView((v) => v && ({...v, rounds: [round, ...v.rounds.filter((r) => r.imdbId !== round.imdbId)]}));
        if (round.state === 'REVEALED' && onRevealed) onRevealed();
    }, [onRevealed]);
    return {scope, view, byId, reload, update};
}

/** One star, empty, half or full. */
function StarIcon({fill, className}) {
    return (
        <span className="relative inline-block">
            <Star className={`${className} text-muted-foreground/40`}/>
            {fill > 0 && (
                <span className="absolute inset-0 overflow-hidden" style={{width: fill >= 1 ? '100%' : '50%'}}>
                    <Star className={`${className} fill-lamp text-lamp`}/>
                </span>
            )}
        </span>
    );
}

const fillOf = (value, n) => (value >= n ? 1 : value >= n - 0.5 ? 0.5 : 0);

function Stars({value, className = 'h-4 w-4'}) {
    return (
        <span className="inline-flex items-center gap-0.5" aria-hidden="true">
            {[1, 2, 3, 4, 5].map((n) => <StarIcon key={n} fill={fillOf(value, n)} className={className}/>)}
        </span>
    );
}

function StarPicker({value, onChange, t}) {
    const [hover, setHover] = useState(null);
    const shown = hover ?? value ?? 0;
    return (
        <div className="flex items-center gap-1" role="group" aria-label={t('form.legend')}
             onMouseLeave={() => setHover(null)}>
            {[1, 2, 3, 4, 5].map((n) => (
                <span key={n} className="relative inline-flex">
                    <span aria-hidden="true"><StarIcon fill={fillOf(shown, n)} className="h-8 w-8"/></span>
                    {[n - 0.5, n].map((v, i) => (
                        <button key={v} type="button" aria-label={t('common:rating.rate', {value: v})} aria-pressed={value === v}
                                onMouseEnter={() => setHover(v)} onFocus={() => setHover(v)} onBlur={() => setHover(null)}
                                onClick={() => onChange(v)}
                                className={`absolute inset-y-0 ${i === 0 ? 'left-0' : 'right-0'} w-1/2 cursor-pointer rounded-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring`}/>
                    ))}
                </span>
            ))}
            {value ? <span className="ml-1 text-sm font-semibold text-lamp">{value}</span> : null}
        </div>
    );
}

function PeopleStatus({round, t}) {
    return (
        <ul className="grid grid-cols-2 gap-2">
            {round.people.map((p) => (
                <li key={p.userId} className="rounded-xl border border-border bg-secondary/40 px-3 py-2">
                    <p className="truncate text-xs text-muted-foreground">{p.me ? t('status.you') : p.name}</p>
                    <p className={`text-sm font-semibold ${p.sealed ? 'text-primary' : 'text-muted-foreground'}`}>
                        {p.sealed ? t('status.sealed') : t('status.waiting')}
                    </p>
                </li>
            ))}
        </ul>
    );
}

function Reveal({round, t}) {
    const rated = round.people.filter((p) => p.rating != null);
    let summary = null;
    if (rated.length === 2) {
        const diff = Math.abs(rated[0].rating - rated[1].rating);
        summary = diff === 0 ? t('reveal.same') : t('reveal.diff', {diff});
    } else if (rated.length > 2) {
        const avg = (rated.reduce((s, p) => s + p.rating, 0) / rated.length).toFixed(1);
        summary = t('reveal.average', {avg});
    }
    return (
        <div className="space-y-3">
            <h3 className="text-sm font-semibold uppercase tracking-wide text-primary">{t('reveal.title')}</h3>
            <ul className="grid gap-2 sm:grid-cols-2">
                {round.people.map((p, i) => (
                    <motion.li key={p.userId} initial={{opacity: 0, y: 12, scale: 0.97}} animate={{opacity: 1, y: 0, scale: 1}}
                               transition={{duration: 0.32, ease: [0.16, 1, 0.3, 1], delay: 0.12 * i}}
                               className="rounded-xl border border-border bg-secondary/40 p-3">
                        <p className="truncate text-xs text-muted-foreground">{p.me ? t('status.you') : p.name}</p>
                        {p.rating != null ? (
                            <p className="mt-1" role="img"
                               aria-label={t('reveal.ratingLabel', {name: p.me ? t('status.you') : p.name, value: p.rating})}>
                                <Stars value={p.rating}/>
                                <span className="ml-2 text-sm font-semibold text-foreground" aria-hidden="true">{p.rating}</span>
                            </p>
                        ) : (
                            <p className="mt-1 text-sm text-muted-foreground">{t('reveal.noRating')}</p>
                        )}
                        {p.note && <p className="mt-1 break-words text-sm italic text-foreground">“{p.note}”</p>}
                    </motion.li>
                ))}
            </ul>
            {summary && <p className="text-sm font-medium text-foreground">{summary}</p>}
            {round.timedOut && <p className="text-xs text-muted-foreground">{t('reveal.timedOut')}</p>}
        </div>
    );
}

function Locked({unlockPlan, t}) {
    const group = unlockPlan === 'GROUP';
    return (
        <div className="space-y-3">
            <div className="pointer-events-none select-none space-y-1 rounded-xl border border-border bg-secondary/40 p-3 blur-[2px]" aria-hidden="true">
                <p className="text-sm text-foreground">{t('locked.sample1')}</p>
                <p className="text-sm text-foreground">{t('locked.sample2')}</p>
            </div>
            <p className="flex items-center gap-2 text-sm font-semibold text-foreground">
                <Lock className="h-4 w-4 text-primary" aria-hidden="true"/>{t('locked.title')}
            </p>
            <p className="text-sm text-muted-foreground">{t(group ? 'locked.bodyGroup' : 'locked.body')}</p>
            <Link to={pricingUrl('SEALED')} className={primaryButton}>{t(group ? 'locked.group' : 'locked.duo')}</Link>
        </div>
    );
}

function SealForm({film, sealed, round, onDone, t, i18n}) {
    const mine = round?.people.find((p) => p.me);
    const [rating, setRating] = useState(mine?.rating ?? null);
    const [note, setNote] = useState(mine?.note ?? '');
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);
    const submit = async (e) => {
        e.preventDefault();
        if (!rating) {
            setError(t('form.chooseStars'));
            return;
        }
        setBusy(true);
        setError(null);
        try {
            onDone(await sealedRatingService.seal(sealed.scope, film.imdbId, rating, note.trim()));
        } catch {
            setError(t('form.error'));
        }
        setBusy(false);
    };
    const noteId = `sealed-note-${film.imdbId}`;
    return (
        <form onSubmit={submit} className="space-y-4" noValidate>
            <StarPicker value={rating} onChange={setRating} t={t}/>
            <div className="space-y-1">
                <label htmlFor={noteId} className="text-sm font-medium text-foreground">{t('form.note')}</label>
                <input id={noteId} type="text" maxLength={140} value={note} onChange={(e) => setNote(e.target.value)}
                       className="w-full rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"/>
            </div>
            {round && <PeopleStatus round={round} t={t}/>}
            {round && (
                <p className="text-xs text-muted-foreground">
                    {t('status.due', {date: new Date(`${round.revealDueAt}Z`).toLocaleDateString(i18n.language)})}
                </p>
            )}
            {error && <p role="alert" className="text-sm text-red-400">{error}</p>}
            <button type="submit" disabled={busy} className={primaryButton}>
                {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <Stamp className="h-4 w-4" aria-hidden="true"/>}
                {busy ? t('form.sealing') : t('form.submit')}
            </button>
        </form>
    );
}

/**
 * The "rate in secret" button of one film card and its dialog.
 * @param film {imdbId, title}
 * @param sealed the value of useSealedRatings()
 */
export default function SealedRating({film, sealed}) {
    const {t, i18n} = useTranslation('sealed');
    const [params, setParams] = useSearchParams();
    const [open, setOpen] = useState(false);
    const [editing, setEditing] = useState(false);
    const round = sealed.byId[film.imdbId];
    const view = sealed.view;
    const mine = round?.people.find((p) => p.me);
    const waitingOn = round?.people.find((p) => !p.me && p.sealed);

    // A push notification opens the page with ?sealed=<imdbId>: open this film's dialog once.
    useEffect(() => {
        if (view && params.get('sealed') === film.imdbId) {
            setOpen(true);
            const next = new URLSearchParams(params);
            next.delete('sealed');
            setParams(next, {replace: true});
        }
    }, [view, params, film.imdbId, setParams]);

    const onOpenChange = (next) => {
        setOpen(next);
        setEditing(false);
        if (next) sealed.reload();
    };

    if (!view) return null;
    let label = t('button.rate');
    if (round?.state === 'REVEALED') label = t('button.reveal');
    else if (mine?.sealed) label = t('button.waiting');
    else if (waitingOn) label = t('button.yourTurn', {name: waitingOn.name});

    const showForm = view.entitled && (!round || (round.state === 'SEALED' && (!mine?.sealed || editing)));
    return (
        <>
            <button type="button" onClick={(e) => { e.stopPropagation(); onOpenChange(true); }}
                    className="flex w-full cursor-pointer items-center justify-center gap-1.5 rounded-lg border border-primary/30 bg-primary/10 py-1.5 text-xs font-semibold text-primary transition-colors hover:bg-primary/20 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
                {view.entitled ? <Stamp className="h-3.5 w-3.5" aria-hidden="true"/> : <Lock className="h-3.5 w-3.5" aria-hidden="true"/>}
                <span className="truncate">{label}</span>
            </button>
            <Dialog open={open} onOpenChange={onOpenChange}>
                <DialogContent className="max-w-md" onClick={(e) => e.stopPropagation()}>
                    <DialogHeader>
                        <DialogTitle>{t('dialog.title', {title: film.title})}</DialogTitle>
                        <DialogDescription>{t('dialog.intro')}</DialogDescription>
                    </DialogHeader>
                    {!view.entitled ? (
                        <Locked unlockPlan={view.unlockPlan} t={t}/>
                    ) : showForm ? (
                        <SealForm film={film} sealed={sealed} round={round} t={t} i18n={i18n}
                                  onDone={(r) => { sealed.update(r); setEditing(false); }}/>
                    ) : round.state === 'REVEALED' ? (
                        <Reveal round={round} t={t}/>
                    ) : (
                        <div className="space-y-4">
                            <p className="flex items-center gap-2 text-sm text-foreground">
                                <Stamp className="h-4 w-4 text-primary" aria-hidden="true"/>
                                {t('status.mine', {value: mine.rating})}
                            </p>
                            <PeopleStatus round={round} t={t}/>
                            <p className="text-xs text-muted-foreground">
                                {t('status.due', {date: new Date(`${round.revealDueAt}Z`).toLocaleDateString(i18n.language)})}
                            </p>
                            <button type="button" className={secondaryButton} onClick={() => setEditing(true)}>{t('status.change')}</button>
                        </div>
                    )}
                </DialogContent>
            </Dialog>
        </>
    );
}
