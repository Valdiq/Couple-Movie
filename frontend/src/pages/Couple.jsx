import React, {useState, useEffect, useRef} from 'react';
import {motion, AnimatePresence} from 'framer-motion';
import {Trans, useTranslation} from 'react-i18next';
import {User as UserEntity} from '@/entities/User';
import {Couple} from '@/entities/Couple';
import {coupleMovieService} from '@/services/coupleMovieService';
import {useAuth} from '@/lib/AuthContext';
import {
    Heart,
    Send,
    UserPlus,
    Film,
    X,
    Check,
    Loader2,
    Star,
    Eye,
    BookmarkCheck,
    Trash2,
    Plus,
    Award
} from 'lucide-react';
import {Badge} from '@/components/ui/badge';
import MovieDetails from '../components/movie/MovieDetails';
import Pagination from '../components/ui/Pagination';
import Poster from '@/components/ui/Poster';
import {cn} from '@/lib/utils';
import CompatibilityPanel from '@/components/taste/CompatibilityPanel';
import SurpriseMe from '@/components/surprise/SurpriseMe';
import SealedRating, {useSealedRatings} from '@/components/sealed/SealedRating';
import MovieNights from '@/components/nights/MovieNights';
import NightNotifyPrompt from '@/components/nights/NightNotifyPrompt';
import WrappedEntry from '@/components/wrapped/WrappedEntry';
import SpaceTabs, {cardMotion} from '@/components/space/SpaceTabs';
import StatsHeader from '@/components/space/StatsHeader';
import ConfirmDialog from '@/components/ui/ConfirmDialog';
import ServerUnreachable from '@/components/ui/ServerUnreachable';
import {useToast} from '@/components/ui/use-toast';
import HangingTicket from '@/components/ui/HangingTicket';
import PairTicket from '@/components/space/PairTicket';
import {PanelGroup} from '@/components/space/PanelSection';

const ITEMS_PER_PAGE = 20;

function StarRating({rating, onChange, disabled, size = 'md', label}) {
    const {t} = useTranslation('common');
    const [hover, setHover] = useState(null);
    const starSize = size === 'sm' ? 'w-4 h-4' : 'w-5 h-5';

    return (
        <div>
            {label && <p className="text-muted-foreground text-xs mb-0.5">{label}</p>}
            <div className="flex items-center gap-0.5" role="group" aria-label={label || t('rating.yours')}>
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
                                     !disabled && onChange && onChange(halfVal);
                                 }}>
                                <Star
                                    className={`${starSize} transition-colors ${(isHalfFilled || isFullFilled) ? 'fill-lamp text-lamp' : 'text-muted-foreground'}`}/>
                        </button>
                            <button type="button" disabled={disabled} aria-label={t('rating.rate', {value: fullVal})}
                             className="absolute inset-0 z-10" style={{clipPath: 'inset(0 0 0 50%)'}}
                                 onMouseEnter={() => !disabled && setHover(fullVal)}
                                 onMouseLeave={() => !disabled && setHover(null)}
                                 onClick={(e) => {
                                     e.stopPropagation();
                                     !disabled && onChange && onChange(fullVal);
                                 }}>
                                <Star
                                    className={`${starSize} transition-colors ${isFullFilled ? 'fill-lamp text-lamp' : 'text-muted-foreground'}`}/>
                        </button>
                            <Star
                                className={`${starSize} ${isFullFilled ? 'fill-lamp text-lamp' : 'text-muted-foreground'}`}/>
                        </div>
                    );
                })}
                {(rating || 0) > 0 && <span className="text-xs text-lamp ml-1 font-semibold">{rating}</span>}
            </div>
        </div>
    );
}

