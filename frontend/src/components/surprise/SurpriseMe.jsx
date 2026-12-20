import React, {useEffect, useRef, useState} from 'react';
import {AnimatePresence, motion} from 'framer-motion';
import {useTranslation} from 'react-i18next';
import {Link, useNavigate} from 'react-router-dom';
import {Film, ListPlus, Loader2, RefreshCw, Shuffle, Sparkles, Users} from 'lucide-react';
import {Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle} from '@/components/ui/dialog';
import {surpriseService} from '@/services/surpriseService';
import {coupleMovieService} from '@/services/coupleMovieService';
import {watchGroupService} from '@/services/watchGroupService';
import {liveSwipeService} from '@/services/liveSwipeService';
import {watchService} from '@/services/watchService';
import {useAuth} from '@/lib/AuthContext';
import {meUpgraded} from '@/lib/plan';
import {createPageUrl} from '@/utils';

// F-14: Surprise Me. One tap gives one film for the caller, the couple or a group, picked from their tastes (blended
// with Duo or the host's Group plan), leaving out anything anyone already saved, rated or skipped. The result says
// why, and offers "another one", "add to shared list" and "start a live swipe with this". The backend counts the
// free daily allowance; the UI only shows what is left. Entrance motion is opacity and transform only, and the
// app-wide MotionConfig drops movement when the OS asks for reduced motion.

const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-primary to-accent px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl border border-border px-3 py-2 text-sm font-medium text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50";
const field = "w-full cursor-pointer rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring";

export const MOODS = ["romantic", "exciting", "happy", "cozy", "thrilling", "uplifting", "nostalgic", "mysterious",
    "adventurous", "emotional", "passionate", "inspiring"];
const RUNTIMES = [{value: "90", key: "under90"}, {value: "120", key: "under120"}];
const ERAS = ["ANY", "NEW", "CLASSIC"];
const FREE_DAILY = 3;

/** The reason line for one "why" entry; people ids map to names from the response. */
export function reasonText(why, response, t) {
    const total = response.people.length;
    const nameOf = (id) => response.people.find((p) => p.id === id)?.name;
    const me = response.people.find((p) => p.you)?.id;
    const count = why.people?.length || 0;
    const genre = why.genre ? t(`common:genres.${why.genre}`, {defaultValue: why.genre}) : '';
    if (why.type === 'GENRE') {
        const key = count > 2 ? 'GENRE_all' : count === 2 ? 'GENRE_pair' : 'GENRE_solo';
        return t(`reasons.${key}`, {genre});
    }
    if (why.type === 'SIMILAR') {
        if (count === 1 && why.people[0] === me) return t('reasons.SIMILAR_you', {title: why.title});
        if (count > 1 && count === total) {
            return t(count > 2 ? 'reasons.SIMILAR_all' : 'reasons.SIMILAR_pair', {title: why.title});
        }
        const names = why.people.map(nameOf).filter(Boolean);
        return t('reasons.SIMILAR_others', {names: names.join(', '), title: why.title});
    }
    return t('reasons.POPULAR');
}

/**
 * The Surprise Me button and its dialog.
 *
 * @param initialTarget 'ME' | 'COUPLE' | {id, groupKey} (a group); defaults to the couple when linked
 * @param label         the button text; defaults to the rolls left (free) or "Surprise me"
 * @param onDetails     optional: opens the film's details (the dialog closes first)
 * @param onAdded       optional: runs after the film was added to the shared or group list
 */
