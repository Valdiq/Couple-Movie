import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {motion, Reorder, useDragControls} from 'framer-motion';
import {useTranslation} from 'react-i18next';
import {Link, useSearchParams} from 'react-router-dom';
import {movieNightService} from '@/services/movieNightService';
import {CHANGED_EVENT} from '@/components/nights/MovieNights';
import PanelSection, {usePanelOpen} from '@/components/space/PanelSection';
import {ArrowDown, ArrowUp, Clock, GripVertical, ListOrdered, Loader2, Lock, Plus, Search, Shuffle, Trophy, Vote, X} from 'lucide-react';
import {Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle} from '@/components/ui/dialog';
import {groupVoteService} from '@/services/groupVoteService';
import {surpriseService} from '@/services/surpriseService';
import {movieService} from '@/services/movieService';
import {liveSwipeService} from '@/services/liveSwipeService';
import {watchGroupService} from '@/services/watchGroupService';
import ConfirmDialog from '@/components/ui/ConfirmDialog';
import Poster from '@/components/ui/Poster';
import {pricingUrl} from '@/lib/planPrompt';

// F-11: group voting night (ranked choice). A member picks 3 to 8 films (group list, a live swipe's matches, Surprise
// Me or search) and a deadline; everyone ranks them in secret (drag and drop, or the up and down buttons); when all
// voted or at the deadline the server counts an instant runoff and the result explains each round. Starting needs the
// host's Group plan, otherwise a locked preview links to Pricing. Motion is opacity and transform only, and the
// app-wide MotionConfig drops movement when the OS asks for reduced motion.

const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl glass px-3 py-2 text-sm font-medium text-foreground transition-colors hover:bg-white/10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50";
const iconButton = "inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-lg glass text-foreground transition-colors hover:bg-white/10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-40";
const field = "w-full rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring";

export const MIN_FILMS = 3;
export const MAX_FILMS = 8;
export const DEADLINES = [30, 60, 120, 240, 720, 1440, 2880];
const POLL_MS = 20000;

/** A copy of the list with the item at `from` moved to `to`. */
export function moveItem(list, from, to) {
    if (to < 0 || to >= list.length || from === to) return list;
    const next = [...list];
    const [item] = next.splice(from, 1);
    next.splice(to, 0, item);
    return next;
}

/** The sentences that explain one counted round. */
export function explainRound(round, titleOf, seed, t) {
    const lines = [];
    if (round.winner) {
        const votes = round.tallies.find((x) => x.imdbId === round.winner)?.votes ?? 0;
        lines.push(t('result.majority', {title: titleOf(round.winner), votes, total: round.continuing}));
    } else if (round.eliminated) {
        const title = titleOf(round.eliminated);
        if (round.tieBreak) {
            const names = round.tied.map(titleOf).join(', ');
            lines.push(t(`result.tie.${round.tieBreak}`, {names, title, seed}));
        }
        lines.push(t('result.out', {title, needed: round.needed}));
    }
    if (round.exhausted > 0) lines.push(t('result.exhausted', {count: round.exhausted}));
    return lines;
}

const local = (time) => new Date(`${time}Z`);

/** Loads the group's open vote and last results; polls while a vote is open. */
export function useGroupVotes(groupId) {
    const [view, setView] = useState(null);
    const reload = useCallback(async () => {
        if (!groupId) return;
        try {
            setView(await groupVoteService.forGroup(groupId));
        } catch (error) {
            // One failed refresh must not take away what is on the screen.
            if ([403, 404].includes(error?.response?.status)) setView(null);
        }
    }, [groupId]);
    useEffect(() => {
        setView(null); // another group
        reload();
    }, [reload]);
    const open = Boolean(view?.open);
    useEffect(() => {
        if (!open) return undefined;
        const timer = setInterval(() => {
            if (document.visibilityState === 'visible') reload();
        }, POLL_MS);
        return () => clearInterval(timer);
    }, [open, reload]);
    return {view, reload, setView};
}

