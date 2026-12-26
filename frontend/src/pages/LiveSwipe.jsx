import React, {useCallback, useEffect, useMemo, useRef, useState} from "react";
import {AnimatePresence, motion, useMotionValue, useTransform} from "framer-motion";
import { Heart, Loader2, Lock, Play, Radio, Sparkles, Users, X} from "lucide-react";
import {useTranslation} from "react-i18next";
import {genreNames, runtimeText} from "@/lib/filmText";
import {Link, useNavigate, useSearchParams} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {useAuth} from "@/lib/AuthContext";
import {liveSwipeService} from "@/services/liveSwipeService";
import {watchGroupService} from "@/services/watchGroupService";
import InviteShare from "@/components/InviteShare";
import MatchScreen from "@/components/swipe/MatchScreen";
import ConfirmDialog from "@/components/ui/ConfirmDialog";
import Poster from '@/components/ui/Poster';
import {pricingUrl} from "@/lib/planPrompt";

// F-02: live swipe. The lobby lists open sessions (the partner's or a group's) and starts new ones; the session view
// shows the shared deck, everyone's progress and matches, kept live by the server's event stream.

const card = "rounded-2xl panel p-5";
const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-5 py-2.5 font-semibold text-primary-foreground transition-opacity hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl glass px-4 py-2.5 font-semibold text-foreground transition-colors hover:bg-white/10 disabled:cursor-not-allowed disabled:opacity-50";
const field = "w-full rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground";

const GENRES = ["Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary", "Drama", "Family", "Fantasy",
    "Horror", "Mystery", "Romance", "Sci-Fi", "Thriller"];
const MOODS = ["romantic", "exciting", "happy", "cozy", "thrilling", "uplifting", "nostalgic", "mysterious",
    "adventurous", "emotional", "passionate", "inspiring"];
const RUNTIMES = [90, 120, 150];
// F-10: what a deck deals; "movie" is the default and sends nothing.
const CONTENT_TYPES = ["movie", "series", "all"];
const SWIPE_DISTANCE = 110;
// Entrances ease out in 200 ms. A liked ticket (custom = 1) tears along its seam and both halves fly up; a skipped one
// (custom = -1) lets go of the wire and drops. It leaves on top of the next card and takes no more taps.
const TEAR = [0, 0.35, 1];
const CARD_MOTION = {
    enter: {opacity: 0, scale: 0.97},
    center: {opacity: 1, scale: 1, transition: {duration: 0.2, ease: "easeOut"}},
    leave: (dir) => (dir > 0
        ? {x: 24, opacity: [1, 1, 0], zIndex: 2, pointerEvents: "none", transition: {duration: 0.5, times: [0, 0.6, 1], x: {duration: 0.2}}}
        : {x: -120, y: 420, opacity: 0, zIndex: 2, pointerEvents: "none",
            transition: {duration: 0.42, ease: [0.5, 0, 0.9, 0.6], x: {duration: 0.42, ease: "easeOut"}, opacity: {delay: 0.2, duration: 0.22}}}),
};
const POSTER_MOTION = {
    leave: (dir) => (dir > 0
        ? {y: [0, -12, -460], rotate: [0, -5, -14], transition: {duration: 0.5, times: TEAR, ease: ["easeOut", "easeIn"]}} : {}),
};
const STUB_MOTION = {
    leave: (dir) => (dir > 0
        ? {x: [0, 8, 46], y: [0, 14, -380], rotate: [0, 7, 22], transition: {duration: 0.5, times: TEAR, ease: ["easeOut", "easeIn"]}} : {}),
};

const errorText = (error, t) => error?.response?.data?.message || error?.message || t("error");

export default function LiveSwipe() {
    const {t} = useTranslation("swipe");
    const {user, isLoading} = useAuth();
    const [params] = useSearchParams();
    const sessionId = params.get("session");

    if (isLoading) {
        return <div className="flex min-h-[60vh] items-center justify-center"><Loader2
            className="h-8 w-8 animate-spin text-primary" aria-label={t("loading")}/></div>;
    }
    if (!user) {
        return (
            <div className="flex min-h-[60vh] items-center justify-center">
                <div className="text-center">
                    <h1 className="mb-4 text-2xl font-bold text-foreground">{t("loginPrompt")}</h1>
                    <a href="/login" className={primaryButton}>{t("common:actions.logIn")}</a>
                </div>
            </div>
        );
    }
    return sessionId ? <Session key={sessionId} id={sessionId}/> : <Lobby user={user}/>;
}

