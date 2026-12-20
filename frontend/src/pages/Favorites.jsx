import React, {useEffect, useState} from "react";
import {AnimatePresence, motion} from "framer-motion";
import {Award, BookmarkCheck, Eye, Film, Heart, Loader2, Star, Trash2, Upload} from "lucide-react";
import {Trans, useTranslation} from "react-i18next";
import {UserFavorite} from "@/entities/UserFavorite";
import {User} from "@/entities/User";
import MovieDetails from "../components/movie/MovieDetails";
import {Link} from 'react-router-dom';
import {createPageUrl} from '@/utils';
import {useAuth} from '@/lib/AuthContext';
import Pagination from "../components/ui/Pagination";
import ServerUnreachable from "../components/ui/ServerUnreachable";
import {isServerUnreachable} from '@/lib/publicRoutes';

const ITEMS_PER_PAGE = 20;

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
                                className={`${starSize} transition-colors ${(isHalfFilled || isFullFilled) ? 'fill-yellow-400 text-yellow-400' : 'text-muted-foreground/30'}`}/>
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
                                className={`${starSize} transition-colors ${isFullFilled ? 'fill-yellow-400 text-yellow-400' : 'text-muted-foreground/30'}`}/>
                        </button>
                        <Star
                            className={`${starSize} ${isFullFilled ? 'fill-yellow-400 text-yellow-400' : 'text-muted-foreground/30'}`}/>
                    </div>
                );
            })}
            {(rating || 0) > 0 && <span className="text-xs text-yellow-400 ml-1 font-semibold">{rating}</span>}
        </div>
    );
}