function Locked({t}) {
    return (
        <div className="space-y-3">
            <ol className="pointer-events-none select-none space-y-1 rounded-xl border border-border bg-secondary/40 p-3 blur-[2px]" aria-hidden="true">
                <li className="text-sm text-foreground">{t('locked.sample1')}</li>
                <li className="text-sm text-foreground">{t('locked.sample2')}</li>
                <li className="text-sm text-foreground">{t('locked.sample3')}</li>
            </ol>
            <p className="flex items-center gap-2 text-sm font-semibold text-foreground">
                <Lock className="h-4 w-4 text-primary" aria-hidden="true"/>{t('locked.title')}
            </p>
            <p className="text-sm text-muted-foreground">{t('locked.body')}</p>
            <Link to={pricingUrl('VOTING')} className={primaryButton}>{t('locked.unlock')}</Link>
        </div>
    );
}

function StartDialog({open, onOpenChange, group, initial, onStarted, t}) {
    const [picked, setPicked] = useState([]);
    const [deadline, setDeadline] = useState(120);
    const [query, setQuery] = useState('');
    const [results, setResults] = useState([]);
    const [busy, setBusy] = useState(false);
    const [surprising, setSurprising] = useState(false);
    const [error, setError] = useState(null);

    useEffect(() => {
        if (open) {
            setPicked((initial || []).slice(0, MAX_FILMS));
            setError(null);
            setQuery('');
            setResults([]);
        }
    }, [open, initial]);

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

    const has = (id) => picked.some((p) => p.imdbId === id);
    const full = picked.length >= MAX_FILMS;
    const add = (film, source) => {
        if (!film?.imdbId || has(film.imdbId) || full) return;
        setPicked((p) => [...p, {imdbId: film.imdbId, title: film.title, poster: film.poster, year: film.year, source}]);
    };
    const remove = (id) => setPicked((p) => p.filter((x) => x.imdbId !== id));
    const listFilms = (group.movies || []).filter((m) => m.watchStatus !== 'WATCHED');

    const surprise = async () => {
        setSurprising(true);
        setError(null);
        try {
            const res = await surpriseService.pick({groupId: group.id}, {}, picked.map((p) => p.imdbId));
            if (res?.movie) add(res.movie, 'SURPRISE');
        } catch {
            setError(t('start.surpriseError'));
        }
        setSurprising(false);
    };

    const submit = async () => {
        setBusy(true);
        setError(null);
        try {
            const vote = await groupVoteService.start(group.id,
                picked.map((p) => ({imdbId: p.imdbId, source: p.source})), deadline);
            onStarted(vote);
        } catch (e) {
            const code = e?.response?.data?.code;
            setError(code === 'VOTE_OPEN' ? t('start.alreadyOpen') : t('start.error'));
        }
        setBusy(false);
    };

    return (
        <Dialog open={open} onOpenChange={onOpenChange}>
            <DialogContent className="max-h-[90vh] max-w-lg overflow-y-auto">
                <DialogHeader>
                    <DialogTitle>{t('start.title')}</DialogTitle>
                    <DialogDescription>{t('start.intro')}</DialogDescription>
                </DialogHeader>
                <div className="space-y-5">
                    <section aria-labelledby="vote-shortlist">
                        <h3 id="vote-shortlist" className="mb-2 text-sm font-semibold text-foreground">
                            {t('start.shortlist', {count: picked.length, max: MAX_FILMS})}
                        </h3>
                        {picked.length === 0 ? (
                            <p className="text-sm text-muted-foreground">{t('start.empty')}</p>
                        ) : (
                            <ul className="space-y-2">
                                {picked.map((p) => (
                                    <li key={p.imdbId} className="flex items-center gap-3 rounded-xl border border-border bg-secondary/40 p-2">
                                        <Poster src={p.poster} imdbId={p.imdbId} className="h-12 w-8 shrink-0 rounded"/>
                                        <span className="line-clamp-2 min-w-0 flex-1 break-words text-sm text-foreground">{p.title}</span>
                                        <span className="shrink-0 text-xs text-muted-foreground">{t(`source.${p.source}`)}</span>
                                        <button type="button" className={iconButton} onClick={() => remove(p.imdbId)}
                                                aria-label={t('start.remove', {title: p.title})}>
                                            <X className="h-4 w-4" aria-hidden="true"/>
                                        </button>
                                    </li>
                                ))}
                            </ul>
                        )}
                    </section>

                    {listFilms.length > 0 && (
                        <section aria-labelledby="vote-from-list">
                            <h3 id="vote-from-list" className="mb-2 text-sm font-semibold text-foreground">{t('start.fromList')}</h3>
                            <div className="flex flex-wrap gap-2">
                                {listFilms.slice(0, 24).map((m) => (
                                    <button key={m.imdbId} type="button" aria-pressed={has(m.imdbId)}
                                            disabled={!has(m.imdbId) && full}
                                            onClick={() => (has(m.imdbId) ? remove(m.imdbId) : add(m, 'LIST'))}
                                            className={`max-w-full cursor-pointer truncate rounded-md border px-3 py-1 text-xs font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50 ${has(m.imdbId) ? 'border-primary bg-primary/15 text-primary' : 'border-border text-foreground hover:bg-secondary'}`}>
                                        {m.title}
                                    </button>
                                ))}
                            </div>
                        </section>
                    )}

                    <section aria-labelledby="vote-search" className="space-y-2">
                        <h3 id="vote-search" className="text-sm font-semibold text-foreground">{t('start.search')}</h3>
                        <div className="flex gap-2">
                            <div className="relative flex-1">
                                <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true"/>
                                <input type="search" value={query} onChange={(e) => setQuery(e.target.value)}
                                       aria-label={t('start.searchLabel')} placeholder={t('start.searchPlaceholder')}
                                       className={`${field} pl-9`}/>
                            </div>
                            <button type="button" className={secondaryButton} onClick={surprise} disabled={surprising || full}>
                                {surprising ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <Shuffle className="h-4 w-4" aria-hidden="true"/>}
                                {t('start.surprise')}
                            </button>
                        </div>
                        {results.length > 0 && (
                            <ul className="space-y-1">
                                {results.map((m) => (
                                    <li key={m.imdbId} className="flex items-center gap-2">
                                        <span className="min-w-0 flex-1 truncate text-sm text-foreground">{m.title}{m.year ? ` (${m.year})` : ''}</span>
                                        <button type="button" className={iconButton} disabled={has(m.imdbId) || full}
                                                onClick={() => add(m, 'SEARCH')} aria-label={t('start.add', {title: m.title})}>
                                            <Plus className="h-4 w-4" aria-hidden="true"/>
                                        </button>
                                    </li>
                                ))}
                            </ul>
                        )}
                    </section>

                    <div className="space-y-1">
                        <label htmlFor="vote-deadline" className="text-sm font-semibold text-foreground">{t('start.deadline')}</label>
                        <select id="vote-deadline" value={deadline} onChange={(e) => setDeadline(Number(e.target.value))}
                                className={`${field} cursor-pointer`}>
                            {DEADLINES.map((m) => <option key={m} value={m}>{t(`deadline.${m}`)}</option>)}
                        </select>
                    </div>

                    {error && <p role="alert" className="text-sm text-red-400">{error}</p>}
                    <button type="button" className={`${primaryButton} w-full`} onClick={submit}
                            disabled={busy || picked.length < MIN_FILMS}>
                        {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <Vote className="h-4 w-4" aria-hidden="true"/>}
                        {picked.length < MIN_FILMS ? t('start.needMore', {count: MIN_FILMS - picked.length}) : t('start.submit')}
                    </button>
                </div>
            </DialogContent>
        </Dialog>
    );
}

