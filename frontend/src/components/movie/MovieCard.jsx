import React, {useState} from "react";
import {useAuth} from "@/lib/AuthContext";
import {motion} from "framer-motion";
import {Star, Heart, Users, Check, Plus, Award, Tv} from "lucide-react";
import {Badge} from "@/components/ui/badge";
import {UserFavorite} from "@/entities/UserFavorite";
import {cn} from "@/lib/utils";
import EmojiIcon from "@/components/ui/EmojiIcon";
import {useTranslation} from "react-i18next";
import {runtimeText} from "@/lib/filmText";

export default function MovieCard({
                                      movie,
                                      onSelect,
                                      variant = "default",
                                      coupleStatus = null,
                                      showCoupleAdd = false,
                                      onAddToCouple = null,
                                  }) {
                                    
    const {userFavorites, addFavoriteId, removeFavoriteId, isAuthenticated} = useAuth();
    const {t} = useTranslation("movie");
    const [isLoading, setIsLoading] = useState(false);
    const [imgError, setImgError] = useState(false);

    const movieTitle = movie?.Title || movie?.title || "";
    const moviePoster = movie?.Poster || movie?.poster || "";
    const movieYear = movie?.Year || movie?.year || "";
    const movieGenre = movie?.Genre || movie?.genre || "";
    const movieImdbId = movie?.imdbID || movie?.imdb_id || movie?.id || "";
    const movieRating = movie?.imdbRating || movie?.imdb_rating || "";
    const movieRuntime = movie?.Runtime || movie?.runtime || "";
    const movieAwards = movie?.Awards || movie?.awards || "";
    const isSeries = (movie?.Type || movie?.type || "").toLowerCase() === "series";

    const canHover = typeof window !== "undefined" && Boolean(window.matchMedia?.("(hover: hover)").matches);

    const isMatch = coupleStatus?.user_you_added && coupleStatus?.partner_added;

    const isFavorite = isAuthenticated && userFavorites?.includes(movieImdbId);

    const handleFavorite = async (e) => {
        e.stopPropagation();
        setIsLoading(true);
        try {
            if (isFavorite) {
                await UserFavorite.remove(movieImdbId);
                removeFavoriteId(movieImdbId);
            } else {
                await UserFavorite.add({
                    imdb_id: movieImdbId,
                });
                addFavoriteId(movieImdbId);
            }
        } catch (error) {
            console.error("Error handling favorite:", error);
        }
        setIsLoading(false);
    };

    const handleAddToCouple = (e) => {
        e.stopPropagation();
        onAddToCouple?.(movie);
    };

    const formatGenres = (genreString) => {
        if (!genreString) return [];
        return genreString
            .split(",")
            .map((g) => g.trim())
            .slice(0, 2);
    };

    return (
        <motion.div
            initial={{opacity: 0, y: 20}}
            animate={{opacity: 1, y: 0}}
            // R-04: lift on a real hover only; touch taps open the film straight away.
            whileHover={canHover ? {y: -4} : undefined}
            transition={{duration: 0.3}}
            className={cn(
                "group relative overflow-hidden transform-gpu rounded-2xl glass shadow-glass transition-[border-color,box-shadow] duration-300 cursor-pointer hover:border-primary/40 hover:shadow-neon",
                isMatch && "ring-2 ring-accent/60 glow-pink"
            )}
            onClick={() => onSelect?.(movie)}
        >
            <div className="relative aspect-[2/3] w-full overflow-hidden transform-gpu bg-card">
                {!imgError && moviePoster && moviePoster !== "N/A" ? (
                    <img
                        src={moviePoster}
                        alt={t("posterAlt", {title: movieTitle})}
                        loading="lazy"
                        className="w-full h-full object-cover transition-transform duration-500 group-hover:scale-105"
                        onError={() => setImgError(true)}
                    />
                ) : (
                    <div
                        className="flex h-full w-full flex-col items-center justify-center bg-secondary gap-2 p-4 text-center">
                        <div className="text-5xl">
                            <EmojiIcon emoji="🍿"/>
                        </div>
                        <span className="text-sm font-medium text-muted-foreground line-clamp-2">
              {movieTitle || t("details.untitled")}
            </span>
                    </div>
                )}

                <div
                    className="absolute inset-0 bg-gradient-to-t from-card via-transparent to-transparent opacity-0 transition-opacity duration-300 group-hover:opacity-100 group-focus-within:opacity-100"/>

                <div
                    className="absolute right-2 top-2 flex flex-col gap-2 opacity-0 transition-opacity duration-300 group-hover:opacity-100 group-focus-within:opacity-100 [@media(hover:none)]:opacity-100">
                    {variant === "default" && (
                        <button
                            onClick={handleFavorite}
                            disabled={isLoading}
                            className={cn(
                                "flex h-8 w-8 items-center justify-center rounded-full border border-white/15 bg-background/70 backdrop-blur-md transition-colors hover:bg-background/90",
                                isFavorite && "bg-primary/80 text-primary-foreground"
                            )}
                            aria-label={
                                isFavorite ? t("card.removeFavorite") : t("card.addFavorite")
                            }
                        >
                            <Heart
                                className={cn("h-4 w-4", isFavorite && "fill-current")}
                            />
                        </button>
                    )}
                    {showCoupleAdd && onAddToCouple && (
                        <button
                            onClick={handleAddToCouple}
                            className="flex h-8 w-8 items-center justify-center rounded-full border border-white/15 bg-background/70 backdrop-blur-md transition-colors hover:bg-primary/80 hover:text-primary-foreground"
                            aria-label={t("card.addCouple")}
                        >
                            <Users className="h-4 w-4"/>
                        </button>
                    )}
                </div>

                {isMatch && (
                    <div className="absolute left-2 top-2">
                        <Badge variant="default"
                               className="bg-neon text-primary-foreground border-0 gap-1 text-[10px] shadow-neon">
                            <Heart className="h-3 w-3 fill-current"/>
                            {t("match")}
                        </Badge>
                    </div>
                )}

                <div className="absolute bottom-2 left-2 flex flex-col gap-1 items-start">
                    {movieRating && movieRating !== "N/A" && (
                        <div
                            className="flex items-center gap-1 rounded-md bg-background/80 px-2 py-0.5 text-xs font-semibold backdrop-blur-sm">
                            <Star className="h-3 w-3 fill-yellow-400 text-yellow-400"/>
                            {movieRating}
                        </div>
                    )}
                </div>
                {movieAwards && movieAwards !== "N/A" && (
                    <div className="absolute bottom-2 right-2">
                        {/\b(win|wins|won)\b/i.test(movieAwards) ? (
                            <div title={movieAwards}
                                 className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80 backdrop-blur-sm">
                                <Award className="h-4 w-4 text-yellow-500 fill-yellow-500/20"/>
                            </div>
                        ) : /\b(nomination|nominated|nominations)\b/i.test(movieAwards) ? (
                            <div title={movieAwards}
                                 className="flex h-7 w-7 items-center justify-center rounded-full bg-background/80 backdrop-blur-sm">
                                <Award className="h-4 w-4 text-slate-300 fill-slate-300/20"/>
                            </div>
                        ) : null}
                    </div>
                )}
            </div>

            <div className="flex flex-col gap-1.5 p-3">
                <h3 className="line-clamp-1 text-sm font-semibold text-foreground">
                    {/* The card opens on click; this button is its keyboard and screen-reader target (UX-01). */}
                    <button type="button" className="text-left">{movieTitle}</button>
                </h3>
                <p className="text-xs text-muted-foreground">
                    {movieYear}
                    {movieRuntime && movieRuntime !== "N/A" && ` · ${runtimeText(t, movieRuntime)}`}
                    {isSeries && (
                        <span className="ml-1.5 inline-flex items-center gap-1 rounded-full bg-white/[0.08] px-1.5 py-0.5 align-middle text-[10px] font-medium text-foreground">
                            <Tv className="h-3 w-3" aria-hidden="true"/>{t("details.type.series")}
                        </span>
                    )}
                </p>

                {formatGenres(movieGenre).length > 0 && (
                    <div className="flex flex-wrap gap-1 pt-1">
                        {formatGenres(movieGenre).map((genre) => (
                            <span
                                key={genre}
                                className="rounded-full border border-white/10 bg-white/[0.05] px-2 py-0.5 text-[10px] font-medium text-muted-foreground"
                            >
                {t(`common:genres.${genre}`, {defaultValue: genre})}
              </span>
                        ))}
                    </div>
                )}
                {variant === "couple" && coupleStatus && (
                    <div className="flex items-center gap-2 pt-1">
                        <div
                            className={cn(
                                "flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-medium",
                                coupleStatus.user_you_added
                                    ? "bg-primary/20 text-primary"
                                    : "bg-secondary text-muted-foreground"
                            )}
                        >
                            {coupleStatus.user_you_added ? (
                                <Check className="h-2.5 w-2.5"/>
                            ) : (
                                <Plus className="h-2.5 w-2.5"/>
                            )}
                            {t("card.you")}
                        </div>
                        <div
                            className={cn(
                                "flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-medium",
                                coupleStatus.partner_added
                                    ? "bg-accent/20 text-accent"
                                    : "bg-secondary text-muted-foreground"
                            )}
                        >
                            {coupleStatus.partner_added ? (
                                <Check className="h-2.5 w-2.5"/>
                            ) : (
                                <Plus className="h-2.5 w-2.5"/>
                            )}
                            {t("card.partner")}
                        </div>
                    </div>
                )}
            </div>
        </motion.div>
    );
}