// ------------------------------------------------------------------ lobby

function Lobby({user}) {
    const {t} = useTranslation("swipe");
    const navigate = useNavigate();
    const [sessions, setSessions] = useState(null);
    const [groups, setGroups] = useState([]);
    const [target, setTarget] = useState(user.partner_id ? "COUPLE" : "");
    const [filters, setFilters] = useState({genres: [], yearFrom: "", yearTo: "", maxRuntime: "", mood: ""});
    // F-10: films (default), series or both; free on every plan, unlike the filters below.
    const [content, setContent] = useState("movie");
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);

    // The partner's new session shows up here within a few seconds.
    useEffect(() => {
        let alive = true;
        const load = () => liveSwipeService.open().then((list) => alive && setSessions(list))
            .catch(() => alive && setSessions((prev) => prev || []));
        load();
        // A forgotten tab in the background must not keep the database awake.
        const timer = setInterval(() => {
            if (document.visibilityState === "visible") load();
        }, 5000);
        return () => {
            alive = false;
            clearInterval(timer);
        };
    }, []);

    useEffect(() => {
        watchGroupService.getMyGroups().then((list) => {
            setGroups(list);
            setTarget((prev) => prev || (list[0] ? list[0].groupKey : ""));
        }).catch(() => setGroups([]));
    }, []);

    const ent = user.entitlements;
    const isGroup = target && target !== "COUPLE";
    const filtersAllowed = isGroup ? Boolean(ent?.group?.groupSwipe) : Boolean(ent?.us?.swipeFilters);
    // Duo lifts the limits for the couple, the host's Group plan for the group; Solo changes neither.
    const limited = ent?.free && !(isGroup ? ent.group : ent.us)?.upgraded;

    const toggleGenre = (genre) => setFilters((f) => ({
        ...f, genres: f.genres.includes(genre) ? f.genres.filter((g) => g !== genre) : [...f.genres, genre],
    }));

    const start = async () => {
        setBusy(true);
        setError(null);
        const paid = filtersAllowed ? {
            genres: filters.genres.length ? filters.genres : undefined,
            yearFrom: filters.yearFrom ? Number(filters.yearFrom) : undefined,
            yearTo: filters.yearTo ? Number(filters.yearTo) : undefined,
            maxRuntime: filters.maxRuntime ? Number(filters.maxRuntime) : undefined,
            mood: filters.mood || undefined,
        } : undefined;
        const chosen = content === "movie" ? paid : {...paid, content};
        try {
            const view = await liveSwipeService.start(isGroup
                ? {kind: "GROUP", groupKey: target, filters: chosen} : {kind: "COUPLE", filters: chosen});
            navigate(`${createPageUrl("Swipe")}?session=${view.id}`);
        } catch (e) {
            setError(errorText(e, t));
            setBusy(false);
        }
    };

    return (
        <div className="mx-auto max-w-3xl px-4 py-8 lg:px-8">
            <motion.header initial={{opacity: 0, y: 8}} animate={{opacity: 1, y: 0}}
                           transition={{duration: 0.25, ease: "easeOut"}} className="mb-6">
                <h1 className="flex items-center gap-2 text-3xl font-bold text-foreground">
                    <Sparkles className="h-7 w-7 text-primary" aria-hidden="true"/>{t("title")}
                </h1>
                <p className="mt-2 text-muted-foreground">{t("intro")}</p>
            </motion.header>

            <section aria-labelledby="open-title" className={`${card} mb-6`}>
                <h2 id="open-title" className="mb-3 flex items-center gap-2 text-lg font-semibold text-foreground">
                    <Radio className="h-5 w-5 text-primary" aria-hidden="true"/>{t("open.title")}
                </h2>
                {sessions === null ? (
                    <Loader2 className="h-5 w-5 animate-spin text-primary" aria-label={t("loading")}/>
                ) : sessions.length === 0 ? (
                    <p className="text-sm text-muted-foreground">{t("open.empty")}</p>
                ) : (
                    <ul className="space-y-3">
                        {sessions.map((s) => (
                            <li key={s.id} className="flex flex-wrap items-center justify-between gap-3 rounded-xl glass p-3">
                                <div>
                                    <p className="font-medium text-foreground">
                                        {s.kind === "GROUP" ? t("open.group", {name: s.groupName})
                                            : s.kind === "INVITE" ? t("open.invite") : t("open.couple")}
                                    </p>
                                    <p className="text-xs text-muted-foreground">
                                        {s.startedByMe ? t("open.byYou") : t("open.startedBy", {name: s.startedBy})}
                                    </p>
                                </div>
                                <Link to={`${createPageUrl("Swipe")}?session=${s.id}`} className={primaryButton}>
                                    <Play className="h-4 w-4" aria-hidden="true"/>
                                    {s.joined ? t("open.resume") : t("open.join")}
                                </Link>
                            </li>
                        ))}
                    </ul>
                )}
            </section>

            <section aria-labelledby="invite-title" className={`${card} mb-6`}>
                <h2 id="invite-title" className="mb-1 text-lg font-semibold text-foreground">{t("invite.title")}</h2>
                <p className="mb-4 text-sm text-muted-foreground">{t("invite.intro")}</p>
                <InviteShare/>
            </section>

            <section aria-labelledby="start-title" className={card}>
                <h2 id="start-title" className="mb-4 text-lg font-semibold text-foreground">{t("start.title")}</h2>
                {!user.partner_id && groups.length === 0 ? (
                    <div>
                        <p className="mb-3 text-sm text-muted-foreground">{t("start.needPartner")}</p>
                        <Link to={createPageUrl("Couple")} className={secondaryButton}>{t("start.linkPartner")}</Link>
                    </div>
                ) : (
                    <>
                        <label htmlFor="swipe-target" className="mb-1 block text-sm font-medium text-foreground">{t("start.for")}</label>
                        <select id="swipe-target" className={`${field} mb-4 cursor-pointer`} value={target}
                                onChange={(e) => setTarget(e.target.value)}>
                            {user.partner_id && <option value="COUPLE">{t("start.couple")}</option>}
                            {groups.map((g) => <option key={g.groupKey} value={g.groupKey}>{t("start.group", {name: g.name})}</option>)}
                        </select>

                        <label htmlFor="swipe-content" className="mb-1 block text-sm font-medium text-foreground">{t("start.content")}</label>
                        <select id="swipe-content" className={`${field} mb-4 cursor-pointer`} value={content}
                                onChange={(e) => setContent(e.target.value)}>
                            {CONTENT_TYPES.map((c) => <option key={c} value={c}>{t(`start.contentTypes.${c}`)}</option>)}
                        </select>

                        <fieldset className="mb-4 rounded-xl border border-border p-4">
                            <legend className="px-1 text-sm font-semibold text-foreground">{t("filters.title")}</legend>
                            {!filtersAllowed ? (
                                <p className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground">
                                    <Lock className="h-4 w-4" aria-hidden="true"/>{t("filters.locked")}
                                    <Link to={pricingUrl("SWIPE_FILTERS")} className="font-medium text-primary underline-offset-2 hover:underline">
                                        {t("filters.seePlans")}
                                    </Link>
                                </p>
                            ) : (
                                <div className="space-y-4">
                                    <div>
                                        <p id="genres-label" className="mb-2 text-sm font-medium text-foreground">{t("filters.genres")}</p>
                                        <div role="group" aria-labelledby="genres-label" className="flex flex-wrap gap-2">
                                            {GENRES.map((g) => (
                                                <button key={g} type="button" aria-pressed={filters.genres.includes(g)}
                                                        onClick={() => toggleGenre(g)}
                                                        className={`cursor-pointer rounded-md border px-3 py-1 text-sm transition-colors ${filters.genres.includes(g)
                                                            ? "border-primary bg-primary/15 text-foreground" : "border-border text-muted-foreground hover:bg-secondary"}`}>
                                                    {t(`common:genres.${g}`)}
                                                </button>
                                            ))}
                                        </div>
                                    </div>
                                    <div className="grid grid-cols-1 gap-3 min-[360px]:grid-cols-2 sm:grid-cols-4">
                                        <div>
                                            <label htmlFor="year-from" className="mb-1 block text-xs text-muted-foreground">{t("filters.yearFrom")}</label>
                                            <input id="year-from" type="number" inputMode="numeric" min="1900" max="2100" className={field}
                                                   value={filters.yearFrom} onChange={(e) => setFilters({...filters, yearFrom: e.target.value})}/>
                                        </div>
                                        <div>
                                            <label htmlFor="year-to" className="mb-1 block text-xs text-muted-foreground">{t("filters.yearTo")}</label>
                                            <input id="year-to" type="number" inputMode="numeric" min="1900" max="2100" className={field}
                                                   value={filters.yearTo} onChange={(e) => setFilters({...filters, yearTo: e.target.value})}/>
                                        </div>
                                        <div>
                                            <label htmlFor="max-runtime" className="mb-1 block text-xs text-muted-foreground">{t("filters.maxRuntime")}</label>
                                            <select id="max-runtime" className={`${field} cursor-pointer`} value={filters.maxRuntime}
                                                    onChange={(e) => setFilters({...filters, maxRuntime: e.target.value})}>
                                                <option value="">{t("filters.anyRuntime")}</option>
                                                {RUNTIMES.map((m) => <option key={m} value={m}>{t("filters.minutes", {value: m})}</option>)}
                                            </select>
                                        </div>
                                        <div>
                                            <label htmlFor="mood" className="mb-1 block text-xs text-muted-foreground">{t("filters.mood")}</label>
                                            <select id="mood" className={`${field} cursor-pointer`} value={filters.mood}
                                                    onChange={(e) => setFilters({...filters, mood: e.target.value})}>
                                                <option value="">{t("filters.anyMood")}</option>
                                                {MOODS.map((m) => <option key={m} value={m}>{t(`common:moods.${m}`)}</option>)}
                                            </select>
                                        </div>
                                    </div>
                                </div>
                            )}
                        </fieldset>

                        <p className="mb-4 text-xs text-muted-foreground">
                            {limited ? t(isGroup ? "start.freeNoteGroup" : "start.freeNote",
                                {sessions: ent.free.liveSwipeSessionsPerWeek, cards: ent.free.liveSwipeCardsPerSession})
                                : t("start.unlimitedNote")}
                        </p>
                        {error && <p role="alert" className="mb-3 text-sm text-red-400">{error}</p>}
                        <button type="button" className={primaryButton} onClick={start} disabled={busy || !target}>
                            {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>
                                : <Sparkles className="h-4 w-4" aria-hidden="true"/>}
                            {busy ? t("start.starting") : t("start.button")}
                        </button>
                    </>
                )}
            </section>
        </div>
    );
}

