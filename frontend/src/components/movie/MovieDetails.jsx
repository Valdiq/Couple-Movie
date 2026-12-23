import React, {useState, useEffect, useRef} from "react";
import {createPortal} from "react-dom";
import {motion, AnimatePresence} from "framer-motion";
import {
    X,
    Star,
    Heart,
    Users,
    Award,
    Tv,
    Sparkles,
    Loader2,
    PlusCircle,
    ChevronLeft,
    ChevronRight
} from "lucide-react";
import {Badge} from "@/components/ui/badge";
import {Button} from "@/components/ui/button";
import {UserFavorite} from "@/entities/UserFavorite";
import {useAuth} from "@/lib/AuthContext";
import {Movie} from "@/entities/Movie";
import {coupleMovieService} from "@/services/coupleMovieService";
import {watchGroupService} from "@/services/watchGroupService";
import {useToast} from "@/components/ui/use-toast";
import {isPlanLimit} from '@/lib/planPrompt';
import {useModalA11y} from "@/lib/useModalA11y";
import {useScrollLock} from "@/lib/useScrollLock";
import {useTranslation} from "react-i18next";
import {genreNames, runtimeText} from "@/lib/filmText";
import {TranslationCredit} from "@/components/movie/TmdbCredit";
import WhereToWatch from "@/components/watch/WhereToWatch";
import FilmBackdrop from "@/components/movie/FilmBackdrop";
import Poster from '@/components/ui/Poster';

// F-10: TMDB's series statuses; anything new shows as TMDB wrote it.
const SERIES_STATUS = {
    "Returning Series": "returning",
    "Ended": "ended",
    "Canceled": "canceled",
    "In Production": "inProduction",
    "Planned": "planned",
    "Pilot": "pilot",
};

export function seriesStatusText(status, t) {
    const key = SERIES_STATUS[status];
    return key ? t(`series.status.${key}`) : status;
}

// Bare chevrons on the sides of the preview: a soft glow behind the icon, no circle or border. Phones and tablets: on
// the edge of the screen; wide screens: beside the dialog. The tap area is taller than the glow.
const navArrow = "group/arrow fixed top-1/2 z-[61] flex h-24 w-11 -translate-y-1/2 cursor-pointer touch-manipulation items-center justify-center text-white/90 transition-colors duration-150 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring rounded-lg xl:h-32 xl:w-16";
const navGlow = "pointer-events-none absolute inset-y-2 -inset-x-2 bg-[radial-gradient(closest-side,hsl(271_80%_65%/0.4),hsl(271_80%_55%/0.16)_55%,transparent)] transition-opacity duration-150 opacity-80 group-hover/arrow:opacity-100 group-active/arrow:opacity-100";
const navIcon = "relative h-9 w-9 drop-shadow-[0_1px_4px_rgba(0,0,0,0.8)] transition-transform duration-150 ease-out group-active/arrow:scale-90 xl:h-12 xl:w-12";