export default function CouplePage() {
    const {t} = useTranslation('couple');
    const {user: authUser, isLoadingAuth, refreshUser, addCoupleMovieId, removeCoupleMovieId, myCoupleMovieIds} = useAuth();
    const [user, setUser] = useState(null);
    const [partner, setPartner] = useState(null);
    const [invites, setInvites] = useState([]);
    const [partnerUsername, setPartnerUsername] = useState('');
    const [isLoading, setIsLoading] = useState(true);
    const [inviteSending, setInviteSending] = useState(false);
    const [message, setMessage] = useState(null);
    const [sharedMovies, setSharedMovies] = useState([]);
    const [stats, setStats] = useState({matches: 0, watchlist: 0, watched: 0});
    const [activeTab, setActiveTab] = useState('matches');
    const [currentPage, setCurrentPage] = useState(1);
    const [isLoadingMovies, setIsLoadingMovies] = useState(false);
    const [selectedMovie, setSelectedMovie] = useState(null);
    const [isDetailsOpen, setIsDetailsOpen] = useState(false);
    const [loadFailed, setLoadFailed] = useState(false);
    const [moviesFailed, setMoviesFailed] = useState(false);
    const [removing, setRemoving] = useState(null);
    // The question keeps its film while it fades out.
    const lastRemoving = useRef(null);
    if (removing) lastRemoving.current = removing;
    const {toast} = useToast();
    const listTop = useRef(null);
    // F-07: sealed ratings of the couple; a reveal changes the open ratings, so the list refreshes (quietly, so the
    // reveal dialog on the card stays open).
    const sealed = useSealedRatings({kind: 'couple', enabled: Boolean(partner)}, async () => {
        try {
            const movies = await coupleMovieService.list();
            if (Array.isArray(movies)) setSharedMovies(movies);
        } catch {
            // The next page load shows the new ratings.
        }
    });

    useEffect(() => {
        loadData();
    }, [authUser?.id, authUser?.partner_id]);

    // A film added in its own window (or from a surprise) belongs in the list behind it too.
    const known = useRef(myCoupleMovieIds);
    useEffect(() => {
        const before = known.current || [];
        known.current = myCoupleMovieIds;
        if (partner && myCoupleMovieIds?.some((id) => !before.includes(id))) loadSharedMovies(true);
    }, [myCoupleMovieIds]);

    // A sealed-rating notification opens /Couple?sealed=<imdbId>: show the watched films, where the film is.
    useEffect(() => {
        if (new URLSearchParams(window.location.search).has('sealed')) setActiveTab('watched');
    }, []);

    const loadData = async () => {
        setIsLoading(true);
        setLoadFailed(false);
        try {
            const currentUser = await UserEntity.me();
            if (currentUser) {
                setUser(currentUser);
                const partnerData = await Couple.getPartner();
                setPartner(partnerData);
                if (partnerData) loadSharedMovies();
                // The partner may have accepted on their own phone while this app was open.
                if (partnerData && !authUser?.partner_id) refreshUser?.();
                const inviteData = await Couple.getInvites();
                setInvites(inviteData || []);
            }
        } catch (error) {
            // Someone in a couple must not see "invite your partner" because the server did not answer.
            setLoadFailed(true);
        }
        setIsLoading(false);
    };

    const loadSharedMovies = async (quiet = false) => {
        if (!quiet) setIsLoadingMovies(true);
        setMoviesFailed(false);
        try {
            const movies = await coupleMovieService.list();
            setSharedMovies(Array.isArray(movies) ? movies : []);
            const statsData = await coupleMovieService.stats();
            setStats(statsData);
        } catch (e) {
            if (!quiet) setMoviesFailed(true);
        }
        setIsLoadingMovies(false);
    };

    const handleSendInvite = async (e) => {
        e.preventDefault();
        if (!partnerUsername.trim()) return;
        setInviteSending(true);
        setMessage(null);
        try {
            await Couple.invite(partnerUsername.trim());
            setMessage({type: 'success', text: t('messages.sent', {username: partnerUsername})});
            setPartnerUsername('');
        } catch (error) {
            const errMsg = error.response?.data?.error || error.response?.data?.message || error.response?.data || error.message || t('messages.sendFailed');
            setMessage({type: 'error', text: typeof errMsg === 'string' ? errMsg : t('messages.sendFailed')});
        }
        setInviteSending(false);
    };

    const handleAcceptInvite = async (requestId) => {
        try {
            await Couple.acceptInvite(requestId);
            toast({variant: 'success', title: t('messages.accepted')});
            // The rest of the app (Swipe, Surprise me) has to know about the partner too.
            await refreshUser?.();
            await loadData();
        } catch (error) {
            setMessage({type: 'error', text: t('messages.acceptFailed')});
        }
    };

    const handleRejectInvite = async (requestId) => {
        try {
            await Couple.rejectInvite(requestId);
            setInvites(invites.filter(inv => inv.id !== requestId));
        } catch (error) {
            setMessage({type: 'error', text: t('messages.declineFailed')});
        }
    };

    const saveFailed = (error) => toast({
        variant: 'destructive',
        title: t('common:errors.title'),
        description: error.response?.data?.message || t('common:errors.saveFailed'),
    });

    const handleRemoveFromShared = async (imdbId) => {
        const movieToDelete = sharedMovies.find(m => m.imdbId === imdbId);
        if (!movieToDelete) return;

        setSharedMovies(prev => prev.filter(m => m.imdbId !== imdbId));
        setStats(prev => ({
            ...prev,
            matches: Math.max(0, prev.matches - (movieToDelete.isMatch ? 1 : 0)),
            watchlist: Math.max(0, prev.watchlist - (movieToDelete.watchStatus === 'WATCHLIST' ? 1 : 0)),
            watched: Math.max(0, prev.watched - (movieToDelete.watchStatus === 'WATCHED' ? 1 : 0))
        }));
        if (removeCoupleMovieId) removeCoupleMovieId(imdbId);

        try {
            await coupleMovieService.remove(imdbId);
        } catch (e) {
            saveFailed(e);
            addCoupleMovieId?.(imdbId);
            loadSharedMovies(true);
        }
    };

    const handleUpdateWatchStatus = async (imdbId, newStatus) => {
        const movie = sharedMovies.find(m => m.imdbId === imdbId);
        if (!movie) return;

        setSharedMovies(prev => prev.map(m => {
            if (m.imdbId === imdbId) {
                return {
                    ...m,
                    watchStatus: newStatus,
                    ...(newStatus === 'WATCHLIST' ? {yourRating: null} : {})
                };
            }
            return m;
        }));
        setStats(prev => ({
            ...prev,
            watchlist: prev.watchlist + (newStatus === 'WATCHLIST' ? 1 : -1),
            watched: prev.watched + (newStatus === 'WATCHED' ? 1 : -1)
        }));

        try {
            await coupleMovieService.updateStatus(imdbId, {watch_status: newStatus});
        } catch (e) {
            saveFailed(e);
            loadSharedMovies(true);
        }
    };

    const handleCoupleRate = async (imdbId, rating) => {
        const movie = sharedMovies.find(m => m.imdbId === imdbId);
        if (!movie) return;
        const wasWatchlist = movie.watchStatus === 'WATCHLIST';

        setSharedMovies(prev => prev.map(m => m.imdbId === imdbId ? {
            ...m,
            yourRating: rating,
            watchStatus: 'WATCHED'
        } : m));
        if (wasWatchlist) {
            setStats(prev => ({
                ...prev,
                watchlist: Math.max(0, prev.watchlist - 1),
                watched: prev.watched + 1
            }));
        }

        try {
            await coupleMovieService.updateStatus(imdbId, {rating, watch_status: 'WATCHED'});
        } catch (e) {
            saveFailed(e);
            loadSharedMovies(true);
        }
    };

    const handleMovieSelect = (movie) => {
        setSelectedMovie({
            imdbID: movie.imdbId,
            id: movie.imdbId,
            title: movie.title,
            poster: movie.poster,
            year: movie.year,
            genre: movie.genre,
            type: movie.type,
            is_match: !!movie.isMatch
        });
        setIsDetailsOpen(true);
    };

    if (isLoadingAuth || isLoading) {
        return <div className="flex min-h-screen items-center justify-center"><Loader2
            className="h-8 w-8 animate-spin text-primary"/></div>;
    }

    if (loadFailed) return <ServerUnreachable onRetry={loadData}/>;

    if (!user) {
        return (
            <div className="flex min-h-screen items-center justify-center">
                <div className="text-center">
                    <HangingTicket icon={Heart}/>
                    <h1 className="mb-2 text-2xl font-bold text-foreground">{t("loggedOut.title")}</h1>
                    <a href="/login"
                       className="inline-block rounded-xl bg-primary shadow-ticket px-6 py-3 font-semibold text-primary-foreground">{t("common:actions.logIn")}</a>
                </div>
            </div>
        );
    }

    if (partner) {
        const filteredMovies = activeTab === 'matches' ? sharedMovies.filter(m => m.isMatch)
            : activeTab === 'watched' ? sharedMovies.filter(m => m.watchStatus === 'WATCHED')
                : sharedMovies.filter(m => m.watchStatus !== 'WATCHED');

        const totalPages = Math.ceil(filteredMovies.length / ITEMS_PER_PAGE);
        // The last page may be gone after a film left it.
        const page = Math.min(currentPage, Math.max(1, totalPages));
        const paginatedMovies = filteredMovies.slice((page - 1) * ITEMS_PER_PAGE, page * ITEMS_PER_PAGE);
        const activeId = selectedMovie ? (selectedMovie.imdbId || selectedMovie.imdb_id || selectedMovie.imdbID || selectedMovie.id) : null;
        const currentIdx = activeId ? paginatedMovies.findIndex(m => (m.imdbId || m.imdb_id || m.imdbID || m.id) === activeId) : -1;
        const handleNext = currentIdx >= 0 && currentIdx < paginatedMovies.length - 1 ? () => handleMovieSelect(paginatedMovies[currentIdx + 1]) : undefined;
        const handlePrevious = currentIdx > 0 ? () => handleMovieSelect(paginatedMovies[currentIdx - 1]) : undefined;

        return (
            <>
                <div className="mx-auto max-w-7xl space-y-3 px-4 py-5 sm:space-y-6 sm:px-6 sm:py-8 lg:px-8">
                    <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}}
                                className="sm:mb-4">
                        <h1 className="mb-2 text-3xl font-bold sm:mb-3 sm:text-5xl">
                            <Trans t={t} i18nKey="title" components={{em: <span className="text-primary"/>}}/>
                        </h1>
                        <p className="text-sm text-muted-foreground sm:mt-2 sm:text-base">{t("subtitle")}</p>
                    </motion.div>

                    {/* R-17, R-19: the stats header in the Group design, the Wrapped next to it. */}
                    <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}}
                                className="grid grid-cols-[minmax(0,1fr)] gap-3 lg:grid-cols-[minmax(0,1fr)_minmax(0,22rem)]">
                        <StatsHeader stats={[
                            {label: t('stats.matches'), value: stats.matches, tone: 'text-accent'},
                            {label: t('stats.watchlist'), value: stats.watchlist, tone: 'text-primary'},
                            {label: t('stats.watched'), value: stats.watched, tone: 'text-green-400'},
                        ]}>
                            <PairTicket
                                you={{name: user.firstname || user.full_name || t('you'), avatar: user?.avatar_url, note: t("you")}}
                                partner={{name: [partner.firstName, partner.lastName].filter(Boolean).join(' ') || partner.username, title: `${partner.firstName || ''} ${partner.lastName || ''}`.trim(),
                                    avatar: partner?.avatarUrl, note: t("connected")}}/>
                        </StatsHeader>
                        <WrappedEntry/>
                    </motion.div>

                    {/* R-18: the feature panels open and close; on phones they start closed, so the list is on screen. */}
                    <NightNotifyPrompt/>

                    <PanelGroup>
                        <CompatibilityPanel/>
                        <MovieNights kind="couple" films={sharedMovies}
                                     onWatched={async () => { setActiveTab('watched'); await loadSharedMovies(); }}/>
                        <div className="flex grow justify-end sm:order-1">
                            <SurpriseMe initialTarget="COUPLE" onAdded={() => loadSharedMovies(true)}/>
                        </div>
                    </PanelGroup>

                    <div ref={listTop} className="scroll-mt-list">
                        <SpaceTabs label={t('tabs.label')} active={activeTab}
                                   onChange={(key) => { setActiveTab(key); setCurrentPage(1); }}
                                   tabs={[
                                       {key: 'matches', label: t('tabs.matches'), icon: Heart, count: stats.matches},
                                       {key: 'watchlist', label: t('tabs.watchlist'), icon: BookmarkCheck, count: stats.watchlist},
                                       {key: 'watched', label: t('tabs.watched'), icon: Eye, count: stats.watched},
                                   ]}/>
                    </div>
                    {isLoadingMovies ? (
                        <div className="flex justify-center py-12"><Loader2
                            className="h-8 w-8 animate-spin text-primary"/></div>
                    ) : moviesFailed ? (
                        <ServerUnreachable fullScreen={false} onRetry={() => loadSharedMovies()}/>
                    ) : filteredMovies.length > 0 ? (
                        <div className="space-y-6">
                            <div key={activeTab} id="couple-list" role="tabpanel"
                                    className="film-grid items-start">
                                    {paginatedMovies.map((movie, index) => (
                                        <div key={movie.id || movie.imdbId} className="group">
                                            <motion.div {...cardMotion(index)}
                                                className={cn("ticket cursor-pointer", movie.isMatch && "ticket-match")}
                                                onClick={() => handleMovieSelect(movie)}>
                                                <div className="ticket-poster">
                                                    <Poster src={movie.poster} imdbId={movie.imdbId} alt={movie.title} title={movie.title || t('movie:details.untitled')}
                                                            className="h-full w-full" imgClass="transition-transform duration-500 group-hover:scale-105"/>
                                                    {movie.isMatch && (
                                                        <div className="absolute left-3 top-3">
                                                            <Badge variant="default"
                                                                   className="bg-primary text-primary-foreground shadow-ticket border-0 text-xs font-semibold shadow-lg gap-1">
                                                                <Heart className="h-3 w-3 fill-current"/>{t("movie:match")}
                                                            </Badge>
                                                        </div>
                                                    )}
                                                    <button
                                                        className="absolute right-3 top-3 flex h-7 w-7 items-center justify-center rounded-full bg-black/60 text-white opacity-0 transition-all hover:bg-destructive/80 group-hover:opacity-100 group-focus-within:opacity-100 [@media(hover:none)]:opacity-100"
                                                        onClick={(e) => {
                                                            e.stopPropagation();
                                                            setRemoving(movie);
                                                        }}
                                                        aria-label={t('remove', {title: movie.title || t('movie:details.untitled')})}>
                                                        <Trash2 className="h-3 w-3"/>
                                                    </button>

                                                    {movie.imdbRating && movie.imdbRating !== "N/A" && (
                                                        <div
                                                            className="absolute bottom-2 left-2 flex items-center gap-1 rounded-md bg-background/80 px-2 py-0.5 text-xs font-semibold">
                                                            <Star className="h-3 w-3 fill-lamp text-lamp"/>
                                                            {movie.imdbRating}
                                                        </div>
                                                    )}
                                                    {movie.awards && movie.awards !== "N/A" && (
                                                        <div className="absolute bottom-2 right-2">
                                                            {/\b(win|wins|won)\b/i.test(movie.awards) ? (
                                                                <div title={movie.awards}
                                                                     className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80">
                                                                    <Award
                                                                        className="h-4 w-4 text-lamp fill-lamp/20"/>
                                                                </div>
                                                            ) : /\b(nomination|nominated|nominations)\b/i.test(movie.awards) ? (
                                                                <div title={movie.awards}
                                                                     className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80">
                                                                    <Award
                                                                        className="h-4 w-4 text-muted-foreground fill-muted-foreground/20"/>
                                                                </div>
                                                            ) : null}
                                                        </div>
                                                    )}
                                                </div>
                                                <div className="ticket-stub">
                                                    <h2 className="line-clamp-2 text-sm font-semibold text-foreground"><button type="button" className="text-left">{movie.title}</button></h2>
                                                    <p className="text-xs text-muted-foreground">{[movie.year, movie.type === 'series' ? t('movie:details.type.series') : null].filter(Boolean).join(' · ')}</p>

                                                    <div className="flex flex-wrap gap-1">
                                                        <Badge variant="outline"
                                                               className={`text-xs py-0 ${movie.userYouAdded ? 'bg-primary/20 text-primary border-primary/30' : 'bg-secondary text-muted-foreground border-border'}`}>
                                                            {movie.userYouAdded ?
                                                                <Check className="mr-0.5 h-2.5 w-2.5"/> :
                                                                <Plus className="mr-0.5 h-2.5 w-2.5"/>}{t("movie:card.you")}
                                                        </Badge>
                                                        <Badge variant="outline"
                                                               className={`text-xs py-0 ${movie.partnerAdded ? 'bg-accent/20 text-accent border-accent/30' : 'bg-secondary text-muted-foreground border-border'}`}>
                                                            {movie.partnerAdded ?
                                                                <Check className="mr-0.5 h-2.5 w-2.5"/> :
                                                                <Plus className="mr-0.5 h-2.5 w-2.5"/>}{t("movie:card.partner")}
                                                        </Badge>
                                                    </div>

                                                    <button
                                                        className={`flex w-full items-center justify-center gap-1.5 rounded-lg border py-2 text-xs font-semibold transition-all ${movie.watchStatus === 'WATCHED'
                                                            ? 'border-green-500/30 bg-green-600/20 text-green-400 hover:bg-green-600/30'
                                                            : 'border-primary/30 bg-primary/20 text-primary hover:bg-primary/30'
                                                        }`}
                                                        onClick={(e) => {
                                                            e.stopPropagation();
                                                            handleUpdateWatchStatus(movie.imdbId, movie.watchStatus === 'WATCHED' ? 'WATCHLIST' : 'WATCHED');
                                                        }}
                                                    >
                                                        {movie.watchStatus === 'WATCHED' ? <><Eye
                                                            className="h-3.5 w-3.5"/> ✓ {t('favorites:watch.watched')}</> : <><Eye
                                                            className="h-3.5 w-3.5"/> {t('favorites:watch.mark')}</>}
                                                    </button>

                                                    {movie.watchStatus === 'WATCHED' && (
                                                        <div className="space-y-1.5 border-t border-border pt-1"
                                                             onClick={(e) => e.stopPropagation()}>
                                                            <StarRating rating={movie.yourRating}
                                                                        onChange={(r) => handleCoupleRate(movie.imdbId, r)}
                                                                        disabled={false} size="sm"
                                                                        label={t("common:rating.label")}/>
                                                            <StarRating rating={movie.partnerRating} onChange={() => {
                                                            }} disabled={true} size="sm" label={t("partnerRating")}/>
                                                            <SealedRating film={{imdbId: movie.imdbId, title: movie.title}} sealed={sealed}/>
                                                        </div>
                                                    )}
                                                </div>
                                            </motion.div>
                                        </div>
                                    ))}
                                </div>
                            {filteredMovies.length > ITEMS_PER_PAGE && (
                                <Pagination currentPage={page} totalPages={totalPages}
                                            onPageChange={setCurrentPage} topRef={listTop}/>
                            )}
                        </div>
                    ) : (
                        <motion.div initial={{opacity: 0}} animate={{opacity: 1}} className="py-16 text-center">
                            <HangingTicket icon={activeTab === 'matches' ? Heart : Film}/>
                            <h2 className="mb-2 text-lg font-semibold text-foreground">{activeTab === 'matches' ? t('empty.matches') : activeTab === 'watched' ? t('empty.watched') : t('empty.watchlist')}</h2>
                            <p className="text-sm text-muted-foreground">{t("empty.hint")}</p>
                        </motion.div>
                    )}

                    <AnimatePresence>
                        {message && (
                            <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} exit={{opacity: 0}}
                                        className={`rounded-xl border p-4 text-center ${message.type === 'success' ? 'border-green-500/30 bg-green-900/20 text-green-400' : 'border-red-500/30 bg-red-900/20 text-red-400'}`}>
                                {message.text}
                            </motion.div>
                        )}
                    </AnimatePresence>
                </div>
                <MovieDetails movie={selectedMovie} isOpen={isDetailsOpen} onClose={() => setIsDetailsOpen(false)}
                              onNext={handleNext} onPrevious={handlePrevious}/>
                <ConfirmDialog open={Boolean(removing)} onClose={() => setRemoving(null)} title={t('confirm.title')}
                               body={t('confirm.body', {title: lastRemoving.current?.title || t('movie:details.untitled')})}
                               action={t('common:actions.remove')} onConfirm={() => handleRemoveFromShared(removing.imdbId)}/>
            </>
        );
    }

    return (
        <div className="mx-auto max-w-2xl space-y-8 p-6">
            <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} className="text-center">
                <HangingTicket icon={Heart}/>
                <h1 className="mb-2 text-3xl font-bold text-primary">{t("create.title")}</h1>
                <p className="text-muted-foreground">{t("create.subtitle")}</p>
            </motion.div>

            {invites.length > 0 && (
                <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}}
                            className="rounded-2xl panel p-6"
                >
                    <h2 className="mb-4 flex items-center gap-2 text-lg font-semibold text-foreground">
                        <UserPlus className="h-5 w-5 text-primary"/>{t("invites.pending", {count: invites.length})}
                    </h2>
                    <div className="space-y-3">
                        {invites.map(invite => (
                            <div key={invite.id}
                                 className="flex items-center justify-between gap-3 rounded-xl bg-card/60 p-4">
                                <div className="min-w-0">
                                    <p className="break-words font-medium text-foreground">{invite.sender?.firstName} {invite.sender?.lastName}</p>
                                    <p className="text-sm text-muted-foreground">{t("invites.wants")}</p>
                                </div>
                                <div className="flex shrink-0 gap-2">
                                    <button onClick={() => handleAcceptInvite(invite.id)} aria-label={t("invites.accept")}
                                            className="rounded-lg bg-green-600/20 p-2 text-green-400 transition-colors hover:bg-green-600/40">
                                        <Check className="h-5 w-5"/></button>
                                    <button onClick={() => handleRejectInvite(invite.id)} aria-label={t("invites.decline")}
                                            className="rounded-lg bg-red-600/20 p-2 text-red-400 transition-colors hover:bg-red-600/40">
                                        <X className="h-5 w-5"/></button>
                                </div>
                            </div>
                        ))}
                    </div>
                </motion.div>
            )}

            <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{delay: 0.1}}
                        className="rounded-2xl panel p-6"
            >
                <h2 className="mb-4 flex items-center gap-2 text-lg font-semibold text-foreground">
                    <Send className="h-5 w-5 text-primary"/>{t("invites.sendTitle")}
                </h2>
                <form onSubmit={handleSendInvite} className="flex flex-col gap-3 min-[420px]:flex-row">
                    <div className="relative flex-1">
                        <span className="absolute left-3 top-1/2 -translate-y-1/2 text-muted-foreground">@</span>
                        <input type="text" placeholder={t("invites.placeholder")}
                               aria-label={t("invites.usernameLabel")} value={partnerUsername}
                               onChange={(e) => setPartnerUsername(e.target.value)}
                               className="w-full rounded-xl border border-border bg-background py-3 pl-8 pr-4 text-foreground placeholder-muted-foreground transition-colors focus:border-primary focus:outline-none"
                               required/>
                    </div>
                    <button type="submit" disabled={inviteSending || !partnerUsername.trim()}
                            className="flex items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-6 py-3 font-semibold text-primary-foreground transition-opacity hover:opacity-90 disabled:opacity-50">
                        {inviteSending ? <Loader2 className="h-5 w-5 animate-spin"/> : <Send className="h-5 w-5"/>}{t("invites.send")}
                    </button>
                </form>
            </motion.div>

            <AnimatePresence>
                {message && (
                    <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} exit={{opacity: 0}}
                                className={`rounded-xl border p-4 text-center ${message.type === 'success' ? 'border-green-500/30 bg-green-900/20 text-green-400' : 'border-red-500/30 bg-red-900/20 text-red-400'}`}>
                        {message.text}
                    </motion.div>
                )}
            </AnimatePresence>
        </div>
    );
}