// ------------------------------------------------------------------ session

/** The signed-in client of a session: opening a session link always joins (or re-opens) it. */
const userClient = {
    guest: false,
    load: (id) => liveSwipeService.join(id).catch((e) => {
        if (e?.response?.data?.code === "LIVE_SWIPE_ENDED") throw e;
        return liveSwipeService.get(id);
    }),
    swipe: liveSwipeService.swipe,
    stream: liveSwipeService.stream,
    end: liveSwipeService.end,
    addToList: liveSwipeService.addToList,
};

/**
 * One live swipe session. F-01: a guest passes a guest `client` (no ending, no lists, no invites) and a `guestPanel`
 * shown under the people (the sign-up offer).
 */
export function Session({id, client = userClient, guestPanel = null}) {
    const {t} = useTranslation("swipe");
    const {noteAdded} = useAuth();
    const guest = client.guest;
    const [view, setView] = useState(null);
    const [shared, setShared] = useState(null);
    const [mySwipes, setMySwipes] = useState({});
    const [error, setError] = useState(null);
    const [connected, setConnected] = useState(true);
    const [match, setMatch] = useState(null);
    const [announcement, setAnnouncement] = useState("");
    const [added, setAdded] = useState({});
    const [adding, setAdding] = useState(null);
    const [ending, setEnding] = useState(false);
    const [exitDir, setExitDir] = useState(1);
    const seen = useRef(null);

    const noteMatches = useCallback((matches) => {
        if (!seen.current) return;
        for (const m of matches || []) {
            if (!seen.current.has(m.film.imdbId)) {
                seen.current.add(m.film.imdbId);
                setMatch(m);
                setAnnouncement(t("match.announce", {title: m.film.title}));
            }
        }
    }, [t]);

    const applyShared = useCallback((state) => {
        setShared((prev) => (!prev || state.version >= prev.version ? state : prev));
        noteMatches(state.matches);
    }, [noteMatches]);

    useEffect(() => {
        let alive = true;
        client.load(id).then((v) => {
            if (!alive) return;
            seen.current = new Set(v.shared.matches.map((m) => m.film.imdbId));
            setView(v);
            setShared(v.shared);
            setMySwipes(v.mySwipes || {});
        }).catch((e) => alive && setError(errorText(e, t)));
        return () => {
            alive = false;
        };
    }, [id, t, client]);

    useEffect(() => {
        if (!view) return undefined;
        const controller = new AbortController();
        client.stream({id, onState: applyShared, onConnection: setConnected, signal: controller.signal})
            .catch((e) => !controller.signal.aborted && setError(errorText(e, t)));
        return () => controller.abort();
    }, [id, view, applyShared, t, client]);

    const active = shared?.status === "ACTIVE";
    const current = useMemo(() => view?.cards.find((c) => !(c.imdbId in mySwipes)), [view, mySwipes]);
    const total = view?.cards.length || 0;

    const decide = useCallback(async (liked) => {
        if (!current || !active) return;
        const film = current;
        setError(null);
        setExitDir(liked ? 1 : -1);
        setMySwipes((prev) => ({...prev, [film.imdbId]: liked}));
        try {
            const result = await client.swipe(id, film.imdbId, liked);
            if (result.matched) noteMatches([result.matched]);
        } catch (e) {
            if (e?.response?.data?.code === "LIVE_SWIPE_ENDED") {
                setShared((prev) => (prev ? {...prev, status: "ENDED"} : prev));
            } else {
                setMySwipes((prev) => {
                    const next = {...prev};
                    delete next[film.imdbId];
                    return next;
                });
            }
            setError(errorText(e, t));
        }
    }, [current, active, id, noteMatches, t, client]);

    const onKeyDown = (e) => {
        if (e.key === "ArrowRight") {
            e.preventDefault();
            decide(true);
        } else if (e.key === "ArrowLeft") {
            e.preventDefault();
            decide(false);
        }
    };

    const addToList = async (imdbId) => {
        setAdding(imdbId);
        setError(null);
        try {
            await client.addToList(id, imdbId);
            setAdded((prev) => ({...prev, [imdbId]: true}));
            noteAdded(view.kind === "GROUP" ? "group" : "couple", imdbId);
        } catch (e) {
            setError(errorText(e, t));
        } finally {
            setAdding(null);
        }
    };

    const [askEnd, setAskEnd] = useState(false);
    const end = async () => {
        setEnding(true);
        try {
            await client.end(id);
            setShared((prev) => (prev ? {...prev, status: "ENDED"} : prev));
        } catch (e) {
            setError(errorText(e, t));
        } finally {
            setEnding(false);
        }
    };

    const backLink = guest ? null : (
        <Link to={createPageUrl("Swipe")} className="text-sm font-medium text-primary underline-offset-2 hover:underline">
            {t("session.back")}
        </Link>
    );

    if (!view) {
        return (
            <div className="mx-auto flex min-h-[60vh] max-w-3xl flex-col items-center justify-center gap-4 px-4">
                <h1 className="sr-only">{t("session.title")}</h1>
                {error ? <p role="alert" className="text-sm text-red-400">{error}</p>
                    : <Loader2 className="h-8 w-8 animate-spin text-primary" aria-label={t("loading")}/>}
                {error && backLink}
            </div>
        );
    }

    const addLabel = view.kind === "GROUP" ? t("match.addGroup") : t("match.addCouple");
    const matchButton = (imdbId) => guest ? null : (
        <button type="button" className={added[imdbId] ? secondaryButton : primaryButton}
                disabled={added[imdbId] || adding === imdbId} onClick={() => addToList(imdbId)}>
            {adding === imdbId ? t("match.adding") : added[imdbId] ? t("match.added") : addLabel}
        </button>
    );

    return (
        <div className="mx-auto flex max-w-3xl flex-col px-4 py-3 md:py-6 lg:px-8">
            <p role="status" aria-live="polite" className="sr-only">{announcement}</p>
            <header className="mb-4 flex flex-wrap items-center justify-between gap-3">
                <div className="min-w-0">
                    {backLink}
                    <h1 className="mt-1 text-2xl font-bold text-foreground [overflow-wrap:anywhere]">
                        {view.groupName ? `${t("session.title")} · ${view.groupName}` : t("session.title")}
                    </h1>
                </div>
                {!guest && view.startedByMe && active && (
                    <button type="button" className={secondaryButton} onClick={() => setAskEnd(true)} disabled={ending}>
                        {ending ? t("session.ending") : t("session.end")}
                    </button>
                )}
            </header>
            <ConfirmDialog open={askEnd && active} onClose={() => setAskEnd(false)} title={t("session.endTitle")}
                           body={t("session.endBody")} action={t("session.end")} onConfirm={end}/>

            {!connected && active && <p className="mb-3 text-xs text-muted-foreground">{t("session.reconnecting")}</p>}
            {error && <p role="alert" className="mb-3 text-sm text-red-400">{error}</p>}

            <section aria-labelledby="people-title" className="mb-4 max-md:order-2">
                <h2 id="people-title" className="mb-2 flex items-center gap-2 text-sm font-semibold text-muted-foreground">
                    <Users className="h-4 w-4" aria-hidden="true"/>{t("session.people")}
                </h2>
                <ul className="flex flex-wrap gap-2">
                    {shared.participants.map((p) => (
                        <li key={p.id} className="rounded-full glass px-3 py-1 text-sm text-foreground">
                            {p.id === view.myParticipantId ? t("session.you", {name: p.name}) : p.name}
                            {p.guest && <span className="ml-1 text-xs text-muted-foreground">{t("invite.guestTag")}</span>}
                            <span className="ml-2 text-xs text-muted-foreground">
                                {t("session.progress", {done: p.swiped, total: shared.cardCount})}
                            </span>
                        </li>
                    ))}
                </ul>
                {shared.participants.length < 2 && active && (
                    <p className="mt-2 text-xs text-muted-foreground">{t("session.waiting")}</p>
                )}
                {!guest && active && (
                    <div className="mt-3">
                        <InviteShare sessionId={id} compact/>
                    </div>
                )}
            </section>
            {guestPanel && <div className="max-md:order-2">{guestPanel}</div>}

            <MatchScreen film={match?.film} onClose={() => setMatch(null)} error={error}>
                {match && matchButton(match.film.imdbId)}
                <button type="button" className={secondaryButton} onClick={() => setMatch(null)}>{t("match.dismiss")}</button>
            </MatchScreen>

            <section aria-labelledby="deck-title" className="mb-6 max-md:order-1">
                <h2 id="deck-title" className="sr-only">{t("session.deck")}</h2>
                {!active ? (
                    <div className={`${card} text-center`}>
                        <p className="mb-3 text-foreground">{t("session.ended")}</p>
                        {!guest && <Link to={createPageUrl("Swipe")} className={primaryButton}>{t("session.startNew")}</Link>}
                    </div>
                ) : !current ? (
                    <p className={`${card} text-center text-muted-foreground`}>{t("session.done")}</p>
                ) : (
                    <div onKeyDown={onKeyDown} className="mx-auto max-w-sm">
                        <p id="deck-hint" className="mb-2 text-center text-xs text-muted-foreground max-md:sr-only">{t("session.cardHint")}</p>
                        {/* R-21: the card is the size of a film card in the lists (14rem wide, a 2:3 poster; smaller, as
                            in the two-column lists, where a short phone screen would hide the buttons). */}
                        <div className="relative mx-auto h-[29.5rem] w-56 [@media(max-width:767px)_and_(max-height:760px)]:h-[22.25rem] [@media(max-width:767px)_and_(max-height:760px)]:w-44">
                            <AnimatePresence initial={false} custom={exitDir}>
                                <SwipeCard key={current.imdbId} film={current} onDecide={decide}
                                           position={Object.keys(mySwipes).length + 1} total={total}/>
                            </AnimatePresence>
                        </div>
                        {/* Two equal columns, so the words stand under their buttons. */}
                        <div className="mx-auto mt-4 grid w-fit grid-cols-2 place-items-center gap-x-4 gap-y-1.5">
                            <button type="button" onClick={() => decide(false)} aria-describedby="deck-hint"
                                    aria-label={t("session.skipFilm", {title: current.title})}
                                    className="flex h-14 w-14 cursor-pointer items-center justify-center rounded-md glass text-foreground transition-transform hover:bg-secondary active:scale-95">
                                <X className="h-6 w-6" aria-hidden="true"/>
                            </button>
                            <button type="button" onClick={() => decide(true)} aria-describedby="deck-hint"
                                    aria-label={t("session.likeFilm", {title: current.title})}
                                    className="flex h-16 w-16 cursor-pointer items-center justify-center rounded-md bg-primary text-primary-foreground shadow-ticket transition-transform hover:opacity-90 active:scale-95">
                                <Heart className="h-7 w-7" aria-hidden="true"/>
                            </button>
                            <span className="text-xs text-muted-foreground" aria-hidden="true">{t("session.skip")}</span>
                            <span className="text-xs text-muted-foreground" aria-hidden="true">{t("session.like")}</span>
                        </div>
                    </div>
                )}
            </section>

            <section aria-labelledby="matches-title" className={`${card} max-md:order-3`}>
                <h2 id="matches-title" className="mb-3 flex items-center gap-2 text-lg font-semibold text-foreground">
                    <Heart className="h-5 w-5 text-primary" aria-hidden="true"/>{t("match.listTitle")}
                </h2>
                {/* F-11: three or more group matches can go straight into a ranked vote. */}
                {!guest && view.kind === "GROUP" && shared.matches.length >= 3 && (
                    <Link to={`${createPageUrl("Group")}?voteFrom=${view.id}`} className={`${secondaryButton} mb-3`}>
                        {t("match.vote")}
                    </Link>
                )}
                {shared.matches.length === 0 ? (
                    <p className="text-sm text-muted-foreground">{t("match.none")}</p>
                ) : (
                    <ul className="space-y-3">
                        {shared.matches.map((m) => (
                            <li key={m.film.imdbId} className="flex flex-wrap items-center gap-3">
                                <Poster draggable={false} src={m.film.poster} imdbId={m.film.imdbId} className="h-16 w-11 shrink-0 rounded-md"/>
                                <div className="min-w-[8rem] flex-1">
                                    <p className="line-clamp-2 break-words font-medium text-foreground">{m.film.title}</p>
                                    {m.film.year && <p className="text-xs text-muted-foreground">{m.film.year}</p>}
                                </div>
                                {matchButton(m.film.imdbId)}
                            </li>
                        ))}
                    </ul>
                )}
            </section>
        </div>
    );
}

