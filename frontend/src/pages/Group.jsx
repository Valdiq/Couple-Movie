import React, { useEffect, useState, useCallback } from "react";
import { motion, AnimatePresence } from "framer-motion";
import { 
    Users, Plus, Copy, Check, Loader2, Tv, Star, Award,
    Eye, Film, Trash2, Crown, LogOut, ChevronDown, UserMinus, ShieldAlert
} from "lucide-react";
import { useAuth } from "@/lib/AuthContext";
import { useToast } from "@/components/ui/use-toast";
import { watchGroupService } from "@/services/watchGroupService";
import { Movie } from "@/entities/Movie";
import { Link } from "react-router-dom";
import { createPageUrl } from "@/utils";
import MovieDetails from "@/components/movie/MovieDetails";
import MovieCard from "../components/movie/MovieCard";
import {recommendationMessage, recommendationReason} from "../components/movie/RecommendationSection";
import EmojiIcon from "@/components/ui/EmojiIcon";
import Pagination from "../components/ui/Pagination";
import {useModalA11y} from "@/lib/useModalA11y";
import CompatibilityPanel from "@/components/taste/CompatibilityPanel";
import SurpriseMe from "@/components/surprise/SurpriseMe";
import GroupVote from "@/components/vote/GroupVote";
import MovieNights from "@/components/nights/MovieNights";
import NightNotifyPrompt from "@/components/nights/NightNotifyPrompt";
import WrappedEntry from "@/components/wrapped/WrappedEntry";
import SealedRating, {useSealedRatings} from "@/components/sealed/SealedRating";
import {Trans, useTranslation} from "react-i18next";

const TABS = ["all", "watchlist", "watched", "recommendations"];
// R-11: a group list item's `id` is the list row id, not the film's. MovieDetails reads the film id from `id`, so
// every way into the details (click and the previous/next arrows) must pass the item through this.
const toDetailsMovie = (movie) => {
    const imdbId = movie.imdbId || movie.imdb_id || movie.id;
    return {
        imdbID: imdbId,
        id: imdbId,
        title: movie.title || movie.Title,
        poster: movie.poster || movie.Poster,
        year: movie.year || movie.Year,
        genre: movie.genre || movie.Genre
    };
};
const initialOf = (name) => name?.charAt(0).toUpperCase() || "U";

function StarRating({rating, onChange, disabled, size = 'sm'}) {
    const {t} = useTranslation('common');
    const [hover, setHover] = useState(null);
    const starSize = size === 'sm' ? 'w-3.5 h-3.5' : 'w-5 h-5';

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
            {(rating || 0) > 0 && <span className="text-[10px] text-yellow-400 ml-1 font-semibold">{rating}</span>}
        </div>
    );
}

function RatingDetailsDropdown({ ratings }) {
    const {t} = useTranslation('group');
    const [isOpen, setIsOpen] = useState(false);
    
    const validRatings = ratings?.filter(r => r.rating && r.rating > 0) || [];
    const avg = validRatings.length > 0
        ? (validRatings.reduce((sum, r) => sum + r.rating, 0) / validRatings.length).toFixed(1)
        : null;

    return (
        <div className="w-full">
            <button
                onClick={() => setIsOpen(!isOpen)}
                className="w-full flex items-center justify-between px-3 py-1.5 rounded-lg bg-secondary/35 hover:bg-secondary/60 text-xs text-muted-foreground transition-all"
            >
                <span className="flex items-center gap-1 font-medium">
                    <Star className="w-3 h-3 fill-yellow-400 text-yellow-400" />
                    {avg ? t('ratings.summary', {avg, count: validRatings.length}) : t('ratings.none')}
                </span>
                <ChevronDown className={`w-3 h-3 transition-transform ${isOpen ? 'rotate-180' : ''}`} />
            </button>
            
            {isOpen && (
                <div className="mt-1.5 p-2 bg-secondary/20 border border-border/60 rounded-lg space-y-1.5 animate-in slide-in-from-top-1 duration-100">
                    {validRatings.length === 0 ? (
                        <p className="text-[10px] text-center text-muted-foreground py-1">{t("ratings.noneMembers")}</p>
                    ) : (
                        <>
                            <div className="max-h-24 overflow-y-auto space-y-1 pr-1">
                                {validRatings.map((r, idx) => (
                                    <div key={idx} className="flex justify-between items-center text-[10px] px-1 text-foreground/80">
                                        <span className="truncate">{r.username}</span>
                                        <span className="font-semibold text-yellow-400 flex items-center gap-0.5 shrink-0">
                                            {r.rating} <Star className="w-2.5 h-2.5 fill-yellow-400 text-yellow-400" />
                                        </span>
                                    </div>
                                ))}
                            </div>
                            {avg && (
                                <>
                                    <div className="border-t border-border/50 my-1" />
                                    <div className="flex justify-between items-center text-[10px] font-bold px-1 text-foreground">
                                        <span>{t("ratings.average")}</span>
                                        <span className="text-yellow-400 flex items-center gap-0.5 shrink-0">
                                            {avg} <Star className="w-2.5 h-2.5 fill-yellow-400 text-yellow-400" />
                                        </span>
                                    </div>
                                </>
                            )}
                        </>
                    )}
                </div>
            )}
        </div>
    );
}