/** One film on the ballot. Only the handle drags it, so a finger anywhere else scrolls the list. */
function BallotItem({id, children}) {
    const controls = useDragControls();
    return (
        <Reorder.Item value={id} as="li" dragListener={false} dragControls={controls}
                      className="flex select-none items-center gap-2 rounded-xl glass p-2 shadow-sm">
            <span data-drag-handle="" onPointerDown={(e) => controls.start(e)}
                  className="-my-2 -ml-2 flex h-16 w-9 shrink-0 cursor-grab touch-none items-center justify-center active:cursor-grabbing">
                <GripVertical className="h-4 w-4 text-muted-foreground" aria-hidden="true"/>
            </span>
            {children}
        </Reorder.Item>
    );
}

function BallotDialog({vote, open, onOpenChange, onCast, t}) {
    const byId = useMemo(() => Object.fromEntries(vote.candidates.map((c) => [c.imdbId, c])), [vote]);
    const [order, setOrder] = useState([]);
    const [announce, setAnnounce] = useState('');
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);
    const focusNext = useRef(null);
    const listRef = useRef(null);

    useEffect(() => {
        if (open) {
            const mine = vote.myRanking || [];
            setOrder([...mine, ...vote.candidates.map((c) => c.imdbId).filter((id) => !mine.includes(id))]);
            setError(null);
            setAnnounce('');
        }
    }, [open, vote]);

    useEffect(() => {
        if (focusNext.current && listRef.current) {
            listRef.current.querySelector(`[data-move="${focusNext.current}"]`)?.focus();
            focusNext.current = null;
        }
    }, [order]);

    const move = (index, delta) => {
        const id = order[index];
        const to = index + delta;
        if (to < 0 || to >= order.length) return;
        setOrder(moveItem(order, index, to));
        // Keep the focus on the same button, unless it is now disabled at the end of the list.
        const dir = (delta < 0 && to === 0) || (delta > 0 && to === order.length - 1) ? (delta < 0 ? 'down' : 'up') : (delta < 0 ? 'up' : 'down');
        focusNext.current = `${id}-${dir}`;
        setAnnounce(t('ballot.moved', {title: byId[id]?.title, position: to + 1, total: order.length}));
    };

    const submit = async () => {
        setBusy(true);
        setError(null);
        try {
            onCast(await groupVoteService.ballot(vote.id, order));
        } catch (e) {
            setError(e?.response?.data?.code === 'VOTE_CLOSED' ? t('ballot.closed') : t('ballot.error'));
        }
        setBusy(false);
    };

    return (
        <Dialog open={open} onOpenChange={onOpenChange}>
            <DialogContent className="max-h-[90vh] max-w-md overflow-y-auto">
                <DialogHeader>
                    <DialogTitle>{t('ballot.title')}</DialogTitle>
                    <DialogDescription>{t('ballot.intro')}</DialogDescription>
                </DialogHeader>
                <div ref={listRef}>
                    <Reorder.Group as="ol" axis="y" values={order} onReorder={setOrder} className="space-y-2"
                                   aria-label={t('ballot.listLabel')}>
                        {order.map((id, index) => {
                            const film = byId[id];
                            if (!film) return null;
                            return (
                                <BallotItem key={id} id={id}>
                                    <span className="w-6 shrink-0 text-center text-sm font-bold text-primary" aria-hidden="true">{index + 1}</span>
                                    <Poster src={film.poster} imdbId={film.imdbId} className="h-12 w-8 shrink-0 rounded"/>
                                    <span className="line-clamp-2 min-w-0 flex-1 break-words text-sm text-foreground">
                                        <span className="sr-only">{t('ballot.position', {position: index + 1})} </span>{film.title}
                                    </span>
                                    <button type="button" data-move={`${id}-up`} className={iconButton} disabled={index === 0}
                                            onClick={() => move(index, -1)} aria-label={t('ballot.up', {title: film.title})}>
                                        <ArrowUp className="h-4 w-4" aria-hidden="true"/>
                                    </button>
                                    <button type="button" data-move={`${id}-down`} className={iconButton} disabled={index === order.length - 1}
                                            onClick={() => move(index, 1)} aria-label={t('ballot.down', {title: film.title})}>
                                        <ArrowDown className="h-4 w-4" aria-hidden="true"/>
                                    </button>
                                </BallotItem>
                            );
                        })}
                    </Reorder.Group>
                </div>
                <p className="sr-only" aria-live="polite">{announce}</p>
                <p className="text-xs text-muted-foreground">{t('ballot.secret')}</p>
                {error && <p role="alert" className="text-sm text-red-400">{error}</p>}
                <button type="button" className={`${primaryButton} w-full`} onClick={submit} disabled={busy || order.length === 0}>
                    {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <Vote className="h-4 w-4" aria-hidden="true"/>}
                    {vote.myRanking?.length ? t('ballot.update') : t('ballot.submit')}
                </button>
            </DialogContent>
        </Dialog>
    );
}