export default function MovieDetails({movie, isOpen, onClose, onNext, onPrevious}) {
    const dialogRef = useModalA11y(isOpen, onClose);
    // R-03: a real modal, the page behind does not scroll while the preview is open.
    useScrollLock(Boolean(isOpen && movie));
    const {t} = useTranslation("movie");
    // The previous/next buttons sit outside the focus-trapped dialog, so the arrow keys do the same.
    useEffect(() => {
        if (!isOpen) return undefined;
        const onKey = (e) => {
            if (/^(INPUT|TEXTAREA|SELECT)$/.test(e.target?.tagName || '')) return;
            if (e.key === 'ArrowLeft' && onPrevious) onPrevious();
            if (e.key === 'ArrowRight' && onNext) onNext();
        };
        document.addEventListener('keydown', onKey);
        return () => document.removeEventListener('keydown', onKey);
    }, [isOpen, onNext, onPrevious]);
    const [isFavorite, setIsFavorite] = useState(false);
    const [isLoading, setIsLoading] = useState(false);
    const {user, userFavorites, addFavoriteId, removeFavoriteId, myCoupleMovieIds, addCoupleMovieId, userGroup, refreshGroup} = useAuth();
    const {toast} = useToast();
    const [fullMovie, setFullMovie] = useState(null);
    const [isLoadingDetails, setIsLoadingDetails] = useState(false);
    const [coupleMessage, setCoupleMessage] = useState(null);
    const [isInCoupleList, setIsInCoupleList] = useState(false);
    const coupleActionTakenRef = useRef(false);

    const groupMovie = userGroup?.movies?.find(m => m.imdbId === (movie?.id || movie?.imdbID || movie?.imdb_id || ''));
    const isInGroupList = !!groupMovie;
    const addedByMember = groupMovie ? userGroup?.members?.find(memb => memb.userId === groupMovie.addedByUserId) : null;
    const addedByUsername = addedByMember ? (addedByMember.username || 'a member') : 'a member';

    const displayMovie = fullMovie || movie;
    const movieImdbId = movie?.id || movie?.imdbID || movie?.imdb_id || '';

    useEffect(() => {
        if (!movie || !isOpen) {
            setFullMovie(null);
            return;
        }

        coupleActionTakenRef.current = false;

        setIsFavorite(movie.is_favorite === true);
        setIsInCoupleList(movie.in_couple_list === true);
        setCoupleMessage(null);

        const imdbId = movie?.id || movie?.imdbID || movie?.imdb_id || '';
        let cancelled = false;

        setFullMovie(null);

        if (user && imdbId) {
            setIsFavorite(userFavorites.includes(imdbId));
            if (!coupleActionTakenRef.current) {
                const inCoupleStr = myCoupleMovieIds.includes(imdbId);
                setIsInCoupleList(inCoupleStr);
                if (movie) movie.in_couple_list = inCoupleStr;
            }
        } else {
            setIsFavorite(false);
            setIsInCoupleList(false);
        }

        const fetchDetails = async () => {
            if (imdbId) {
                setIsLoadingDetails(true);
                try {
                    const fullDetails = await Movie.getDetails(imdbId);
                    if (!cancelled && fullDetails) setFullMovie(fullDetails);
                } catch (e) {
                }
                if (!cancelled) setIsLoadingDetails(false);
            }
        };

        fetchDetails();

        return () => {
            cancelled = true;
        };
    }, [movie, isOpen]);

    const handleFavorite = async () => {
        if (!user) {
            window.location.href = '/login';
            return;
        }
        if (!movieImdbId) return;

        const previousState = isFavorite;
        setIsFavorite(!isFavorite);

        try {
            if (previousState) {
                await UserFavorite.remove(movieImdbId);
                removeFavoriteId(movieImdbId);
            } else {
                await UserFavorite.add({
                    imdb_id: movieImdbId,
                    title: displayMovie.title || '',
                    poster: displayMovie.poster || '',
                    year: displayMovie.year || '',
                    genre: displayMovie.genre || ''
                });
                addFavoriteId(movieImdbId);
            }
            if (movie) {
                movie.is_favorite = !previousState;
            }
        } catch (error) {
            setIsFavorite(previousState);
            if (isPlanLimit(error.response?.data)) return; // PlanPrompt shows the offer
            const msg = error.response?.data?.message || error.response?.data?.error || t("details.errors.favorites");
            toast({
                title: t("details.errors.favoritesTitle"),
                description: msg,
                variant: "destructive"
            });
        }
    };

    const handleAddToCouple = async () => {
        if (!user) return;

        coupleActionTakenRef.current = true;
        setIsInCoupleList(true);
        setCoupleMessage(null);

        try {
            await coupleMovieService.add({
                imdb_id: movieImdbId
            });
            addCoupleMovieId(movieImdbId);
            setCoupleMessage({type: 'success', text: t('details.coupleAdded')});

            if (movie) {
                movie.in_couple_list = true;
            }
        } catch (error) {
            coupleActionTakenRef.current = false;
            setIsInCoupleList(false);
            
            let msg = error.response?.data?.message || error.response?.data?.error;
            if (!msg) {
                if (error.response?.status === 400) {
                    msg = t('details.errors.noCouple');
                } else {
                    msg = t('details.errors.couple');
                }
            }
            
            setCoupleMessage({type: 'error', text: msg});
            if (isPlanLimit(error.response?.data)) return;
            toast({
                title: t("details.errors.watchlistTitle"),
                description: msg,
                variant: "destructive"
            });
        }
    };

    const handleAddToGroup = async () => {
        if (!user) {
            window.location.href = '/login';
            return;
        }
        if (!movieImdbId || !userGroup) return;

        setIsLoading(true);
        try {
            await watchGroupService.addMovie(userGroup.groupKey, movieImdbId);
            await refreshGroup();
            toast({
                title: t("details.groupAddedTitle"),
                description: t("details.groupAddedBody", {title: displayMovie.title}),
            });
        } catch (error) {
            console.error("Failed to add to group watchlist", error);
            const errMsg = error.response?.data?.message || error.response?.data?.error || error.message || t("details.errors.group");
            toast({
                variant: "destructive",
                title: t("common:errors.title"),
                description: errMsg,
            });
        } finally {
            setIsLoading(false);
        }
    };

    if (!movie) return null;

    // Round 4 A: one gradient primary button, the next useful step; the rest are outline buttons.
    const primaryAction = user && !isInCoupleList ? 'couple' : (!isFavorite ? 'favorite' : null);

    const formatGenres = (genreString) => {
        if (!genreString) return [];
        return genreString.split(',').map(g => g.trim());
    };

    const formatCast = (castString) => {
        if (!castString) return [];
        return castString.split(',').map(c => c.trim());
    };

    // On the body, so no card or section of the page it was opened from can cover it.
    return createPortal(
        <AnimatePresence>
            {isOpen && (
                <motion.div
                    initial={{opacity: 0}}
                    animate={{opacity: 1}}
                    exit={{opacity: 0}}
                    className={`fixed inset-0 z-[60] flex items-center justify-center overflow-y-auto overscroll-contain bg-black/80 backdrop-blur-md px-4 pt-[calc(1rem+env(safe-area-inset-top))] pb-[calc(1rem+env(safe-area-inset-bottom))]`}
                    onClick={onClose}
                >
                    {onPrevious && (
                        <button
                            type="button"
                            onClick={(e) => {
                                e.stopPropagation();
                                onPrevious();
                            }}
                            className={`${navArrow} left-0 xl:left-[max(0.5rem,calc(50%-37.5rem))]`}
                            aria-label={t("details.previous")}
                        >
                            <span className={navGlow} aria-hidden="true"/>
                            <ChevronLeft className={navIcon} strokeWidth={2.5} aria-hidden="true"/>
                        </button>
                    )}

                    {onNext && (
                        <button
                            type="button"
                            onClick={(e) => {
                                e.stopPropagation();
                                onNext();
                            }}
                            className={`${navArrow} right-0 xl:right-[max(0.5rem,calc(50%-37.5rem))]`}
                            aria-label={t("details.next")}
                        >
                            <span className={navGlow} aria-hidden="true"/>
                            <ChevronRight className={navIcon} strokeWidth={2.5} aria-hidden="true"/>
                        </button>
                    )}

                    <motion.div
                        ref={dialogRef}
                        role="dialog"
                        aria-modal="true"
                        aria-labelledby="movie-details-title"
                        tabIndex={-1}
                        initial={{opacity: 0, scale: 0.9, y: 20}}
                        animate={{opacity: 1, scale: 1, y: 0}}
                        exit={{opacity: 0, scale: 0.9, y: 20}}
                        className="bg-background text-foreground rounded-3xl border border-white/10 shadow-glass max-w-5xl w-full max-h-full overflow-y-auto overscroll-contain"
                        onClick={(e) => e.stopPropagation()}
                    >
                        {/* Round 4 example A: the film's own image, blurred and darkened, fills the header panel. */}
                        <div className="relative overflow-hidden rounded-t-3xl">
                            <FilmBackdrop film={displayMovie} vivid/>

                            <button
                                className="absolute top-4 right-4 w-10 h-10 flex items-center justify-center glass hover:bg-white/10 text-secondary-foreground hover:text-foreground rounded-full z-10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                                onClick={onClose}
                                aria-label={t("common:actions.close")}
                            >
                                <X className="w-5 h-5" aria-hidden="true"/>
                            </button>

                            <div className="relative grid gap-8 px-5 pb-6 pt-36 sm:px-8 sm:pt-44 lg:min-h-[28rem] lg:grid-cols-[14rem_minmax(0,1fr)] lg:items-end lg:pb-8 lg:pt-24">
                                <div className="hidden lg:block">
                                    <Poster src={displayMovie.poster} imdbId={movieImdbId} alt={displayMovie.title} title={displayMovie.title || t("details.untitled")}
                                            className="aspect-[2/3] w-full rounded-xl shadow-[0_12px_40px_rgba(0,0,0,0.6)] ring-1 ring-white/10"/>
                                </div>

                                <div className="min-w-0 space-y-4">
                                    <div>
                                        {movie.is_match && (
                                            <span className="mb-3 inline-flex items-center gap-1.5 rounded-full bg-neon px-3 py-1 text-xs font-bold text-primary-foreground shadow-neon">
                                                <Heart className="h-3.5 w-3.5 fill-current" aria-hidden="true"/>
                                                {t("match")}
                                            </span>
                                        )}
                                        <h2 id="movie-details-title" className="text-3xl md:text-5xl font-extrabold tracking-tight text-foreground pr-12 [text-shadow:0_2px_16px_rgba(0,0,0,0.45)]">
                                            {displayMovie.title}
                                        </h2>
                                        {displayMovie.original_title && (
                                            <p className="mt-1 text-sm text-secondary-foreground">
                                                {t("details.englishTitle")}: <span lang="en">{displayMovie.original_title}</span>
                                            </p>
                                        )}
                                        {displayMovie.tagline && (
                                            <p className="mt-2 text-base italic text-secondary-foreground">{displayMovie.tagline}</p>
                                        )}

                                        <p className="mt-3 flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-secondary-foreground md:text-base">
                                            {[
                                                displayMovie.year && displayMovie.year !== 'N/A' && displayMovie.year,
                                                runtimeText(t, displayMovie.runtime),
                                                displayMovie.type === 'series' && t('details.type.series', {defaultValue: 'series'}),
                                                genreNames(t, displayMovie.genre).slice(0, 2).join(', ') || (displayMovie.type && displayMovie.type !== 'series' && t(`details.type.${displayMovie.type}`, {defaultValue: displayMovie.type})),
                                            ].filter(Boolean).map((part, i) => (
                                                <span key={i} className="whitespace-nowrap">
                                                    {i > 0 && <span aria-hidden="true" className="mr-2">·</span>}
                                                    {part}
                                                </span>
                                            ))}
                                            {displayMovie.imdb_rating && displayMovie.imdb_rating !== 'N/A' && displayMovie.imdb_rating > 0 && (
                                                <>
                                                    <span className="inline-flex items-center gap-1 whitespace-nowrap">
                                                        <span aria-hidden="true" className="mr-1">·</span>
                                                        <Star className="w-4 h-4 fill-yellow-400 text-yellow-400" aria-hidden="true"/>
                                                        <span className="font-semibold text-foreground">{displayMovie.imdb_rating}</span>
                                                        {displayMovie.imdb_votes && displayMovie.imdb_votes !== 'N/A' && (
                                                            <span className="text-xs">({displayMovie.imdb_votes})</span>
                                                        )}
                                                    </span>
                                                </>
                                            )}
                                            {isLoadingDetails && (
                                                <Loader2 className="w-4 h-4 animate-spin text-primary" aria-hidden="true"/>
                                            )}
                                        </p>

                                        {displayMovie.awards && displayMovie.awards !== 'N/A' && (
                                            <p className="mt-2 flex items-center gap-2 text-sm text-secondary-foreground">
                                                <Award className={`w-4 h-4 shrink-0 ${/\b(win|wins|won)\b/i.test(displayMovie.awards) ? 'text-yellow-400' : 'text-secondary-foreground'}`} aria-hidden="true"/>
                                                {displayMovie.awards}
                                            </p>
                                        )}
                                    </div>

                                    {displayMovie.plot && displayMovie.plot !== 'N/A' && (
                                        <div className="max-w-3xl rounded-2xl border border-white/15 bg-white/[0.07] px-4 py-3 backdrop-blur-md">
                                            <p className="text-sm leading-relaxed text-foreground/90 md:text-base">{displayMovie.plot}</p>
                                            <TranslationCredit source={displayMovie.translation_source}/>
                                        </div>
                                    )}

                                    <div className="flex flex-col gap-3 sm:flex-row sm:flex-wrap">
                                        {user && (
                                            <Button
                                                size="lg"
                                                variant={primaryAction === 'couple' ? "default" : "outline"}
                                                onClick={handleAddToCouple}
                                                disabled={isInCoupleList}
                                                className="w-full sm:w-auto"
                                            >
                                                {isInCoupleList ? <Users aria-hidden="true"/> : <PlusCircle aria-hidden="true"/>}
                                                {isInCoupleList ? t('details.inCouple') : t('details.addCouple')}
                                            </Button>
                                        )}
                                        <Button
                                            size="lg"
                                            variant={primaryAction === 'favorite' ? "default" : "outline"}
                                            onClick={handleFavorite}
                                            disabled={isLoading}
                                            className="w-full sm:w-auto"
                                        >
                                            <Heart aria-hidden="true" className={isFavorite ? 'fill-current' : ''}/>
                                            {isFavorite ? t('details.inFavorites') : t('details.addFavorites')}
                                        </Button>
                                        {userGroup && (
                                            <Button
                                                size="lg"
                                                variant="outline"
                                                onClick={handleAddToGroup}
                                                disabled={isInGroupList}
                                                className="w-full sm:w-auto"
                                            >
                                                {isInGroupList ? <Tv aria-hidden="true"/> : <PlusCircle aria-hidden="true"/>}
                                                {isInGroupList ? t('details.addedBy', {name: addedByUsername}) : t('details.addGroup')}
                                            </Button>
                                        )}
                                    </div>

                                    {coupleMessage && (
                                        <div
                                            role="status"
                                            className={`p-3 rounded-xl text-center text-sm border ${coupleMessage.type === 'success'
                                                ? 'bg-green-900/40 border-green-500/30 text-green-300'
                                                : 'bg-red-900/40 border-red-500/30 text-red-300'
                                            }`}>
                                            {coupleMessage.text}
                                        </div>
                                    )}
                                </div>
                            </div>
                        </div>

                        <div className="relative px-5 sm:px-8 pb-8 space-y-8 mt-6">

                            <WhereToWatch imdbId={movieImdbId} title={displayMovie.title || displayMovie.original_title}/>

                            {displayMovie.ai_emotions && displayMovie.ai_emotions.length > 0 && (
                                <div>
                                    <h3 className="text-foreground font-semibold mb-3 flex items-center gap-2">
                                        <Sparkles className="w-5 h-5 text-primary"/>
                                        {t("details.aiEmotions")}
                                    </h3>
                                    <div className="flex flex-wrap gap-2">
                                        {displayMovie.ai_emotions.map(emotion => (
                                            <Badge key={emotion} variant="secondary"
                                                   className="text-muted-foreground capitalize">
                                                {t(`common:moods.${String(emotion).toLowerCase()}`, {defaultValue: emotion})}
                                            </Badge>
                                        ))}
                                    </div>
                                </div>
                            )}

                            {displayMovie.genre && displayMovie.genre !== 'N/A' && (
                                <div>
                                    <h3 className="text-foreground font-semibold mb-3">{t("details.genres")}</h3>
                                    <div className="flex flex-wrap gap-2">
                                        {formatGenres(displayMovie.genre).map(genre => (
                                            <Badge key={genre} variant="secondary" className="text-muted-foreground">
                                                {t(`common:genres.${genre}`, {defaultValue: genre})}
                                            </Badge>
                                        ))}
                                    </div>
                                </div>
                            )}

                            {displayMovie.actors && displayMovie.actors !== 'N/A' && (
                                <div>
                                    <h3 className="text-foreground font-semibold mb-3 flex items-center gap-2">
                                        <Users className="w-4 h-4"/>
                                        {t("details.cast")}
                                    </h3>
                                    <div className="flex flex-wrap gap-2">
                                        {formatCast(displayMovie.actors).slice(0, 10).map(actor => (
                                            <Badge key={actor} variant="outline"
                                                   className="bg-primary/10 text-primary border-primary/30">
                                                {actor}
                                            </Badge>
                                        ))}
                                    </div>
                                </div>
                            )}

                            {displayMovie.type === 'series' && (displayMovie.seasons != null || displayMovie.series_status || displayMovie.networks) && (
                                <div className="pt-4 border-t border-border">
                                    <h3 className="text-foreground font-semibold mb-3 flex items-center gap-2">
                                        <Tv className="w-4 h-4" aria-hidden="true"/>
                                        {t("series.title")}
                                    </h3>
                                    <dl className="grid grid-cols-2 md:grid-cols-3 gap-x-8 gap-y-3 text-sm">
                                        {displayMovie.seasons != null && (
                                            <div>
                                                <dt className="text-muted-foreground font-semibold mb-1">{t("series.seasonsLabel")}</dt>
                                                <dd className="text-foreground">
                                                    {t("series.seasons", {count: displayMovie.seasons})}
                                                    {displayMovie.episodes != null && ` · ${t("series.episodes", {count: displayMovie.episodes})}`}
                                                </dd>
                                            </div>
                                        )}
                                        {displayMovie.series_status && (
                                            <div>
                                                <dt className="text-muted-foreground font-semibold mb-1">{t("series.statusLabel")}</dt>
                                                <dd className="text-foreground">{seriesStatusText(displayMovie.series_status, t)}</dd>
                                            </div>
                                        )}
                                        {displayMovie.networks && (
                                            <div>
                                                <dt className="text-muted-foreground font-semibold mb-1">{t("series.networksLabel")}</dt>
                                                <dd className="text-foreground">{displayMovie.networks}</dd>
                                            </div>
                                        )}
                                    </dl>
                                </div>
                            )}

                            <div className="grid md:grid-cols-2 gap-x-8 gap-y-4 pt-4 border-t border-border">
                                {displayMovie.director && displayMovie.director !== 'N/A' && (
                                    <div className="text-sm">
                                        <h3 className="text-muted-foreground font-semibold mb-1">{t("details.director")}</h3>
                                        <p className="text-foreground">{displayMovie.director}</p>
                                    </div>
                                )}
                                {displayMovie.writer && displayMovie.writer !== 'N/A' && (
                                    <div className="text-sm">
                                        <h3 className="text-muted-foreground font-semibold mb-1">{t("details.writers")}</h3>
                                        <p className="text-foreground">{displayMovie.writer}</p>
                                    </div>
                                )}
                                {displayMovie.language && displayMovie.language !== 'N/A' && (
                                    <div className="text-sm">
                                        <h3 className="text-muted-foreground font-semibold mb-1">{t("details.languages")}</h3>
                                        <p className="text-foreground">{displayMovie.language}</p>
                                    </div>
                                )}
                                {displayMovie.country && displayMovie.country !== 'N/A' && (
                                    <div className="text-sm">
                                        <h3 className="text-muted-foreground font-semibold mb-1">{t("details.country")}</h3>
                                        <p className="text-foreground">{displayMovie.country}</p>
                                    </div>
                                )}
                            </div>

                            {displayMovie.awards && displayMovie.awards !== 'N/A' && (
                                <div className="pt-4 border-t border-border">
                                    <h3 className="text-foreground font-semibold mb-2 flex items-center gap-2">
                                        <Award className="w-4 h-4"/>
                                        {t("details.awards")}
                                    </h3>
                                    <p className="text-muted-foreground text-sm">{displayMovie.awards}</p>
                                </div>
                            )}
                        </div>
                    </motion.div>
                </motion.div>
            )}
        </AnimatePresence>,
        document.body,
    );
}