export default function SurpriseMe({initialTarget, label, className, onDetails, onAdded}) {
    const {t} = useTranslation('surprise');
    const {user, refreshUser} = useAuth();
    const navigate = useNavigate();
    const [open, setOpen] = useState(false);
    const [groups, setGroups] = useState([]);
    const [target, setTarget] = useState('ME');
    const [choices, setChoices] = useState({mood: '', maxRuntime: '', era: 'ANY'});
    const [shown, setShown] = useState([]);
    // F-03: "only on my services" is offered once the person has picked services on the Profile page.
    const [hasServices, setHasServices] = useState(false);
    const [result, setResult] = useState(null);
    const [status, setStatus] = useState('idle'); // idle | loading | done | empty | limit | error
    const [message, setMessage] = useState(null);
    const [added, setAdded] = useState(false);
    const [busy, setBusy] = useState(false);
    // Rolls counted while the dialog is open. The user is refreshed only when it closes: a refresh re-renders the
    // pages that hold this dialog and would close it.
    const [used, setUsed] = useState(0);
    const rolled = useRef(false);

    const hasPartner = Boolean(user?.partner_id);
    const groupOf = (value) => groups.find((g) => `g${g.id}` === value);
    const group = groupOf(target);
    const upgraded = meUpgraded(user);
    const rollsLeft = Math.max(0, FREE_DAILY - (user?.surpriseMeRollsToday || 0) - used);

    useEffect(() => {
        setUsed(0);
    }, [user?.surpriseMeRollsToday]);

    useEffect(() => {
        if (!open || !user) return;
        const initial = initialTarget && typeof initialTarget === 'object' ? `g${initialTarget.id}`
            : initialTarget || (hasPartner ? 'COUPLE' : 'ME');
        setTarget(initial);
        watchGroupService.getMyGroups().then((list) => setGroups(Array.isArray(list) ? list : []))
            .catch(() => setGroups([]));
        watchService.settings().then((w) => setHasServices(Boolean(w?.available && w.services?.length)))
            .catch(() => setHasServices(false));
        // Only when the dialog opens; later changes are the user's own choice.
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [open]);

    if (!user) return null;

    /** @param skipped F-09: the film just shown that "another one" passes over; the backend learns from it */
    const roll = async (exclude, skipped) => {
        setStatus('loading');
        setMessage(null);
        setAdded(false);
        try {
            const apiTarget = target.startsWith('g') ? {groupId: Number(target.slice(1))} : target;
            const response = await surpriseService.pick(apiTarget, choices, exclude, skipped);
            setResult(response);
            setShown([...exclude, response.movie.imdbId].slice(-50));
            setStatus('done');
            if (!apiTarget.groupId) setUsed((n) => n + 1);
        } catch (e) {
            const data = e.response?.data;
            if (data?.code === 'SURPRISE_NO_FILMS') {
                setStatus('empty');
            } else if (data?.code === 'LIMIT_EXCEEDED') {
                setStatus('limit');
                setMessage(data.message);
            } else {
                setStatus('error');
                setMessage(data?.message || t('errors.generic'));
            }
        } finally {
            rolled.current = true;
        }
    };

    const changeOpen = (next) => {
        setOpen(next);
        if (!next && rolled.current && !upgraded && typeof refreshUser === 'function') {
            rolled.current = false;
            refreshUser();
        }
    };

    const restart = () => {
        setShown([]);
        setResult(null);
        setStatus('idle');
    };

    const changeTarget = (value) => {
        setTarget(value);
        restart();
    };

    const addToList = async () => {
        setBusy(true);
        try {
            if (group) {
                await watchGroupService.addMovie(group.groupKey, result.movie.imdbId);
            } else {
                await coupleMovieService.add({imdb_id: result.movie.imdbId});
            }
            setAdded(true);
            onAdded?.();
        } catch (e) {
            setMessage(e.response?.data?.message || t('errors.add'));
        } finally {
            setBusy(false);
        }
    };

    const liveSwipe = async () => {
        setBusy(true);
        try {
            const view = await liveSwipeService.start(group
                ? {kind: 'GROUP', groupKey: group.groupKey, seedImdbId: result.movie.imdbId}
                : {kind: 'COUPLE', seedImdbId: result.movie.imdbId});
            changeOpen(false);
            navigate(`${createPageUrl('Swipe')}?session=${view.id}`);
        } catch (e) {
            setMessage(e.response?.data?.message || t('errors.liveSwipe'));
            setBusy(false);
        }
    };

    const together = target === 'COUPLE' || Boolean(group);
    const canShare = together || hasPartner;
    const movie = result?.movie;
    const poster = movie?.poster && movie.poster !== 'N/A' ? movie.poster : null;
    const buttonLabel = label || (initialTarget && initialTarget !== 'ME' ? t('goTogether')
        : upgraded ? t('go') : t('rollsLeft', {count: rollsLeft}));

    return (
        <>
            <button type="button" onClick={() => setOpen(true)}
                    className={className || `${secondaryButton} bg-card`}>
                <Shuffle className="h-4 w-4" aria-hidden="true"/>{buttonLabel}
            </button>
            <Dialog open={open} onOpenChange={changeOpen}>
                <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-lg">
                    <DialogHeader>
                        <DialogTitle className="flex items-center gap-2">
                            <Sparkles className="h-5 w-5 text-primary" aria-hidden="true"/>{t('title')}
                        </DialogTitle>
                        <DialogDescription>{t('intro')}</DialogDescription>
                    </DialogHeader>

                    <div className="grid gap-3 sm:grid-cols-2">
                        <div className="sm:col-span-2">
                            <label htmlFor="surprise-who" className="mb-1 block text-xs text-muted-foreground">{t('who.label')}</label>
                            <select id="surprise-who" className={field} value={target}
                                    onChange={(e) => changeTarget(e.target.value)}>
                                <option value="ME">{t('who.ME')}</option>
                                {hasPartner && <option value="COUPLE">{t('who.COUPLE')}</option>}
                                {groups.map((g) => <option key={g.id} value={`g${g.id}`}>{g.name}</option>)}
                            </select>
                        </div>
                        <fieldset className="contents">
                            <legend className="sr-only">{t('choices.label')}</legend>
                            <div>
                                <label htmlFor="surprise-mood" className="mb-1 block text-xs text-muted-foreground">{t('choices.mood')}</label>
                                <select id="surprise-mood" className={field} value={choices.mood}
                                        onChange={(e) => setChoices({...choices, mood: e.target.value})}>
                                    <option value="">{t('choices.anyMood')}</option>
                                    {MOODS.map((m) => <option key={m} value={m}>{t(`common:moods.${m}`)}</option>)}
                                </select>
                            </div>
                            <div>
                                <label htmlFor="surprise-length" className="mb-1 block text-xs text-muted-foreground">{t('choices.length')}</label>
                                <select id="surprise-length" className={field} value={choices.maxRuntime}
                                        onChange={(e) => setChoices({...choices, maxRuntime: e.target.value})}>
                                    <option value="">{t('choices.anyLength')}</option>
                                    {RUNTIMES.map((r) => <option key={r.value} value={r.value}>{t(`choices.${r.key}`)}</option>)}
                                </select>
                            </div>
                            <div className="sm:col-span-2">
                                <span className="mb-1 block text-xs text-muted-foreground" id="surprise-era">{t('choices.era')}</span>
                                <div role="radiogroup" aria-labelledby="surprise-era" className="flex flex-wrap gap-2">
                                    {ERAS.map((era) => (
                                        <button key={era} type="button" role="radio" aria-checked={choices.era === era}
                                                onClick={() => setChoices({...choices, era})}
                                                className={`cursor-pointer rounded-full border px-3 py-1 text-sm transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring ${choices.era === era
                                                    ? 'border-transparent bg-primary text-primary-foreground'
                                                    : 'border-border text-muted-foreground hover:text-foreground'}`}>
                                            {t(`choices.${era}`)}
                                        </button>
                                    ))}
                                </div>
                            </div>
                            {hasServices && (
                                <label className="flex cursor-pointer items-center gap-2 text-sm text-foreground sm:col-span-2">
                                    <input type="checkbox" checked={Boolean(choices.myServices)}
                                           onChange={(e) => setChoices({...choices, myServices: e.target.checked})}
                                           className="h-4 w-4 cursor-pointer accent-primary focus-visible:ring-2 focus-visible:ring-ring"/>
                                    {t('watch:surprise.myServices')}
                                </label>
                            )}
                        </fieldset>
                    </div>

                    {status !== 'done' && status !== 'loading' && (
                        <button type="button" className={primaryButton} onClick={() => roll(shown)}>
                            <Shuffle className="h-4 w-4" aria-hidden="true"/>{together ? t('goTogether') : t('go')}
                        </button>
                    )}
                    {!upgraded && !group && (
                        <p className="text-center text-xs text-muted-foreground">{t('rollsLeft', {count: rollsLeft})}</p>
                    )}

                    <div aria-live="polite" className="min-h-[1px]">
                        {status === 'loading' && (
                            <p className="flex items-center justify-center gap-2 py-6 text-sm text-muted-foreground">
                                <Loader2 className="h-5 w-5 animate-spin text-primary" aria-hidden="true"/>{t('loading')}
                            </p>
                        )}
                        {status === 'empty' && (
                            <div className="rounded-xl border border-border p-4 text-center">
                                <p className="font-semibold text-foreground">{t('empty.title')}</p>
                                <p className="mt-1 text-sm text-muted-foreground">{t('empty.body')}</p>
                                <button type="button" className={`${secondaryButton} mt-3`} onClick={restart}>{t('empty.reset')}</button>
                            </div>
                        )}
                        {status === 'limit' && (
                            <div className="rounded-xl border border-border p-4 text-center">
                                <p className="font-semibold text-foreground">{t('limit.title')}</p>
                                {message && <p className="mt-1 text-sm text-muted-foreground">{message}</p>}
                                <Link to={createPageUrl('Pricing')} className={`${primaryButton} mt-3`}>{t('limit.link')}</Link>
                            </div>
                        )}
                        {status === 'error' && <p role="alert" className="text-sm text-destructive">{message}</p>}

                        <AnimatePresence mode="wait">
                            {status === 'done' && movie && (
                                <motion.article key={movie.imdbId} aria-labelledby="surprise-film"
                                                initial={{opacity: 0, y: 8}} animate={{opacity: 1, y: 0}}
                                                exit={{opacity: 0}} transition={{duration: 0.22, ease: 'easeOut'}}
                                                className="rounded-xl border border-border bg-card p-4">
                                    <div className="flex gap-4">
                                        {poster ? (
                                            <img src={poster} alt="" className="h-36 w-24 shrink-0 rounded-lg object-cover"/>
                                        ) : (
                                            <div className="flex h-36 w-24 shrink-0 items-center justify-center rounded-lg bg-secondary">
                                                <Film className="h-8 w-8 text-muted-foreground" aria-hidden="true"/>
                                            </div>
                                        )}
                                        <div className="min-w-0">
                                            <h3 id="surprise-film" className="text-lg font-semibold text-foreground">
                                                {movie.title}{movie.year ? ` (${movie.year})` : ''}
                                            </h3>
                                            <p className="text-xs text-muted-foreground">
                                                {[movie.genre, movie.runtime].filter((v) => v && v !== 'N/A').join(' · ')}
                                            </p>
                                            <h4 className="mt-3 text-xs font-semibold uppercase tracking-wide text-muted-foreground">{t('why')}</h4>
                                            <ul className="mt-1 space-y-1 text-sm text-foreground">
                                                {result.reasons.map((why, i) => <li key={i}>{reasonText(why, result, t)}</li>)}
                                            </ul>
                                        </div>
                                    </div>
                                    {result.unlockPlan && (
                                        <p className="mt-3 text-xs text-muted-foreground">
                                            {t(`unlock.${result.unlockPlan}`)}{' '}
                                            <Link to={createPageUrl('Pricing')} className="font-medium text-primary underline-offset-2 hover:underline">{t('unlock.link')}</Link>
                                        </p>
                                    )}
                                    <div className="mt-4 flex flex-wrap gap-2">
                                        <button type="button" className={secondaryButton} onClick={() => roll(shown, result.movie.imdbId)}>
                                            <RefreshCw className="h-4 w-4" aria-hidden="true"/>{t('actions.another')}
                                        </button>
                                        {canShare && (
                                            <button type="button" className={secondaryButton} onClick={addToList}
                                                    disabled={busy || added}>
                                                <ListPlus className="h-4 w-4" aria-hidden="true"/>
                                                {added ? t('actions.added') : group ? t('actions.addGroup') : t('actions.addShared')}
                                            </button>
                                        )}
                                        {canShare && (
                                            <button type="button" className={secondaryButton} onClick={liveSwipe} disabled={busy}>
                                                <Users className="h-4 w-4" aria-hidden="true"/>{t('actions.liveSwipe')}
                                            </button>
                                        )}
                                        {onDetails && (
                                            <button type="button" className={secondaryButton}
                                                    onClick={() => { changeOpen(false); onDetails(movie); }}>
                                                {t('actions.details')}
                                            </button>
                                        )}
                                    </div>
                                    {message && <p role="alert" className="mt-2 text-sm text-destructive">{message}</p>}
                                </motion.article>
                            )}
                        </AnimatePresence>
                    </div>
                </DialogContent>
            </Dialog>
        </>
    );
}
