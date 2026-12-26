import React, {useEffect, useRef, useState} from "react";
import { motion} from "framer-motion";
import SpaceTabs, {cardMotion} from "@/components/space/SpaceTabs";
import ConfirmDialog from '@/components/ui/ConfirmDialog';
import {useToast} from '@/components/ui/use-toast';
import HangingTicket from "@/components/ui/HangingTicket";
import StatsHeader from "@/components/space/StatsHeader";
import MyTaste from "@/components/taste/MyTaste";
import WrappedEntry from "@/components/wrapped/WrappedEntry";
import {Award, BookmarkCheck, Eye, Film, Heart, Loader2, Star, Trash2, Upload} from "lucide-react";
import {Trans, useTranslation} from "react-i18next";
import {UserFavorite} from "@/entities/UserFavorite";
import {User} from "@/entities/User";
import MovieDetails from "../components/movie/MovieDetails";
import {Link} from 'react-router-dom';
import {createPageUrl} from '@/utils';
import {useAuth} from '@/lib/AuthContext';
import Pagination from "../components/ui/Pagination";
import Poster from "@/components/ui/Poster";
import ServerUnreachable from "../components/ui/ServerUnreachable";
import {isServerUnreachable} from '@/lib/publicRoutes';

const ITEMS_PER_PAGE = 20;

/** The genre most of the saved films have; the first by name on a tie. */
export function mostCommonGenre(films) {
    const counts = {};
    films.forEach((f) => new Set((f.genre || '').split(',').map((g) => g.trim()).filter((g) => g && g !== 'N/A'))
        .forEach((g) => { counts[g] = (counts[g] || 0) + 1; }));
    return Object.keys(counts).sort((a, b) => counts[b] - counts[a] || a.localeCompare(b))[0] || null;
}

function StarRating({rating, onChange, disabled, size = 'md'}) {
    const {t} = useTranslation('common');
    const [hover, setHover] = useState(null);
    const starSize = size === 'sm' ? 'w-4 h-4' : 'w-5 h-5';

    return (
        <div className="flex items-center gap-0.5" role="group" aria-label={t("rating.yours")}>
            {[1, 2, 3, 4, 5].map(starNum => {
                const halfVal = starNum - 0.5;
                const fullVal = starNum;
                const currentRating = hover !== null ? hover : (rating || 0);
                const isHalfFilled = currentRating >= halfVal && currentRating < fullVal;
                const isFullFilled = currentRating >= fullVal;
                return (
                    <div key={starNum} className={`relative ${starSize}`}
                         style={{cursor: disabled ? 'default' : 'pointer'}}>
                        <button type="button" disabled={disabled} aria-label={t('rating.rate', {value: halfVal})}
                             className="absolute inset-0 w-1/2 overflow-hidden z-10"
                             onMouseEnter={() => !disabled && setHover(halfVal)}
                             onMouseLeave={() => !disabled && setHover(null)}
                             onClick={(e) => {
                                 e.stopPropagation();
                                 !disabled && onChange(halfVal);
                             }}>
                            <Star
                                className={`${starSize} transition-colors ${(isHalfFilled || isFullFilled) ? 'fill-lamp text-lamp' : 'text-muted-foreground/30'}`}/>
                        </button>
                        <button type="button" disabled={disabled} aria-label={t('rating.rate', {value: fullVal})}
                             className="absolute inset-0 z-10" style={{clipPath: 'inset(0 0 0 50%)'}}
                             onMouseEnter={() => !disabled && setHover(fullVal)}
                             onMouseLeave={() => !disabled && setHover(null)}
                             onClick={(e) => {
                                 e.stopPropagation();
                                 !disabled && onChange(fullVal);
                             }}>
                            <Star
                                className={`${starSize} transition-colors ${isFullFilled ? 'fill-lamp text-lamp' : 'text-muted-foreground/30'}`}/>
                        </button>
                        <Star
                            className={`${starSize} ${isFullFilled ? 'fill-lamp text-lamp' : 'text-muted-foreground/30'}`}/>
                    </div>
                );
            })}
            {(rating || 0) > 0 && <span className="text-xs text-lamp ml-1 font-semibold">{rating}</span>}
        </div>
    );
}