function ResultDialog({vote, open, onOpenChange, group, onListChanged, t}) {
    const titleOf = (id) => vote.candidates.find((c) => c.imdbId === id)?.title || id;
    const result = vote.result;
    const winner = vote.candidates.find((c) => c.imdbId === result?.winner);
    const onList = (group.movies || []).some((m) => m.imdbId === result?.winner);
    const [adding, setAdding] = useState(false);
    const [added, setAdded] = useState(false);
    const [addFailed, setAddFailed] = useState(false);
    const addToList = async () => {
        setAdding(true);
        setAddFailed(false);
        try {
            await watchGroupService.addMovie(group.groupKey, winner.imdbId);
            setAdded(true);
            onListChanged?.();
        } catch {
            setAddFailed(true); // the button stays; the user can try again
        }
        setAdding(false);
    };
    return (
        <Dialog open={open} onOpenChange={onOpenChange}>
            <DialogContent className="max-h-[90vh] max-w-lg overflow-y-auto">
                <DialogHeader>
                    <DialogTitle>{t('result.title')}</DialogTitle>
                    <DialogDescription>{t('result.intro')}</DialogDescription>
                </DialogHeader>
                {!winner ? (
                    <p className="text-sm text-muted-foreground">{t('result.noVotes')}</p>
                ) : (
                    <motion.div initial={{opacity: 0, y: 12, scale: 0.97}} animate={{opacity: 1, y: 0, scale: 1}}
                                transition={{duration: 0.32, ease: [0.16, 1, 0.3, 1]}}
                                className="flex items-center gap-4 rounded-2xl border border-primary/40 bg-primary/10 p-4">
                        <Poster src={winner.poster} imdbId={winner.imdbId} className="h-20 w-14 shrink-0 rounded-md"/>
                        <div className="min-w-0">
                            <p className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-primary">
                                <Trophy className="h-4 w-4" aria-hidden="true"/>{t('result.winner')}
                            </p>
                            <p className="line-clamp-2 break-words text-lg font-bold text-foreground">{winner.title}</p>
                            <p className="text-xs text-muted-foreground">
                                {result.rounds.length === 1 ? t('result.firstRound') : t('result.afterRounds', {number: result.rounds.length})}
                            </p>
                        </div>
                    </motion.div>
                )}
                {winner && !onList && (
                    <button type="button" className={secondaryButton} onClick={addToList} disabled={adding || added}>
                        {added ? t('result.added') : t('result.addToList')}
                    </button>
                )}
                {addFailed && <p role="alert" className="text-sm text-red-400">{t('common:errors.saveFailed')}</p>}
                {result?.rounds.length > 0 && (
                    <ol className="space-y-4" aria-label={t('result.rounds')}>
                        {result.rounds.map((round, i) => (
                            <motion.li key={round.number} initial={{opacity: 0, y: 8}} animate={{opacity: 1, y: 0}}
                                       transition={{duration: 0.24, ease: [0.16, 1, 0.3, 1], delay: 0.08 * (i + 1)}}
                                       className="space-y-2 rounded-xl border border-border bg-secondary/30 p-3">
                                <h3 className="text-sm font-semibold text-foreground">{t('result.round', {number: round.number})}</h3>
                                <ul className="space-y-1.5">
                                    {round.tallies.map((x) => (
                                        <li key={x.imdbId} className="text-xs">
                                            <div className="flex justify-between gap-2 text-foreground">
                                                <span className="line-clamp-2 min-w-0 break-words">{titleOf(x.imdbId)}</span>
                                                <span className="shrink-0 font-semibold">{x.votes}</span>
                                            </div>
                                            <div className="mt-1 h-1.5 overflow-hidden rounded-full bg-secondary" aria-hidden="true">
                                                <div className={`h-full origin-left rounded-full ${x.imdbId === round.winner ? 'bg-primary' : x.imdbId === round.eliminated ? 'bg-muted-foreground/50' : 'bg-accent'}`}
                                                     style={{transform: `scaleX(${round.continuing ? x.votes / round.continuing : 0})`}}/>
                                            </div>
                                        </li>
                                    ))}
                                </ul>
                                {explainRound(round, titleOf, result.seed, t).map((line) => (
                                    <p key={line} className="text-sm text-muted-foreground">{line}</p>
                                ))}
                            </motion.li>
                        ))}
                    </ol>
                )}
                {result && (
                    <p className="text-xs text-muted-foreground">
                        {t('result.footer', {count: result.ballots})} {vote.outcome === 'DEADLINE' ? t('result.byDeadline') : ''}
                    </p>
                )}
            </DialogContent>
        </Dialog>
    );
}