export default function Favorites() {
    const {t} = useTranslation('favorites');
    const {user: authUser, isLoading: isLoadingAuth} = useAuth();
    const [favorites, setFavorites] = useState([]);
    const [selectedMovie, setSelectedMovie] = useState(null);
    const [isDetailsOpen, setIsDetailsOpen] = useState(false);
    const [isLoading, setIsLoading] = useState(true);
    const [user, setUser] = useState(null);
    const [currentPage, setCurrentPage] = useState(1);
    const [activeTab, setActiveTab] = useState('all');
    const [loadFailed, setLoadFailed] = useState(false);

    useEffect(() => {
        loadFavorites();
    }, [authUser]);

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

    const removeFavorite = async (imdbId) => {
        try {
            await UserFavorite.remove(imdbId);
            setFavorites(prev => prev.filter(fav => fav.imdbId !== imdbId));
        } catch (error) {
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
        }
    };

    const handleRating = async (fav, rating) => {
        setFavorites(prev => prev.map(f =>
            f.imdbId === fav.imdbId ? {...f, userRating: rating, watchStatus: 'WATCHED'} : f
        ));
        try {
            await UserFavorite.updateStatus(fav.imdbId, {userRating: rating, watchStatus: 'WATCHED'});
        } catch (error) {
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
                    <Heart className="mx-auto mb-4 h-16 w-16 text-accent"/>
                    <h1 className="mb-4 text-2xl font-bold text-foreground">{t("loginPrompt")}</h1>
                    <a href="/login"
                       className="inline-block rounded-xl bg-gradient-to-r from-primary to-accent px-6 py-3 font-semibold text-primary-foreground">{t("common:actions.logIn")}</a>
                </div>
            </div>
        );
    }

    const filteredFavorites = activeTab === 'all' ? favorites
        : activeTab === 'watched' ? favorites.filter(f => f.watchStatus === 'WATCHED')
            : favorites.filter(f => f.watchStatus !== 'WATCHED');

    const watchedCount = favorites.filter(f => f.watchStatus === 'WATCHED').length;
    const planCount = favorites.filter(f => f.watchStatus !== 'WATCHED').length;
    const totalPages = Math.ceil(filteredFavorites.length / ITEMS_PER_PAGE);
    const paginatedFavorites = filteredFavorites.slice((currentPage - 1) * ITEMS_PER_PAGE, currentPage * ITEMS_PER_PAGE);

    const activeId = selectedMovie ? (selectedMovie.imdbId || selectedMovie.imdb_id || selectedMovie.imdbID || selectedMovie.id) : null;
    const currentIdx = activeId ? paginatedFavorites.findIndex(m => (m.imdbId || m.imdb_id || m.imdbID || m.id) === activeId) : -1;
    const handleNext = currentIdx >= 0 && currentIdx < paginatedFavorites.length - 1 ? () => handleMovieSelect(paginatedFavorites[currentIdx + 1]) : undefined;
    const handlePrevious = currentIdx > 0 ? () => handleMovieSelect(paginatedFavorites[currentIdx - 1]) : undefined;

    return (
        <div className="min-h-screen bg-background pb-8">
            <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
                <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} className="mb-10 text-center">
                    <h1 className="mb-3 text-4xl font-extrabold tracking-tight sm:text-5xl">
                        <Trans t={t} i18nKey="title" components={{em: <span className="gradient-text"/>}}/>
                    </h1>
                    <p className="text-muted-foreground mt-2">{t("subtitle")}</p>
                    <Link to={createPageUrl("Import")}
                          className="mt-3 inline-flex cursor-pointer items-center gap-2 text-sm font-medium text-primary underline-offset-4 hover:underline">
                        <Upload className="h-4 w-4" aria-hidden="true"/>{t("importLink")}
                    </Link>
                </motion.div>

                <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} transition={{delay: 0.1}}
                            className="mb-8">
                    <div className="rounded-2xl border border-border bg-card p-4">
                        <div className="mb-4 flex items-center justify-center gap-8">
                            <div className="text-center"><p
                                className="text-3xl font-bold text-foreground">{favorites.length}</p><p
                                className="text-xs text-muted-foreground mt-1">{t("stats.total")}</p></div>
                            <div className="h-8 w-px bg-border"/>
                            <div className="text-center"><p
                                className="text-3xl font-bold text-green-400">{watchedCount}</p><p
                                className="text-xs text-muted-foreground mt-1">{t("stats.watched")}</p></div>
                            <div className="h-8 w-px bg-border"/>
                            <div className="text-center"><p className="text-3xl font-bold text-primary">{planCount}</p>
                                <p className="text-xs text-muted-foreground mt-1">{t("stats.watchlist")}</p></div>
                        </div>
                        <div className="flex gap-1 rounded-xl border border-border bg-card/50 p-1.5">
                            {[
                                {key: 'all', label: t('tabs.all'), icon: Film, count: favorites.length},
                                {key: 'plan', label: t('tabs.plan'), icon: BookmarkCheck, count: planCount},
                                {key: 'watched', label: t('tabs.watched'), icon: Eye, count: watchedCount}
                            ].map(tab => (
                                <button key={tab.key} onClick={() => {
                                    setActiveTab(tab.key);
                                    setCurrentPage(1);
                                }}
                                        className={`flex flex-1 items-center justify-center gap-2 rounded-lg py-2.5 text-sm font-medium transition-all ${activeTab === tab.key
                                            ? 'bg-gradient-to-r from-primary/80 to-accent/80 text-primary-foreground shadow-lg'
                                            : 'text-muted-foreground hover:text-foreground'
                                        }`}
                                >
                                    <tab.icon className="h-4 w-4"/>
                                    {tab.label}
                                    <span className="text-xs ml-1">({tab.count})</span>
                                </button>
                            ))}
                        </div>
                    </div>
                </motion.div>

                {filteredFavorites.length > 0 && (
                    <AnimatePresence mode="popLayout" initial={false}>
                        <motion.div
                            className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:gap-6">
                            {paginatedFavorites.map((fav, index) => (
                                <motion.div key={fav.id || fav.imdbId} layout initial={{opacity: 0, scale: 0.9}}
                                            animate={{opacity: 1, scale: 1}} transition={{delay: index * 0.03}}
                                            className="group relative">
                                    <div
                                        className="cursor-pointer overflow-hidden rounded-xl border border-border bg-card transition-all hover:border-primary/30"
                                        onClick={() => handleMovieSelect(fav)}>
                                        <div className="relative aspect-[2/3] overflow-hidden">
                                            {fav.poster && fav.poster !== 'N/A' && fav.poster !== '' ? (
                                                <img src={fav.poster} alt={fav.title} loading="lazy"
                                                     className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105"/>
                                            ) : (
                                                <div
                                                    className="flex h-full w-full items-center justify-center bg-secondary">
                                                    <Film className="h-16 w-16 text-muted-foreground"/></div>
                                            )}
                                            <button
                                                className="absolute right-3 top-3 flex h-8 w-8 items-center justify-center rounded-full bg-black/60 text-white opacity-0 backdrop-blur-sm transition-all hover:bg-destructive/80 group-hover:opacity-100 group-focus-within:opacity-100"
                                                onClick={(e) => {
                                                    e.stopPropagation();
                                                    removeFavorite(fav.imdbId);
                                                }}
                                                aria-label={t('remove', {title: fav.title || t('movie:details.untitled')})}>
                                                <Trash2 className="h-4 w-4"/>
                                            </button>

                                            {fav.imdbRating && fav.imdbRating !== "N/A" && (
                                                <div
                                                    className="absolute bottom-2 left-2 flex items-center gap-1 rounded-md bg-background/80 px-2 py-0.5 text-xs font-semibold backdrop-blur-sm">
                                                    <Star className="h-3 w-3 fill-yellow-400 text-yellow-400"/>
                                                    {fav.imdbRating}
                                                </div>
                                            )}
                                            {fav.awards && fav.awards !== "N/A" && (
                                                <div className="absolute bottom-2 right-2">
                                                    {/\b(win|wins|won)\b/i.test(fav.awards) ? (
                                                        <div title={fav.awards}
                                                             className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80 backdrop-blur-sm">
                                                            <Award
                                                                className="h-4 w-4 text-yellow-500 fill-yellow-500/20"/>
                                                        </div>
                                                    ) : /\b(nomination|nominated|nominations)\b/i.test(fav.awards) ? (
                                                        <div title={fav.awards}
                                                             className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80 backdrop-blur-sm">
                                                            <Award
                                                                className="h-4 w-4 text-slate-300 fill-slate-300/20"/>
                                                        </div>
                                                    ) : null}
                                                </div>
                                            )}
                                        </div>

                                        <div className="space-y-2 p-3 relative">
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
                                                    <p className="mb-1 text-[10px] text-muted-foreground">{t('common:rating.label')}</p>
                                                    <StarRating rating={fav.userRating}
                                                                onChange={(r) => handleRating(fav, r)} disabled={false}
                                                                size="sm"/>
                                                </div>
                                            )}
                                        </div>
                                    </div>
                                </motion.div>
                            ))}
                        </motion.div>
                    </AnimatePresence>
                )}

                {filteredFavorites.length > 0 &&
                    <Pagination currentPage={currentPage} totalPages={totalPages} onPageChange={setCurrentPage}/>}

                {filteredFavorites.length === 0 && (
                    <motion.div initial={{opacity: 0}} animate={{opacity: 1}} className="py-16 text-center">
                        <div className="mb-4 text-5xl">💔</div>
                        <h2 className="mb-2 text-xl font-semibold text-foreground">
                            {activeTab === 'all' ? t('empty.all') : activeTab === 'watched' ? t('empty.watched') : t('empty.plan')}
                        </h2>
                        {activeTab === 'all' && (
                            <Link to={createPageUrl("Search")}>
                                <button
                                    className="mt-4 inline-flex items-center justify-center whitespace-nowrap rounded-xl bg-gradient-to-r from-primary to-accent px-4 py-2 text-sm font-medium text-primary-foreground ring-offset-background transition-colors hover:opacity-90 disabled:pointer-events-none disabled:opacity-50">{t('discover')}
                                </button>
                            </Link>
                        )}
                    </motion.div>
                )}
            </div>
            <MovieDetails movie={selectedMovie} isOpen={isDetailsOpen} onClose={() => setIsDetailsOpen(false)}
                          onNext={handleNext} onPrevious={handlePrevious}/>
        </div>
    );
}