export default function Favorites() {
    const {t, i18n} = useTranslation('favorites');
    const {user: authUser, isLoadingAuth, removeFavoriteId, userFavorites} = useAuth();
    const {toast} = useToast();
    const [removing, setRemoving] = useState(null);
    // The question keeps its film while it fades out.
    const lastRemoving = useRef(null);
    if (removing) lastRemoving.current = removing;
    const [favorites, setFavorites] = useState([]);
    const [selectedMovie, setSelectedMovie] = useState(null);
    const [isDetailsOpen, setIsDetailsOpen] = useState(false);
    const [isLoading, setIsLoading] = useState(true);
    const [user, setUser] = useState(null);
    const [currentPage, setCurrentPage] = useState(1);
    const listTop = useRef(null);
    const [activeTab, setActiveTab] = useState('all');
    const [loadFailed, setLoadFailed] = useState(false);

    useEffect(() => {
        loadFavorites();
    }, [authUser?.id]);

    // A film taken off (or put back on) the list in its own window changes the list behind it too.
    const known = useRef(userFavorites);
    useEffect(() => {
        const before = known.current || [];
        known.current = userFavorites;
        const gone = before.filter((id) => !userFavorites?.includes(id));
        if (gone.length) setFavorites((prev) => prev.filter((f) => !gone.includes(f.imdbId)));
        if (userFavorites?.some((id) => !before.includes(id))) {
            UserFavorite.list().then((favs) => Array.isArray(favs) && setFavorites(favs)).catch(() => {});
        }
    }, [userFavorites]);

    const loadFavorites = async () => {
        setIsLoading(true);
        setLoadFailed(false);
        try {
            const currentUser = await User.me();
            setUser(currentUser);
            if (currentUser) {
                const favs = await UserFavorite.list();
                setFavorites(Array.isArray(favs) ? favs : []);
            }
        } catch (error) {
            // Server down or 5xx: show a retry state, not "please log in" (IMP-07, T-17).
            setLoadFailed(isServerUnreachable(error));
        }
        setIsLoading(false);
    };

    const saveFailed = (error) => toast({
        variant: 'destructive',
        title: t('common:errors.title'),
        description: error.response?.data?.message || t('common:errors.saveFailed'),
    });

    /** A change that did not reach the server must not stay on the screen. */
    const putBack = (fav) => setFavorites(prev => prev.map(f => f.imdbId === fav.imdbId ? fav : f));

    const removeFavorite = async (imdbId) => {
        try {
            await UserFavorite.remove(imdbId);
            removeFavoriteId(imdbId);
            setFavorites(prev => prev.filter(fav => fav.imdbId !== imdbId));
        } catch (error) {
            saveFailed(error);
        }
    };

    const toggleWatchStatus = async (fav) => {
        const newStatus = fav.watchStatus === 'WATCHED' ? 'PLAN_TO_WATCH' : 'WATCHED';
        setFavorites(prev => prev.map(f =>
            f.imdbId === fav.imdbId ? {
                ...f,
                watchStatus: newStatus,
                userRating: newStatus === 'PLAN_TO_WATCH' ? null : f.userRating
            } : f
        ));
        try {
            await UserFavorite.updateStatus(fav.imdbId, {watchStatus: newStatus});
        } catch (error) {
            putBack(fav);
            saveFailed(error);
        }
    };

    const handleRating = async (fav, rating) => {
        setFavorites(prev => prev.map(f =>
            f.imdbId === fav.imdbId ? {...f, userRating: rating, watchStatus: 'WATCHED'} : f
        ));
        try {
            await UserFavorite.updateStatus(fav.imdbId, {userRating: rating, watchStatus: 'WATCHED'});
        } catch (error) {
            putBack(fav);
            saveFailed(error);
        }
    };

    const handleMovieSelect = (fav) => {
        setSelectedMovie({
            imdbID: fav.imdbId,
            id: fav.imdbId,
            title: fav.title,
            poster: fav.poster,
            year: fav.year,
            genre: fav.genre,
            type: fav.type
        });
        setIsDetailsOpen(true);
    };

    if (isLoadingAuth || isLoading) {
        return <div className="flex min-h-screen items-center justify-center"><Loader2
            className="h-8 w-8 animate-spin text-primary"/></div>;
    }

    if (loadFailed) {
        return <ServerUnreachable onRetry={loadFavorites}/>;
    }

    if (!user) {
        return (
            <div className="flex min-h-screen items-center justify-center">
                <div className="text-center">
                    <HangingTicket icon={Heart}/>
                    <h1 className="mb-4 text-2xl font-bold text-foreground">{t("loginPrompt")}</h1>
                    <a href="/login"
                       className="inline-block rounded-xl bg-primary shadow-ticket px-6 py-3 font-semibold text-primary-foreground">{t("common:actions.logIn")}</a>
                </div>
            </div>
        );
    }

    const filteredFavorites = activeTab === 'all' ? favorites
        : activeTab === 'watched' ? favorites.filter(f => f.watchStatus === 'WATCHED')
            : favorites.filter(f => f.watchStatus !== 'WATCHED');

    const watchedCount = favorites.filter(f => f.watchStatus === 'WATCHED').length;
    const planCount = favorites.filter(f => f.watchStatus !== 'WATCHED').length;
    const rated = favorites.filter(f => f.userRating > 0);
    const average = rated.length ? rated.reduce((sum, f) => sum + f.userRating, 0) / rated.length : null;
    const topGenre = mostCommonGenre(favorites);
    const tasteKey = favorites.map(f => `${f.imdbId}:${f.userRating || 0}`).join();
    const totalPages = Math.ceil(filteredFavorites.length / ITEMS_PER_PAGE);
    // The last page may be gone after a film left it.
    const page = Math.min(currentPage, Math.max(1, totalPages));
    const paginatedFavorites = filteredFavorites.slice((page - 1) * ITEMS_PER_PAGE, page * ITEMS_PER_PAGE);

    const activeId = selectedMovie ? (selectedMovie.imdbId || selectedMovie.imdb_id || selectedMovie.imdbID || selectedMovie.id) : null;
    const currentIdx = activeId ? paginatedFavorites.findIndex(m => (m.imdbId || m.imdb_id || m.imdbID || m.id) === activeId) : -1;
    const handleNext = currentIdx >= 0 && currentIdx < paginatedFavorites.length - 1 ? () => handleMovieSelect(paginatedFavorites[currentIdx + 1]) : undefined;
    const handlePrevious = currentIdx > 0 ? () => handleMovieSelect(paginatedFavorites[currentIdx - 1]) : undefined;

    return (
        <div className="min-h-screen pb-8">
            <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
                <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} className="mb-4 sm:mb-8">
                    <h1 className="mb-2 text-3xl font-bold sm:mb-3 sm:text-5xl">
                        <Trans t={t} i18nKey="title" components={{em: <span className="text-primary"/>}}/>
                    </h1>
                    <p className="text-sm text-muted-foreground sm:mt-2 sm:text-base">{t("subtitle")}</p>
                    <Link to={createPageUrl("Import")}
                          className="mt-2 inline-flex min-h-11 cursor-pointer items-center gap-2 text-sm font-medium text-primary underline-offset-4 hover:underline">
                        <Upload className="h-4 w-4" aria-hidden="true"/>{t("importLink")}
                    </Link>
                </motion.div>

                {/* R-19: the stats header in the Group design; R-14, R-15: the shared tab bar. */}
                <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} transition={{delay: 0.1}}
                            className="mb-6 space-y-3 sm:mb-8 sm:space-y-4">
                    <StatsHeader stats={[
                        {label: t('stats.total'), value: favorites.length},
                        {label: t('stats.watched'), value: watchedCount, tone: 'text-green-400'},
                        {label: t('stats.average'), value: average === null ? '–' : new Intl.NumberFormat(i18n.language, {maximumFractionDigits: 1}).format(average), tone: 'text-lamp'},
                    ]}>
                        <div className="ticket-hole flex h-full items-center gap-2.5 rounded-2xl bg-accent px-6 py-4 text-accent-foreground [--r:12px] [--y:50%]">
                            <Heart className="h-5 w-5 shrink-0 fill-current" aria-hidden="true"/>
                            <div className="min-w-0">
                                <p className="text-lg font-bold">{t('stats.heading')}</p>
                                {topGenre && <p className="text-sm font-semibold">{t('stats.topGenre', {genre: t(`common:genres.${topGenre}`, {defaultValue: topGenre})})}</p>}
                            </div>
                        </div>
                    </StatsHeader>
                    {favorites.length > 0 && <MyTaste films={tasteKey}/>}
                    {favorites.length > 0 && <WrappedEntry mine/>}
                    <div ref={listTop} className="scroll-mt-list">
                        <SpaceTabs label={t('tabs.label')} active={activeTab}
                               onChange={(key) => { setActiveTab(key); setCurrentPage(1); }}
                               tabs={[
                                   {key: 'all', label: t('tabs.all'), icon: Film, count: favorites.length},
                                   {key: 'plan', label: t('tabs.plan'), icon: BookmarkCheck, count: planCount},
                                   {key: 'watched', label: t('tabs.watched'), icon: Eye, count: watchedCount},
                               ]}/>
                    </div>
                </motion.div>

                {filteredFavorites.length > 0 && (
                    <div key={activeTab} id="favorites-list" role="tabpanel"
                            className="film-grid items-start">
                            {paginatedFavorites.map((fav, index) => (
                                <div key={fav.id || fav.imdbId} className="group">
                                    <motion.div {...cardMotion(index)}
                                        className="ticket cursor-pointer"
                                        onClick={() => handleMovieSelect(fav)}>
                                        <div className="ticket-poster">
                                            <Poster src={fav.poster} imdbId={fav.imdbId} alt={fav.title} title={fav.title || t('movie:details.untitled')}
                                                    className="h-full w-full" imgClass="transition-transform duration-500 group-hover:scale-105"/>
                                            <button
                                                className="absolute right-3 top-3 flex h-8 w-8 items-center justify-center rounded-full bg-black/60 text-white opacity-0 transition-all hover:bg-destructive/80 group-hover:opacity-100 group-focus-within:opacity-100 [@media(hover:none)]:opacity-100"
                                                onClick={(e) => {
                                                    e.stopPropagation();
                                                    setRemoving(fav);
                                                }}
                                                aria-label={t('remove', {title: fav.title || t('movie:details.untitled')})}>
                                                <Trash2 className="h-4 w-4"/>
                                            </button>

                                            {fav.imdbRating && fav.imdbRating !== "N/A" && (
                                                <div
                                                    className="absolute bottom-2 left-2 flex items-center gap-1 rounded-md bg-background/80 px-2 py-0.5 text-xs font-semibold">
                                                    <Star className="h-3 w-3 fill-lamp text-lamp"/>
                                                    {fav.imdbRating}
                                                </div>
                                            )}
                                            {fav.awards && fav.awards !== "N/A" && (
                                                <div className="absolute bottom-2 right-2">
                                                    {/\b(win|wins|won)\b/i.test(fav.awards) ? (
                                                        <div title={fav.awards}
                                                             className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80">
                                                            <Award
                                                                className="h-4 w-4 text-lamp fill-lamp/20"/>
                                                        </div>
                                                    ) : /\b(nomination|nominated|nominations)\b/i.test(fav.awards) ? (
                                                        <div title={fav.awards}
                                                             className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80">
                                                            <Award
                                                                className="h-4 w-4 text-muted-foreground fill-muted-foreground/20"/>
                                                        </div>
                                                    ) : null}
                                                </div>
                                            )}
                                        </div>

                                        <div className="ticket-stub">
                                            <h2 className="line-clamp-2 text-sm font-semibold text-foreground"><button type="button" className="text-left">{fav.title || t('movie:details.untitled')}</button></h2>
                                            {(fav.year || fav.type === 'series') && <p className="text-xs text-muted-foreground">{[fav.year, fav.type === 'series' ? t('movie:details.type.series') : null].filter(Boolean).join(' · ')}</p>}

                                            <button
                                                className={`flex w-full items-center justify-center gap-1.5 rounded-lg border py-2 text-xs font-semibold transition-all ${fav.watchStatus === 'WATCHED'
                                                    ? 'border-green-500/30 bg-green-600/20 text-green-400 hover:bg-green-600/30'
                                                    : 'border-primary/30 bg-primary/20 text-primary hover:bg-primary/30'
                                                }`}
                                                onClick={(e) => {
                                                    e.stopPropagation();
                                                    toggleWatchStatus(fav);
                                                }}
                                                title={fav.watchStatus === 'WATCHED' ? t('watch.backHint') : t('watch.markHint')}
                                            >
                                                {fav.watchStatus === 'WATCHED' ? <><Eye className="h-3.5 w-3.5"/> ✓ {t('watch.watched')}</> : <><Eye className="h-3.5 w-3.5"/> {t('watch.mark')}</>}
                                            </button>

                                            {fav.watchStatus === 'WATCHED' && (
                                                <div onClick={(e) => e.stopPropagation()} className="pt-1">
                                                    <p className="mb-1 text-xs text-muted-foreground">{t('common:rating.label')}</p>
                                                    <StarRating rating={fav.userRating}
                                                                onChange={(r) => handleRating(fav, r)} disabled={false}
                                                                size="sm"/>
                                                </div>
                                            )}
                                        </div>
                                    </motion.div>
                                </div>
                            ))}
                        </div>
                )}

                {filteredFavorites.length > 0 &&
                    <Pagination currentPage={page} totalPages={totalPages} onPageChange={setCurrentPage} topRef={listTop}/>}

                {filteredFavorites.length === 0 && (
                    <motion.div initial={{opacity: 0}} animate={{opacity: 1}} className="py-16 text-center">
                        <HangingTicket icon={Heart}/>
                        <h2 className="mb-2 text-xl font-semibold text-foreground">
                            {activeTab === 'all' ? t('empty.all') : activeTab === 'watched' ? t('empty.watched') : t('empty.plan')}
                        </h2>
                        {activeTab === 'all' && (
                            <Link to={createPageUrl("Search")}>
                                <button
                                    className="mt-4 inline-flex items-center justify-center whitespace-nowrap rounded-xl bg-primary shadow-ticket px-4 py-2 text-sm font-medium text-primary-foreground ring-offset-background transition-colors hover:opacity-90 disabled:pointer-events-none disabled:opacity-50">{t('discover')}
                                </button>
                            </Link>
                        )}
                    </motion.div>
                )}
            </div>
            <MovieDetails movie={selectedMovie} isOpen={isDetailsOpen} onClose={() => setIsDetailsOpen(false)}
                          onNext={handleNext} onPrevious={handlePrevious}/>
            <ConfirmDialog open={Boolean(removing)} onClose={() => setRemoving(null)} title={t('confirm.title')}
                           body={t('confirm.body', {title: lastRemoving.current?.title || t('movie:details.untitled')})}
                           action={t('common:actions.remove')} onConfirm={() => removeFavorite(removing.imdbId)}/>
        </div>
    );
}