/**
 * The voting night card of the Group page.
 * @param group         the active group ({id, groupKey, movies})
 * @param onListChanged runs after the winner was added to the group list
 */
/** F-12: links a vote to the movie night it decides; the nights card reloads. */
async function linkNight(nightId, voteId) {
    try {
        await movieNightService.linkVote(nightId, voteId);
    } catch {
        // The night stays "decide on the night"; it can be linked again from its card.
    }
    window.dispatchEvent(new Event(CHANGED_EVENT));
}

export default function GroupVote({group, onListChanged}) {
    const {t, i18n} = useTranslation('vote');
    const [params, setParams] = useSearchParams();
    const {view, reload, setView} = useGroupVotes(group?.id);
    const [startOpen, setStartOpen] = useState(false);
    const [initial, setInitial] = useState(null);
    const [ballotOpen, setBallotOpen] = useState(false);
    const [resultVote, setResultVote] = useState(null);
    const [askCancel, setAskCancel] = useState(false);
    const [busy, setBusy] = useState(false);
    // F-12: the movie night this vote is started for (/Group?voteFor=<nightId>); its winner fills the night's film.
    const [forNight, setForNight] = useState(null);
    // R-18: open by default while a vote runs; links from notifications open it too.
    const panel = usePanelOpen('group-vote', Boolean(view?.open));
    const setPanelOpen = panel[1];

    // A notification opens /Group?vote=<id>; a live swipe offers /Group?voteFrom=<sessionId> with its matches;
    // a movie night "decided on the night" offers /Group?voteFor=<nightId>.
    useEffect(() => {
        if (!view) return;
        const voteId = params.get('vote');
        const from = params.get('voteFrom');
        const night = params.get('voteFor');
        if (!voteId && !from && !night) return;
        setPanelOpen(true);
        const next = new URLSearchParams(params);
        next.delete('vote');
        next.delete('voteFrom');
        next.delete('voteFor');
        setParams(next, {replace: true});
        if (night) {
            if (!view.entitled) return;
            if (view.open) {
                // A vote is already running: it decides this night.
                linkNight(night, view.open.id);
                setBallotOpen(true);
            } else {
                setForNight(night);
                setInitial(null);
                setStartOpen(true);
            }
        } else if (voteId) {
            if (view.open && String(view.open.id) === voteId) setBallotOpen(true);
            const done = view.recent.find((v) => String(v.id) === voteId);
            if (done) setResultVote(done);
        } else if (from && view.entitled && !view.open) {
            liveSwipeService.get(from).then((session) => {
                if (session.groupKey !== group.groupKey) return;
                setInitial(session.shared.matches.map((m) => ({
                    imdbId: m.film.imdbId, title: m.film.title, poster: m.film.poster, year: m.film.year, source: 'MATCH',
                })));
                setStartOpen(true);
            }).catch(() => {});
        }
    }, [view, params, setParams, group, setPanelOpen]);

    if (!view) return null;
    const open = view.open;
    const last = view.recent[0];
    const votedCount = open ? open.voters.filter((v) => v.voted).length : 0;
    const iVoted = open ? open.myRanking.length > 0 : false;

    const cancel = async () => {
        setBusy(true);
        try {
            await groupVoteService.cancel(open.id);
        } catch {
            // The reload shows the current state.
        }
        await reload();
        setBusy(false);
    };

    return (
        <PanelSection id="group-vote" titleId="vote-title" title={t('title')} icon={Vote} state={panel}
                      summary={open ? `${votedCount}/${open.voters.length}` : null}
                      actions={!open && view.entitled && (
                          <button type="button" className={primaryButton} onClick={() => { setInitial(null); setStartOpen(true); }}>
                              <Plus className="h-4 w-4" aria-hidden="true"/>{t('startButton')}
                          </button>
                      )}>

            {open ? (
                <motion.div initial={{opacity: 0, y: 8}} animate={{opacity: 1, y: 0}} transition={{duration: 0.2, ease: 'easeOut'}}
                            className="space-y-3">
                    <p className="text-sm text-foreground">{t('open.summary', {name: open.startedByMe ? t('you') : open.startedBy, count: open.candidates.length})}</p>
                    <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
                        <Clock className="h-3.5 w-3.5" aria-hidden="true"/>
                        {t('open.deadline', {time: local(open.deadlineAt).toLocaleString(i18n.language, {weekday: 'short', hour: '2-digit', minute: '2-digit'})})}
                    </p>
                    <div>
                        <p className="mb-1 text-xs font-medium text-foreground">{t('open.progress', {voted: votedCount, total: open.voters.length})}</p>
                        <ul className="flex flex-wrap gap-1.5">
                            {open.voters.map((v) => (
                                <li key={v.userId} className={`rounded-full border px-2.5 py-0.5 text-xs ${v.voted ? 'border-primary/40 bg-primary/10 text-primary' : 'border-border text-muted-foreground'}`}>
                                    {v.me ? t('you') : v.name} · {v.voted ? t('open.voted') : t('open.waiting')}
                                </li>
                            ))}
                        </ul>
                    </div>
                    <div className="flex flex-wrap gap-2">
                        <button type="button" className={primaryButton} onClick={() => setBallotOpen(true)}>
                            <ListOrdered className="h-4 w-4" aria-hidden="true"/>{iVoted ? t('open.change') : t('open.rank')}
                        </button>
                        {open.canCancel && (
                            <button type="button" className={secondaryButton} onClick={() => setAskCancel(true)} disabled={busy}>{t('open.cancel')}</button>
                        )}
                    </div>
                    <BallotDialog vote={open} open={ballotOpen} onOpenChange={setBallotOpen} t={t}
                                  onCast={(v) => {
                                      setBallotOpen(false);
                                      if (v.status === 'CLOSED') {
                                          setResultVote(v);
                                          window.dispatchEvent(new Event(CHANGED_EVENT));
                                      }
                                      reload();
                                  }}/>
                </motion.div>
            ) : last?.result ? (
                <div className="flex flex-wrap items-center justify-between gap-3">
                    <p className="flex items-center gap-2 text-sm text-foreground">
                        <Trophy className="h-4 w-4 text-primary" aria-hidden="true"/>
                        {last.result.winner
                            ? t('last.winner', {title: last.candidates.find((c) => c.imdbId === last.result.winner)?.title})
                            : t('last.noVotes')}
                    </p>
                    <button type="button" className={secondaryButton} onClick={() => setResultVote(last)}>{t('last.how')}</button>
                </div>
            ) : view.entitled ? (
                <p className="text-sm text-muted-foreground">{t('empty')}</p>
            ) : null}

            {!view.entitled && !open && <div className="mt-3"><Locked t={t}/></div>}

            {view.entitled && (
                <StartDialog open={startOpen} onOpenChange={(o) => { setStartOpen(o); if (!o) setForNight(null); }} group={group} initial={initial} t={t}
                             onStarted={(v) => {
                                 setStartOpen(false);
                                 if (forNight) linkNight(forNight, v.id);
                                 setForNight(null);
                                 setView((cur) => cur && ({...cur, open: v}));
                                 setBallotOpen(true);
                             }}/>
            )}
            <ConfirmDialog open={askCancel} onClose={() => setAskCancel(false)} title={t('cancelDialog.title')}
                           body={t('cancelDialog.body')} action={t('open.cancel')} onConfirm={cancel}/>
            {resultVote?.result && (
                <ResultDialog vote={resultVote} open={Boolean(resultVote)} group={group} t={t}
                              onListChanged={onListChanged} onOpenChange={(o) => !o && setResultVote(null)}/>
            )}
        </PanelSection>
    );
}