/** The top card: drag it right (would watch) or left (skip); see CARD_MOTION for how it leaves. */
function SwipeCard({film, onDecide, position, total}) {
    const {t} = useTranslation("swipe");
    const x = useMotionValue(0);
    const rotate = useTransform(x, [-200, 200], [-8, 8]);
    return (
        <motion.article
            aria-label={film.title}
            className="ticket absolute inset-0 cursor-grab touch-pan-y select-none active:cursor-grabbing"
            style={{x, rotate}}
            drag="x"
            dragConstraints={{left: 0, right: 0}}
            dragElastic={0.9}
            onDragEnd={(e, info) => {
                if (info.offset.x > SWIPE_DISTANCE || info.velocity.x > 700) onDecide(true);
                else if (info.offset.x < -SWIPE_DISTANCE || info.velocity.x < -700) onDecide(false);
            }}
            variants={CARD_MOTION}
            initial="enter"
            animate="center"
            exit="leave"
        >
            <motion.div variants={POSTER_MOTION} className="ticket-poster"><Poster draggable={false} src={film.poster} imdbId={film.imdbId} className="h-full w-full"/></motion.div>
            <motion.div variants={STUB_MOTION} className="ticket-stub min-h-0 !gap-1 !px-3 !py-3">
                <h3 className="line-clamp-2 text-sm font-semibold leading-snug text-foreground">{film.title}</h3>
                <p className="text-xs text-muted-foreground">
                    {[film.type === "series"
                        ? (film.seasons ? t("session.seriesSeasons", {count: film.seasons}) : t("session.series")) : null,
                        film.year, runtimeText(t, film.runtime), film.imdbRating ? t("session.rating", {rating: film.imdbRating}) : null]
                        .filter(Boolean).join(" · ")}
                </p>
                {film.genre && <p className="truncate text-xs text-muted-foreground">{genreNames(t, film.genre).join(", ")}</p>}
                {film.plot && film.plot !== "N/A" && <p className="line-clamp-2 text-xs text-foreground/80 [@media(max-width:767px)_and_(max-height:760px)]:hidden">{film.plot}</p>}
                <p className="mt-auto text-right text-xs text-muted-foreground">{t("session.progress", {done: position, total})}</p>
            </motion.div>
        </motion.article>
    );
}