export default function Group() {
    const {t} = useTranslation('group');
    const { user, userGroup, refreshGroup } = useAuth();
    const { toast } = useToast();
    
    const [activeGroup, setActiveGroup] = useState(null);
    // F-07: sealed ratings of the group; a reveal changes the open ratings, so the group reloads.
    const sealed = useSealedRatings({kind: 'group', groupId: activeGroup?.id, enabled: Boolean(activeGroup)},
        () => loadGroupData());
    const [requests, setRequests] = useState([]);
    const [invitations, setInvitations] = useState([]);
    const [isLoading, setIsLoading] = useState(true);
    const [copied, setCopied] = useState(false);
    
    // Form states
    const [newGroupName, setNewGroupName] = useState("");
    const [joinGroupKey, setJoinGroupKey] = useState("");
    const [inviteUsername, setInviteUsername] = useState("");
    const [isCreating, setIsCreating] = useState(false);
    const [isJoining, setIsJoining] = useState(false);
    const [isInviting, setIsInviting] = useState(false);
    
    // Tab states
    const [activeTab, setActiveTab] = useState('all');

    // Group Recommendations states
    const [groupRecommendations, setGroupRecommendations] = useState([]);
    const [isRecsLoading, setIsRecsLoading] = useState(false);
    const [recsError, setRecsError] = useState(null);
    
    // Pagination states
    const [currentPage, setCurrentPage] = useState(1);
    const ITEMS_PER_PAGE = 20;

    // Custom Confirmation Modal state
    const [confirmModal, setConfirmModal] = useState({
        isOpen: false,
        title: "",
        message: "",
        confirmText: t("confirm.confirm"),
        confirmVariant: "destructive",
        onConfirm: () => {}
    });
    const confirmDialogRef = useModalA11y(confirmModal.isOpen, () => setConfirmModal(prev => ({...prev, isOpen: false})));

    // Reset pagination on tab change
    useEffect(() => {
        setCurrentPage(1);
    }, [activeTab]);

    // Fetch Group Recommendations
    useEffect(() => {
        if (activeTab === 'recommendations' && activeGroup) {
            const fetchGroupRecs = async () => {
                setIsRecsLoading(true);
                setRecsError(null);
                try {
                    const data = await Movie.getGroupRecommendations(activeGroup.groupKey);
                    setGroupRecommendations(data.groups || []);
                    if ((data.message || data.messageCode) && (!data.groups || data.groups.length === 0)) {
                        setRecsError(recommendationMessage(t, data));
                    }
                } catch (err) {
                    console.error("Failed to load group recommendations", err);
                    const msg = err.response?.data?.message || err.response?.data?.error || t("toast.recsFailed");
                    setRecsError(msg);
                } finally {
                    setIsRecsLoading(false);
                }
            };
            fetchGroupRecs();
        }
    }, [activeTab, activeGroup, t]);
    
    // Movie Search states
    const [searchQuery, setSearchQuery] = useState("");
    const [searchResults, setSearchResults] = useState([]);
    const [isSearching, setIsSearching] = useState(false);
    const [selectedMovie, setSelectedMovie] = useState(null);
    const [isDetailsOpen, setIsDetailsOpen] = useState(false);

    // IMP-14: groups are free to join; creating one needs the Group plan (the server says so if missing).
    const isPro = Boolean(user);

    const loadGroupData = useCallback(async () => {
        if (!isPro) return;
        try {
            const list = await watchGroupService.getMyGroups();
            if (list && list.length > 0) {
                const group = list[0];
                setActiveGroup(group);
                if (group.ownerId === user.id) {
                    const reqs = await watchGroupService.getPendingRequests();
                    setRequests(reqs);
                } else {
                    setRequests([]);
                }
                setInvitations([]);
            } else {
                setActiveGroup(null);
                setRequests([]);
                const invites = await watchGroupService.getMyInvitations();
                setInvitations(invites);
            }
        } catch (error) {
            console.error("Failed to load group data", error);
        }
    }, [isPro, user, toast]);

    useEffect(() => {
        if (isPro) {
            loadGroupData().finally(() => setIsLoading(false));
        } else {
            setIsLoading(false);
        }
    }, [isPro, loadGroupData]);

    const handleAcceptInvitation = async (reqId) => {
        try {
            const group = await watchGroupService.acceptInvitation(reqId);
            setActiveGroup(group);
            setInvitations([]);
            await refreshGroup();
            toast({
                title: t("toast.success"),
                description: t("toast.joined"),
            });
        } catch (error) {
            toast({
                title: t("toast.actionFailed"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.acceptInviteFailed"),
                variant: "destructive"
            });
        }
    };

    const handleDeclineInvitation = async (reqId) => {
        try {
            await watchGroupService.declineInvitation(reqId);
            setInvitations(prev => prev.filter(inv => inv.id !== reqId));
            toast({
                title: t("toast.declinedTitle"),
                description: t("toast.declined"),
            });
        } catch (error) {
            toast({
                title: t("toast.actionFailed"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.declineFailed"),
                variant: "destructive"
            });
        }
    };

    const handleCreateGroup = async (e) => {
        e.preventDefault();
        if (!newGroupName.trim()) return;
        setIsCreating(true);
        try {
            const newGroup = await watchGroupService.create(newGroupName.trim());
            toast({
                title: t("toast.createdTitle"),
                description: t("toast.created", {name: newGroupName}),
            });
            setNewGroupName("");
            setActiveGroup(newGroup);
            await refreshGroup();
        } catch (error) {
            toast({
                title: t("toast.createFailedTitle"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.createFailed"),
                variant: "destructive"
            });
        } finally {
            setIsCreating(false);
        }
    };

    const handleJoinGroup = async (e) => {
        e.preventDefault();
        if (!joinGroupKey.trim()) return;
        setIsJoining(true);
        try {
            await watchGroupService.join(joinGroupKey.trim());
            toast({
                title: t("toast.requestSentTitle"),
                description: t("toast.requestSent"),
            });
            setJoinGroupKey("");
        } catch (error) {
            toast({
                title: t("toast.joinFailedTitle"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.joinFailed"),
                variant: "destructive"
            });
        } finally {
            setIsJoining(false);
        }
    };

    const handleInviteUser = async (e) => {
        e.preventDefault();
        if (!inviteUsername.trim() || !activeGroup) return;
        setIsInviting(true);
        try {
            const updatedGroup = await watchGroupService.inviteByUsername(inviteUsername.trim());
            setActiveGroup(updatedGroup);
            setInviteUsername("");
            await refreshGroup();
            toast({
                title: t("toast.success"),
                description: t("toast.invited", {username: inviteUsername.trim()}),
            });
        } catch (error) {
            toast({
                title: t("toast.inviteFailedTitle"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.inviteFailed"),
                variant: "destructive"
            });
        } finally {
            setIsInviting(false);
        }
    };

    const handleAcceptRequest = async (reqId) => {
        try {
            const updatedGroup = await watchGroupService.acceptRequest(reqId);
            setActiveGroup(updatedGroup);
            const reqs = await watchGroupService.getPendingRequests();
            setRequests(reqs);
            await refreshGroup();
            toast({
                title: t("toast.success"),
                description: t("toast.requestAccepted"),
            });
        } catch (error) {
            toast({
                title: t("toast.actionFailed"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.acceptRequestFailed"),
                variant: "destructive"
            });
        }
    };

    const handleRejectRequest = async (reqId) => {
        try {
            await watchGroupService.rejectRequest(reqId);
            const reqs = await watchGroupService.getPendingRequests();
            setRequests(reqs);
            toast({
                title: t("toast.success"),
                description: t("toast.requestRejected"),
            });
        } catch (error) {
            toast({
                title: t("toast.actionFailed"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.rejectRequestFailed"),
                variant: "destructive"
            });
        }
    };

    const handleKickMember = (memberId, memberUsername) => {
        setConfirmModal({
            isOpen: true,
            title: t("confirm.removeMemberTitle"),
            message: t("confirm.removeMember", {username: memberUsername}),
            confirmText: t("confirm.remove"),
            confirmVariant: "destructive",
            onConfirm: async () => {
                try {
                    const updatedGroup = await watchGroupService.removeMember(activeGroup.groupKey, memberId);
                    setActiveGroup(updatedGroup);
                    await refreshGroup();
                    toast({
                        title: t("toast.success"),
                        description: t("toast.memberRemoved", {username: memberUsername}),
                    });
                } catch (error) {
                    toast({
                        title: t("toast.actionFailed"),
                        description: error.response?.data?.message || error.response?.data?.error || t("toast.removeMemberFailed"),
                        variant: "destructive"
                    });
                }
            }
        });
    };

    const handleLeaveGroup = () => {
        const isOwner = activeGroup.ownerId === user.id;
        const message = isOwner 
            ? t("confirm.dissolve")
            : t("confirm.leave");
        
        setConfirmModal({
            isOpen: true,
            title: isOwner ? t("confirm.dissolveTitle") : t("confirm.leaveTitle"),
            message: message,
            confirmText: isOwner ? t("confirm.dissolveAction") : t("confirm.leaveAction"),
            confirmVariant: "destructive",
            onConfirm: async () => {
                try {
                    await watchGroupService.leaveGroup(activeGroup.groupKey);
                    setActiveGroup(null);
                    setRequests([]);
                    await refreshGroup();
                    toast({
                        title: t("toast.leftTitle"),
                        description: isOwner ? t("toast.dissolved") : t("toast.left"),
                    });
                } catch (error) {
                    toast({
                        title: t("toast.actionFailed"),
                        description: error.response?.data?.message || error.response?.data?.error || t("toast.leaveFailed"),
                        variant: "destructive"
                    });
                }
            }
        });
    };

    const handleRemoveMovie = (imdbId, movieTitle) => {
        setConfirmModal({
            isOpen: true,
            title: t("confirm.removeMovieTitle"),
            message: t("confirm.removeMovie", {title: movieTitle}),
            confirmText: t("confirm.remove"),
            confirmVariant: "destructive",
            onConfirm: async () => {
                try {
                    const updatedGroup = await watchGroupService.removeMovie(activeGroup.groupKey, imdbId);
                    setActiveGroup(updatedGroup);
                    await refreshGroup();
                    toast({
                        title: t("toast.success"),
                        description: t("toast.movieRemoved"),
                    });
                } catch (error) {
                    toast({
                        title: t("toast.actionFailed"),
                        description: error.response?.data?.message || error.response?.data?.error || t("toast.removeMovieFailed"),
                        variant: "destructive"
                    });
                }
            }
        });
    };

    const copyInviteCode = () => {
        if (!activeGroup) return;
        navigator.clipboard.writeText(activeGroup.groupKey);
        setCopied(true);
        toast({
            title: t("toast.copiedTitle"),
            description: t("toast.copied"),
        });
        setTimeout(() => setCopied(false), 2000);
    };

    const handleSearchMovies = async (e) => {
        e.preventDefault();
        if (!searchQuery.trim()) return;
        setIsSearching(true);
        try {
            const results = await Movie.search(searchQuery.trim());
            setSearchResults(results.slice(0, 5));
        } catch (error) {
            console.error(error);
        } finally {
            setIsSearching(false);
        }
    };

    const handleAddMovieToGroup = async (imdbId) => {
        if (!activeGroup) return;
        try {
            const updatedGroup = await watchGroupService.addMovie(activeGroup.groupKey, imdbId);
            setActiveGroup(updatedGroup);
            await refreshGroup();
            setSearchQuery("");
            setSearchResults([]);
            toast({
                title: t("toast.movieAddedTitle"),
                description: t("toast.movieAdded"),
            });
        } catch (error) {
            toast({
                title: t("toast.addMovieFailedTitle"),
                description: error.response?.data?.message || error.response?.data?.error || t("toast.addMovieFailed"),
                variant: "destructive"
            });
        }
    };

    const handleToggleWantsToWatch = async (movie) => {
        if (!activeGroup) return;
        const matched = movie.matchedUserIds || [];
        const wants = !matched.includes(user.id);
        
        try {
            await watchGroupService.rateOrStatusMovie(activeGroup.groupKey, movie.imdbId, {
                wants_to_watch: wants
            });
            const refreshed = await watchGroupService.getGroup(activeGroup.groupKey);
            setActiveGroup(refreshed);
            await refreshGroup();
        } catch (error) {
            toast({
                title: t("toast.errorTitle"),
                description: error.response?.data?.message || t("toast.interestFailed"),
                variant: "destructive"
            });
        }
    };

    const handleRateMovie = async (movie, rating) => {
        if (!activeGroup) return;
        try {
            await watchGroupService.rateOrStatusMovie(activeGroup.groupKey, movie.imdbId, {
                rating: rating
            });
            const refreshed = await watchGroupService.getGroup(activeGroup.groupKey);
            setActiveGroup(refreshed);
            await refreshGroup();
            toast({
                title: t("toast.success"),
                description: t("toast.ratingUpdated"),
            });
        } catch (error) {
            toast({
                title: t("toast.ratingFailedTitle"),
                description: t("toast.ratingFailed"),
                variant: "destructive"
            });
        }
    };

    const handleToggleWatchStatus = async (movie) => {
        if (!activeGroup) return;
        const nextStatus = movie.watchStatus === 'WATCHED' ? 'PLAN_TO_WATCH' : 'WATCHED';
        try {
            await watchGroupService.rateOrStatusMovie(activeGroup.groupKey, movie.imdbId, {
                watch_status: nextStatus
            });
            const refreshed = await watchGroupService.getGroup(activeGroup.groupKey);
            setActiveGroup(refreshed);
            await refreshGroup();
            toast({
                title: t("toast.statusUpdatedTitle"),
                description: nextStatus === 'WATCHED' ? t('toast.markedWatched') : t('toast.markedPlanned'),
            });
        } catch (error) {
            toast({
                title: t("toast.statusFailedTitle"),
                description: t("toast.statusFailed"),
                variant: "destructive"
            });
        }
    };

    const handleMovieSelect = (movie) => {
        setSelectedMovie(toDetailsMovie(movie));
        setIsDetailsOpen(true);
    };

    if (isLoading) {
        return (
            <div className="flex min-h-screen items-center justify-center">
                <Loader2 className="h-8 w-8 animate-spin text-primary" />
            </div>
        );
    }

    if (!isPro) {
        return (
            <div className="min-h-screen flex flex-col justify-center items-center px-4 py-16 text-center">
                <motion.div 
                    initial={{ opacity: 0, scale: 0.95 }}
                    animate={{ opacity: 1, scale: 1 }}
                    className="max-w-md w-full rounded-3xl border border-primary bg-card/50 backdrop-blur-md p-8 shadow-xl relative overflow-hidden"
                >
                    <div className="absolute top-0 right-0 p-4 opacity-10">
                        <Users className="h-24 w-24 text-primary" />
                    </div>
                    
                    <div className="mx-auto bg-neon text-primary-foreground shadow-neon p-4 rounded-2xl w-16 h-16 flex items-center justify-center mb-6 shadow-md">
                        <Users className="h-8 w-8" />
                    </div>

                    <h2 className="text-3xl font-extrabold text-foreground mb-3">{t("upsell.title")}</h2>
                    <p className="text-muted-foreground mb-6">
                        {t("upsell.body")}
                    </p>
                    <div className="inline-block bg-primary/10 text-primary border border-primary/20 rounded-full px-4 py-1 text-sm font-semibold mb-6">
                        👑 {t("upsell.badge")}
                    </div>

                    <Link to={createPageUrl("Pricing")} className="block">
                        <button className="w-full flex items-center justify-center gap-2 rounded-xl bg-neon shadow-neon py-4 font-bold text-primary-foreground shadow-lg hover:opacity-90 transition-all">
                            {t("upsell.upgrade")}
                        </button>
                    </Link>
                </motion.div>
            </div>
        );
    }

    // Statistics Calculations
    const totalMovies = activeGroup?.movies?.length || 0;
    const watchedCount = activeGroup?.movies?.filter(m => m.watchStatus === 'WATCHED').length || 0;
    const watchlistCount = totalMovies - watchedCount;

    const filteredMovies = activeGroup?.movies?.filter(m => {
        if (activeTab === 'watchlist') return m.watchStatus !== 'WATCHED';
        if (activeTab === 'watched') return m.watchStatus === 'WATCHED';
        return true;
    }) || [];

    const totalPages = Math.ceil(filteredMovies.length / ITEMS_PER_PAGE);
    const paginatedMovies = filteredMovies.slice((currentPage - 1) * ITEMS_PER_PAGE, currentPage * ITEMS_PER_PAGE);

    return (
        <div className="min-h-screen pb-12">
            <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8 space-y-8">
                
                {/* Header Title */}
                <motion.div initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} className="text-center sm:text-left">
                    <h1 className="mb-2 text-4xl font-extrabold tracking-tight sm:text-5xl">
                        <Trans t={t} i18nKey="title" components={{em: <span className="gradient-text"/>}}/>
                    </h1>
                    <p className="text-muted-foreground">
                        {t("subtitle")}
                    </p>
                </motion.div>

                {activeGroup ? (
                    /* Main Dashboard */
                    <div className="space-y-6">
                        {/* Stats wide card */}
                        <div className="rounded-2xl border border-border bg-gradient-to-r from-primary/10 via-card to-accent/10 p-4 md:p-5 shadow-md flex flex-col md:flex-row md:items-center justify-between gap-4 relative overflow-hidden">
                            <div className="absolute top-0 right-0 p-4 opacity-5">
                                <Users className="h-32 w-32 text-primary" />
                            </div>
                            <div className="space-y-1 relative z-10">
                                <span className="inline-block bg-primary/20 text-primary border border-primary/30 rounded-full px-2.5 py-0.5 text-[10px] font-semibold uppercase tracking-wider">
                                    {t("badge")}
                                </span>
                                <h2 className="text-2xl font-bold text-foreground">{activeGroup.name}</h2>
                                <p className="text-xs text-muted-foreground">
                                    <Trans t={t} i18nKey="ownedBy" values={{username: activeGroup.members?.find(m => m.userId === activeGroup.ownerId)?.username || t("ownerFallback")}} components={{strong: <span className="text-foreground font-semibold"/>}}/>
                                </p>
                            </div>
                            
                            <div className="flex gap-3 sm:gap-4 relative z-10">
                                <div className="glass px-4 py-2 rounded-xl text-center shadow-sm min-w-[80px] sm:min-w-[95px]">
                                    <p className="text-[9px] text-muted-foreground uppercase font-bold tracking-wider mb-0.5">{t("stats.total")}</p>
                                    <p className="text-xl sm:text-2xl font-bold text-foreground">{totalMovies}</p>
                                </div>
                                <div className="glass px-4 py-2 rounded-xl text-center shadow-sm min-w-[80px] sm:min-w-[95px]">
                                    <p className="text-[9px] text-muted-foreground uppercase font-bold tracking-wider mb-0.5">{t("stats.watchlist")}</p>
                                    <p className="text-xl sm:text-2xl font-bold text-primary">{watchlistCount}</p>
                                </div>
                                <div className="glass px-4 py-2 rounded-xl text-center shadow-sm min-w-[80px] sm:min-w-[95px]">
                                    <p className="text-[9px] text-muted-foreground uppercase font-bold tracking-wider mb-0.5">{t("stats.watched")}</p>
                                    <p className="text-xl sm:text-2xl font-bold text-accent">{watchedCount}</p>
                                </div>
                            </div>
                        </div>

                        <div className="flex justify-end">
                            <SurpriseMe initialTarget={{id: activeGroup.id}}/>
                        </div>

                        <CompatibilityPanel key={activeGroup.id} groupId={activeGroup.id}/>

                        <WrappedEntry groupId={activeGroup.id}/>

                        <GroupVote key={`vote-${activeGroup.id}`} group={activeGroup} onListChanged={loadGroupData}/>

                        <NightNotifyPrompt/>

                        <MovieNights key={`nights-${activeGroup.id}`} kind="group" group={activeGroup} films={activeGroup.movies}
                                     onWatched={async () => { setActiveTab('watched'); await loadGroupData(); }}/>

                        {/* Join requests alert/banner */}
                        {activeGroup.ownerId === user.id && requests.length > 0 && (
                            <motion.div 
                                initial={{ opacity: 0, scale: 0.98 }}
                                animate={{ opacity: 1, scale: 1 }}
                                className="p-4 rounded-2xl bg-amber-900/10 border border-amber-500/30 flex flex-col md:flex-row md:items-center justify-between gap-4"
                            >
                                <div className="flex items-center gap-3">
                                    <div className="bg-amber-500/10 text-amber-500 p-2 rounded-xl shrink-0">
                                        <ShieldAlert className="h-5 w-5" />
                                    </div>
                                    <div>
                                        <p className="text-sm font-semibold text-foreground">{t("requests.title")}</p>
                                        <p className="text-xs text-muted-foreground">{t("requests.count", {count: requests.length})}</p>
                                    </div>
                                </div>
                                <div className="flex flex-wrap gap-2">
                                    {requests.map(req => (
                                        <div key={req.id} className="bg-card border border-border px-3 py-1.5 rounded-xl flex items-center gap-3 text-xs">
                                            <span className="font-semibold text-foreground">{req.username}</span>
                                            <div className="flex gap-1.5">
                                                <button
                                                    onClick={() => handleAcceptRequest(req.id)}
                                                    className="px-2.5 py-1 bg-green-600 hover:bg-green-700 text-white font-bold rounded-lg transition-colors text-[10px]"
                                                >
                                                    {t("requests.accept")}
                                                </button>
                                                <button
                                                    onClick={() => handleRejectRequest(req.id)}
                                                    className="px-2.5 py-1 bg-red-600 hover:bg-red-700 text-white font-bold rounded-lg transition-colors text-[10px]"
                                                >
                                                    {t("requests.reject")}
                                                </button>
                                            </div>
                                        </div>
                                    ))}
                                </div>
                            </motion.div>
                        )}

                        {/* Members & Settings side-by-side row */}
                        <div className="grid md:grid-cols-2 gap-6 items-start animate-in fade-in duration-300">
                            {/* Members List */}
                            <div className="rounded-2xl glass p-4 space-y-3 shadow-sm">
                                <h3 className="font-bold text-foreground text-xs uppercase tracking-wider text-muted-foreground flex items-center justify-between">
                                    <span>{t("members.title")}</span>
                                    <span className="text-[11px] text-muted-foreground/80 font-normal">{activeGroup.members?.length || 0} / 7</span>
                                </h3>
                                <div className="space-y-2.5">
                                    {activeGroup.members?.map((m) => {
                                        const isOwner = m.userId === activeGroup.ownerId;
                                        return (
                                            <div key={m.userId} className="flex items-center justify-between gap-3 text-xs">
                                                <div className="flex items-center gap-2.5 min-w-0">
                                                    <div className="h-6 w-6 rounded-full bg-gradient-to-tr from-primary to-accent flex items-center justify-center text-[10px] font-semibold text-primary-foreground shadow-sm shrink-0">
                                                        {initialOf(m.username)}
                                                    </div>
                                                    <span className="text-foreground font-medium truncate flex items-center gap-1.5">
                                                        {m.username} 
                                                        {m.userId === user?.id && <span className="text-[9px] text-muted-foreground font-normal">{t("members.you")}</span>}
                                                        {isOwner && <Crown className="h-2.5 w-2.5 text-amber-500 fill-amber-500/20" />}
                                                    </span>
                                                </div>
                                                
                                                {/* Owner can kick other users */}
                                                {activeGroup.ownerId === user.id && m.userId !== user.id && (
                                                    <button
                                                        onClick={() => handleKickMember(m.userId, m.username)}
                                                        className="text-muted-foreground hover:text-destructive transition-colors"
                                                        title={t("members.kick")}
                                                        aria-label={t("members.kick")}
                                                    >
                                                        <UserMinus className="h-3.5 w-3.5" />
                                                    </button>
                                                )}
                                            </div>
                                        );
                                    })}
                                </div>
                            </div>

                            {/* Connection Tools / Group Settings */}
                            <div className="rounded-2xl glass p-4 space-y-3 shadow-sm">
                                <h3 className="font-bold text-foreground text-xs uppercase tracking-wider text-muted-foreground">
                                    {t("settings.title")}
                                </h3>
                                
                                {/* Invite code */}
                                <div className="space-y-1">
                                    <label className="text-[9px] text-muted-foreground uppercase font-bold tracking-wider">{t("settings.inviteCode")}</label>
                                    <div className="bg-secondary/40 border border-border rounded-xl p-2 flex items-center justify-between gap-3">
                                        <span className="text-[11px] font-mono text-foreground truncate select-all">{activeGroup.groupKey}</span>
                                        <button 
                                            onClick={copyInviteCode}
                                            aria-label={copied ? t("settings.copied") : t("settings.copy")}
                                            className="h-6 w-6 rounded-lg bg-card border border-border flex items-center justify-center hover:bg-secondary text-foreground shrink-0 transition-colors"
                                        >
                                            {copied ? <Check className="h-3 w-3 text-green-500" /> : <Copy className="h-3 w-3" />}
                                        </button>
                                    </div>
                                </div>

                                {/* Invite by Username (Owner Only) */}
                                {activeGroup.ownerId === user.id && (
                                    <div className="border-t border-border pt-3 space-y-1.5">
                                        <label className="text-[9px] text-muted-foreground uppercase font-bold tracking-wider block">{t("settings.inviteUsername")}</label>
                                        <form onSubmit={handleInviteUser} className="flex gap-2">
                                            <input
                                                type="text"
                                                value={inviteUsername}
                                                onChange={(e) => setInviteUsername(e.target.value)}
                                                placeholder={t("settings.usernamePlaceholder")}
                                                className="flex-1 h-8 px-2.5 rounded-lg border border-border bg-background text-foreground text-xs focus:outline-none focus:border-primary"
                                            />
                                            <button
                                                type="submit"
                                                disabled={isInviting || !inviteUsername.trim()}
                                                className="h-8 px-3.5 bg-primary text-primary-foreground font-semibold rounded-lg text-xs flex items-center justify-center gap-1 hover:opacity-90 disabled:opacity-50 shrink-0"
                                            >
                                                {isInviting ? <Loader2 className="h-3 w-3 animate-spin" /> : <Plus className="h-3 w-3" />}
                                                {t("settings.invite")}
                                            </button>
                                        </form>
                                    </div>
                                )}

                                {/* Leave group button */}
                                <div className="border-t border-border pt-3">
                                    <button
                                        onClick={handleLeaveGroup}
                                        className="w-full h-8 rounded-xl border border-destructive/20 hover:border-destructive/40 bg-destructive/10 text-destructive text-xs font-semibold flex items-center justify-center gap-1.5 transition-colors"
                                    >
                                        <LogOut className="h-3 w-3" />
                                        {activeGroup.ownerId === user.id ? t('settings.dissolveLeave') : t('settings.leave')}
                                    </button>
                                </div>
                            </div>
                        </div>

                        {/* Watchlist full-width section */}
                        <div className="space-y-6 animate-in fade-in duration-300">
                            <div className="flex flex-col sm:flex-row sm:items-start justify-between gap-4 border-b border-border pb-3">
                                {activeTab === 'recommendations' ? (
                                    <div className="space-y-1">
                                        <h3 className="font-bold text-foreground text-lg flex items-center gap-2">
                                            <EmojiIcon emoji="✨" className="w-5 h-5" /> {t("recs.title")}
                                        </h3>
                                        <p className="text-xs text-muted-foreground">
                                            {t("recs.subtitle")}
                                        </p>
                                    </div>
                                ) : (
                                    <h3 className="font-bold text-foreground text-lg flex items-center gap-2 mt-1">
                                        <Film className="h-5 w-5 text-primary" />
                                        {t("watchlistTitle")}
                                    </h3>
                                )}
                                
                                {/* Tabs */}
                                <div className="flex bg-secondary/50 rounded-xl p-1 w-fit items-center flex-wrap gap-1">
                                    {TABS.map((tab) => {
                                        const isRecs = tab === 'recommendations';
                                        return (
                                            <button
                                                key={tab}
                                                onClick={() => setActiveTab(tab)}
                                                className={`px-4 py-1.5 rounded-lg text-xs font-semibold transition-all flex items-center gap-1 ${
                                                    activeTab === tab 
                                                        ? isRecs
                                                            ? 'bg-neon text-primary-foreground shadow-neon'
                                                            : 'bg-card text-foreground shadow-sm' 
                                                        : isRecs
                                                            ? 'text-primary hover:text-primary/80 border border-primary/20 hover:border-primary/40 bg-primary/5 hover:bg-primary/10 ml-0.5'
                                                            : 'text-muted-foreground hover:text-foreground'
                                                }`}
                                            >
                                                {isRecs && <EmojiIcon emoji="✨" className="w-3.5 h-3.5" />}
                                                {t(`tabs.${tab}`)}
                                            </button>
                                        );
                                    })}
                                </div>
                            </div>

                            {activeTab === 'recommendations' ? (
                                isRecsLoading ? (
                                    <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
                                        <div className="mb-6 flex items-center justify-center gap-2">
                                            <Loader2 className="h-5 w-5 animate-spin text-primary"/>
                                            <span className="text-muted-foreground font-medium">{t("recs.loading")}</span>
                                        </div>
                                        <div className="grid grid-cols-2 gap-4 sm:grid-cols-5 md:grid-cols-5 lg:grid-cols-5 xl:gap-6">
                                            {[1, 2, 3, 4, 5].map(i => (
                                                <div key={i} className="aspect-[2/3] animate-pulse rounded-xl bg-card border border-border"/>
                                            ))}
                                        </div>
                                    </div>
                                ) : recsError && groupRecommendations.length === 0 ? (
                                    <div className="rounded-3xl border border-dashed border-border bg-card/25 p-16 text-center max-w-2xl mx-auto">
                                        <EmojiIcon emoji="🌟" className="text-3xl mb-3 block mx-auto"/>
                                        <h3 className="text-lg font-semibold text-foreground mb-1">{t("recs.heading")}</h3>
                                        <p className="text-sm text-muted-foreground">{recsError}</p>
                                    </div>
                                ) : groupRecommendations.length === 0 ? (
                                    <div className="rounded-3xl border border-dashed border-border bg-card/25 p-16 text-center max-w-2xl mx-auto">
                                        <Tv className="mx-auto h-12 w-12 text-muted-foreground/45 mb-3" />
                                        <p className="text-muted-foreground font-semibold">{t("recs.noneTitle")}</p>
                                        <p className="text-xs text-muted-foreground mt-1">{t("recs.noneBody")}</p>
                                    </div>
                                ) : (
                                    <div className="space-y-12">
                                        {groupRecommendations.map((group, groupIndex) => (
                                            <motion.div
                                                key={groupIndex}
                                                initial={{opacity: 0, y: 20}}
                                                animate={{opacity: 1, y: 0}}
                                                transition={{delay: groupIndex * 0.1}}
                                            >
                                                <h3 className="text-lg font-semibold text-foreground mb-4 pl-2 border-l-4 border-primary/50">
                                                    {recommendationReason(t, group)}
                                                </h3>
                                                <div
                                                    className="grid grid-cols-2 gap-4 sm:grid-cols-5 md:grid-cols-5 lg:grid-cols-5 xl:gap-6">
                                                    {group.movies.map((movie, movieIndex) => (
                                                        <motion.div
                                                            key={movie.id || movie.imdb_id || movieIndex}
                                                            initial={{opacity: 0, scale: 0.95}}
                                                            animate={{opacity: 1, scale: 1}}
                                                            transition={{delay: (groupIndex * 0.1) + (movieIndex * 0.05)}}
                                                        >
                                                            <MovieCard movie={movie} onSelect={handleMovieSelect}/>
                                                        </motion.div>
                                                    ))}
                                                </div>
                                            </motion.div>
                                        ))}
                                    </div>
                                )
                            ) : filteredMovies.length === 0 ? (
                                <div className="rounded-3xl border border-dashed border-border bg-card/25 p-16 text-center">
                                    <Tv className="mx-auto h-12 w-12 text-muted-foreground/45 mb-3" />
                                    <p className="text-muted-foreground font-semibold">{t("empty.title")}</p>
                                    <p className="text-xs text-muted-foreground mt-1">{t("empty.body", {tab: t(`tabs.${activeTab}`)})}</p>
                                </div>
                            ) : (
                                <>
                                    <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:gap-6">
                                        {paginatedMovies.map((movie, index) => {
                                            const adderMember = activeGroup.members?.find(m => m.userId === movie.addedByUserId);
                                            const isYou = movie.addedByUserId === user.id;
                                            const adderName = isYou ? t('movie.you') : (adderMember?.username || t('movie.unknown'));

                                            return (
                                                <motion.div 
                                                    key={movie.id || movie.imdbId}
                                                    layout
                                                    initial={{ opacity: 0, scale: 0.9 }}
                                                    animate={{ opacity: 1, scale: 1 }}
                                                    transition={{ delay: index * 0.03 }}
                                                    className="group relative"
                                                >
                                                    <div className="cursor-pointer overflow-hidden rounded-xl glass transition-all hover:border-primary/30 relative">
                                                        <div className="relative aspect-[2/3] overflow-hidden" onClick={() => handleMovieSelect(movie)}>
                                                            {movie.poster && movie.poster !== "N/A" && movie.poster !== "" ? (
                                                                 <img src={movie.poster} alt={movie.title} loading="lazy" className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105" />
                                                            ) : (
                                                                <div className="flex h-full w-full items-center justify-center bg-secondary">
                                                                    <Film className="h-16 w-16 text-muted-foreground" />
                                                                </div>
                                                            )}
                                                            
                                                            {/* Delete Movie Button */}
                                                            <button
                                                                onClick={(e) => {
                                                                    e.stopPropagation();
                                                                    handleRemoveMovie(movie.imdbId, movie.title);
                                                                }}
                                                                className="absolute right-3 top-3 flex h-8 w-8 items-center justify-center rounded-full bg-black/60 text-white opacity-0 backdrop-blur-sm transition-all hover:bg-destructive/80 group-hover:opacity-100 group-focus-within:opacity-100 z-10"
                                                                title={t("movie.delete")}
                                                                aria-label={t('movie.remove', {title: movie.title || t('movie.film')})}
                                                            >
                                                                <Trash2 className="h-4 w-4" />
                                                            </button>

                                                            {/* OMDb Rating Badge */}
                                                            {movie.imdbRating && movie.imdbRating !== 0 && movie.imdbRating !== "N/A" && (
                                                                <div className="absolute bottom-2 left-2 flex items-center gap-1 rounded-md bg-background/80 px-2 py-0.5 text-xs font-semibold backdrop-blur-sm z-10">
                                                                    <Star className="h-3 w-3 fill-yellow-400 text-yellow-400" />
                                                                    {movie.imdbRating}
                                                                </div>
                                                            )}

                                                            {/* Award Icon Badge */}
                                                            {movie.awards && movie.awards !== "N/A" && (
                                                                <div className="absolute bottom-2 right-2 z-10">
                                                                    {/\b(win|wins|won)\b/i.test(movie.awards) ? (
                                                                        <div title={movie.awards} className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80 backdrop-blur-sm">
                                                                            <Award className="h-4 w-4 text-yellow-500 fill-yellow-500/20" />
                                                                        </div>
                                                                    ) : /\b(nomination|nominated|nominations)\b/i.test(movie.awards) ? (
                                                                        <div title={movie.awards} className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80 backdrop-blur-sm">
                                                                            <Award className="h-4 w-4 text-slate-300 fill-slate-300/20" />
                                                                        </div>
                                                                    ) : null}
                                                                </div>
                                                            )}
                                                        </div>

                                                        <div className="space-y-2.5 p-3 relative">
                                                            <div className="space-y-2" onClick={() => handleMovieSelect(movie)}>
                                                                <div className="space-y-1">
                                                                    <h3 className="line-clamp-2 text-sm font-semibold text-foreground"><button type="button" className="text-left">{movie.title || t('movie.untitled')}</button></h3>
                                                                    {movie.year && <p className="text-xs text-muted-foreground">{movie.year}</p>}
                                                                </div>
                                                                
                                                                {/* Added by user Badge */}
                                                                <div className="flex flex-wrap gap-1">
                                                                    <span className={`inline-flex items-center text-[10px] font-semibold py-0.5 px-2 rounded-md ${
                                                                        isYou 
                                                                            ? 'bg-primary/20 text-primary border border-primary/30' 
                                                                            : 'bg-accent/20 text-accent border border-accent/30'
                                                                    }`}>
                                                                        {t("movie.addedBy", {name: adderName})}
                                                                    </span>
                                                                </div>
                                                            </div>

                                                            {/* Watch status toggle */}
                                                            <button
                                                                className={`flex w-full items-center justify-center gap-1.5 rounded-lg border py-2 text-xs font-semibold transition-all ${
                                                                    movie.watchStatus === 'WATCHED'
                                                                        ? 'border-green-500/30 bg-green-600/20 text-green-400 hover:bg-green-600/30'
                                                                        : 'border-primary/30 bg-primary/20 text-primary hover:bg-primary/30'
                                                                }`}
                                                                onClick={(e) => {
                                                                    e.stopPropagation();
                                                                    handleToggleWatchStatus(movie);
                                                                }}
                                                            >
                                                                <Eye className="h-3.5 w-3.5" />
                                                                {movie.watchStatus === 'WATCHED' ? t('movie.watched') : t('movie.markWatched')}
                                                            </button>

                                                            {/* Rating */}
                                                            {movie.watchStatus === 'WATCHED' && (
                                                                <div className="space-y-1.5 border-t border-border pt-1.5" onClick={(e) => e.stopPropagation()}>
                                                                    <div className="flex items-center justify-between gap-1">
                                                                        <span className="text-[10px] text-muted-foreground">{t("ratings.mine")}</span>
                                                                        <StarRating 
                                                                            rating={movie.myRating} 
                                                                            onChange={(r) => handleRateMovie(movie, r)} 
                                                                            disabled={false} 
                                                                        />
                                                                    </div>
                                                                    <RatingDetailsDropdown ratings={movie.ratings} />
                                                                    <SealedRating film={{imdbId: movie.imdbId, title: movie.title}} sealed={sealed}/>
                                                                </div>
                                                            )}
                                                        </div>
                                                    </div>
                                                </motion.div>
                                            );
                                        })}
                                    </div>

                                    {/* Pagination */}
                                    {totalPages > 1 && (
                                        <Pagination 
                                            currentPage={currentPage} 
                                            totalPages={totalPages} 
                                            onPageChange={setCurrentPage} 
                                        />
                                    )}
                                </>
                            )}
                        </div>
                    </div>
                ) : (
                    /* Setup Screen: User has no group yet */
                    <div className="max-w-4xl mx-auto mt-8 space-y-8 animate-in fade-in duration-300">
                        {/* Invitations received by the user */}
                        {invitations && invitations.length > 0 && (
                            <div className="bg-card border border-primary/20 rounded-3xl p-6 shadow-md">
                                <h2 className="text-lg font-bold text-foreground mb-4 flex items-center gap-2">
                                    <EmojiIcon emoji="✉️" className="w-5 h-5" /> {t("invitations.title")}
                                </h2>
                                <div className="space-y-3">
                                    {invitations.map((invite) => (
                                        <div key={invite.id} className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 p-4 rounded-2xl bg-secondary/30 border border-border">
                                            <div>
                                                <p className="font-semibold text-foreground text-sm">{invite.groupName}</p>
                                                <p className="text-xs text-muted-foreground">{t("invitations.invitedBy", {username: invite.username})}</p>
                                            </div>
                                            <div className="flex gap-2">
                                                <button
                                                    onClick={() => handleAcceptInvitation(invite.id)}
                                                    className="px-4 py-2 bg-primary text-primary-foreground font-semibold rounded-xl text-xs hover:opacity-90 transition-opacity"
                                                >
                                                    {t("invitations.accept")}
                                                </button>
                                                <button
                                                    onClick={() => handleDeclineInvitation(invite.id)}
                                                    className="px-4 py-2 border border-border bg-background text-foreground font-semibold rounded-xl text-xs hover:bg-secondary transition-colors"
                                                >
                                                    {t("invitations.decline")}
                                                </button>
                                            </div>
                                        </div>
                                    ))}
                                </div>
                            </div>
                        )}

                        <div className="grid md:grid-cols-2 gap-8">
                        <motion.div 
                            initial={{ opacity: 0, x: -20 }}
                            animate={{ opacity: 1, x: 0 }}
                            className="rounded-3xl glass p-8 flex flex-col justify-between shadow-md relative overflow-hidden group hover:border-primary/40 transition-colors"
                        >
                            <div>
                                <div className="h-12 w-12 rounded-xl bg-primary/10 text-primary flex items-center justify-center mb-6">
                                    <Plus className="h-6 w-6 animate-pulse" />
                                </div>
                                <h2 className="text-2xl font-bold text-foreground mb-2">{t("create.title")}</h2>
                                <p className="text-sm text-muted-foreground mb-6 leading-relaxed">
                                    {t("create.body")}
                                </p>
                            </div>
                            <form onSubmit={handleCreateGroup} className="space-y-4">
                                <input
                                    type="text"
                                    value={newGroupName}
                                    onChange={(e) => setNewGroupName(e.target.value)}
                                    placeholder={t("create.placeholder")}
                                    className="w-full h-11 px-4 rounded-xl border border-border bg-background text-foreground focus:outline-none focus:border-primary text-sm transition-colors"
                                    required
                                />
                                <button 
                                    type="submit" 
                                    disabled={isCreating || !newGroupName.trim()}
                                    className="w-full h-11 bg-primary text-primary-foreground font-semibold rounded-xl flex items-center justify-center gap-2 hover:opacity-90 transition-opacity disabled:opacity-50"
                                >
                                    {isCreating ? <Loader2 className="h-4 w-4 animate-spin" /> : <Plus className="h-4 w-4" />}
                                    {t("create.submit")}
                                </button>
                            </form>
                        </motion.div>

                        <motion.div 
                            initial={{ opacity: 0, x: 20 }}
                            animate={{ opacity: 1, x: 0 }}
                            className="rounded-3xl glass p-8 flex flex-col justify-between shadow-md relative overflow-hidden group hover:border-accent/40 transition-colors"
                        >
                            <div>
                                <div className="h-12 w-12 rounded-xl bg-accent/10 text-accent flex items-center justify-center mb-6">
                                    <Users className="h-6 w-6 animate-pulse" />
                                </div>
                                <h2 className="text-2xl font-bold text-foreground mb-2">{t("join.title")}</h2>
                                <p className="text-sm text-muted-foreground mb-6 leading-relaxed">
                                    {t("join.body")}
                                </p>
                            </div>
                            <form onSubmit={handleJoinGroup} className="space-y-4">
                                <input
                                    type="text"
                                    value={joinGroupKey}
                                    onChange={(e) => setJoinGroupKey(e.target.value)}
                                    placeholder={t("join.placeholder")}
                                    className="w-full h-11 px-4 rounded-xl border border-border bg-background text-foreground focus:outline-none focus:border-primary text-sm transition-colors"
                                    required
                                />
                                <button 
                                    type="submit" 
                                    disabled={isJoining || !joinGroupKey.trim()}
                                    className="w-full h-11 bg-neon text-primary-foreground shadow-neon font-semibold rounded-xl flex items-center justify-center gap-2 hover:opacity-90 transition-opacity disabled:opacity-50"
                                >
                                    {isJoining ? <Loader2 className="h-4 w-4 animate-spin" /> : <Tv className="h-4 w-4" />}
                                    {t("join.submit")}
                                </button>
                            </form>
                        </motion.div>
                    </div>
                </div>
            )}

            </div>
            
            {(() => {
                const activeId = selectedMovie ? (selectedMovie.imdbId || selectedMovie.imdb_id || selectedMovie.imdbID || selectedMovie.id) : null;
                const currentIdx = activeId ? paginatedMovies.findIndex(m => (m.imdbId || m.imdb_id || m.imdbID || m.id) === activeId) : -1;
                const handleNext = currentIdx >= 0 && currentIdx < paginatedMovies.length - 1 ? () => setSelectedMovie(toDetailsMovie(paginatedMovies[currentIdx + 1])) : undefined;
                const handlePrevious = currentIdx > 0 ? () => setSelectedMovie(toDetailsMovie(paginatedMovies[currentIdx - 1])) : undefined;

                return (
                    <MovieDetails 
                        movie={selectedMovie} 
                        isOpen={isDetailsOpen} 
                        onClose={() => setIsDetailsOpen(false)}
                        onNext={handleNext}
                        onPrevious={handlePrevious}
                    />
                );
            })()}

            {/* Custom Confirmation Modal */}
            <AnimatePresence>
                {confirmModal.isOpen && (
                    <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
                        {/* Backdrop */}
                        <motion.div 
                            initial={{ opacity: 0 }}
                            animate={{ opacity: 1 }}
                            exit={{ opacity: 0 }}
                            onClick={() => setConfirmModal(prev => ({ ...prev, isOpen: false }))}
                            className="absolute inset-0 bg-black/75 backdrop-blur-sm"
                        />
                        
                        {/* Content Panel */}
                        <motion.div
                            ref={confirmDialogRef}
                            role="alertdialog"
                            aria-modal="true"
                            aria-labelledby="group-confirm-title"
                            tabIndex={-1}
                            initial={{ opacity: 0, scale: 0.95, y: 15 }}
                            animate={{ opacity: 1, scale: 1, y: 0 }}
                            exit={{ opacity: 0, scale: 0.95, y: 15 }}
                            className="relative w-full max-w-sm overflow-hidden rounded-3xl border border-border bg-card/95 p-6 shadow-2xl backdrop-blur-md z-10 flex flex-col items-center text-center space-y-4"
                        >
                            <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-destructive/15 text-destructive">
                                <ShieldAlert className="h-6 w-6" />
                            </div>
                            
                            <div className="space-y-1">
                                <h2 id="group-confirm-title" className="text-lg font-bold text-foreground">
                                    {confirmModal.title}
                                </h2>
                                <p className="text-xs text-muted-foreground leading-relaxed px-1">
                                    {confirmModal.message}
                                </p>
                            </div>
                            
                            <div className="flex w-full gap-3 pt-2">
                                <button
                                    onClick={() => setConfirmModal(prev => ({ ...prev, isOpen: false }))}
                                    className="flex-1 rounded-xl border border-border bg-secondary/30 py-2.5 text-xs font-semibold text-foreground transition-all hover:bg-secondary/60"
                                >
                                    {t("common:actions.cancel")}
                                </button>
                                <button
                                    onClick={() => {
                                        confirmModal.onConfirm();
                                        setConfirmModal(prev => ({ ...prev, isOpen: false }));
                                    }}
                                    className={`flex-1 rounded-xl py-2.5 text-xs font-semibold text-white transition-all hover:opacity-90 ${
                                        confirmModal.confirmVariant === 'destructive' 
                                            ? 'bg-destructive shadow-lg shadow-destructive/25' 
                                            : 'bg-primary shadow-lg shadow-primary/25'
                                    }`}
                                >
                                    {confirmModal.confirmText}
                                </button>
                            </div>
                        </motion.div>
                    </div>
                )}
            </AnimatePresence>
        </div>
    );
}
