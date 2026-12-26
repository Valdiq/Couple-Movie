import React, {useRef, useState} from "react";
import {motion, AnimatePresence} from "framer-motion";
import {Button} from "@/components/ui/button";
import {Film, Search, X} from "lucide-react";
import {Movie} from "@/entities/Movie";
import SurpriseMe from "@/components/surprise/SurpriseMe";
import {Link} from "react-router-dom";
import {createPageUrl} from "@/utils";
import MovieCard from "../components/movie/MovieCard";
import MovieDetails from "../components/movie/MovieDetails";
import ServerUnreachable from "@/components/ui/ServerUnreachable";
import EmojiIcon from "@/components/ui/EmojiIcon";
import HangingTicket from "@/components/ui/HangingTicket";
import Pagination from "../components/ui/Pagination";
import RecommendationSection from "../components/movie/RecommendationSection";
import {useAuth} from "@/lib/AuthContext";
import {meUpgraded} from "@/lib/plan";
import {Trans, useTranslation} from "react-i18next";

const EMOTIONS = [
    {name: "Romantic", emoji: "💕"},
    {name: "Exciting", emoji: "⚡"},
    {name: "Happy", emoji: "😊"},
    {name: "Cozy", emoji: "☕"},
    {name: "Thrilling", emoji: "🎯"},
    {name: "Uplifting", emoji: "☀️"},
    {name: "Nostalgic", emoji: "🧠"},
    {name: "Mysterious", emoji: "🌙"},
    {name: "Adventurous", emoji: "🚀"},
    {name: "Emotional", emoji: "💧"},
    {name: "Passionate", emoji: "🔥"},
    {name: "Inspiring", emoji: "⭐"},
];

export default function Home() {
    const {t} = useTranslation("home");
    const {user} = useAuth();
    const [selectedEmotion, setSelectedEmotion] = useState(null);
    const [movies, setMovies] = useState([]);
    const [isLoading, setIsLoading] = useState(false);
    const [loadFailed, setLoadFailed] = useState(false);
    const [selectedMovie, setSelectedMovie] = useState(null);
    const [isDetailsOpen, setIsDetailsOpen] = useState(false);
    const [currentPage, setCurrentPage] = useState(1);
    const [totalHits, setTotalHits] = useState(0);
    const resultsTop = useRef(null);
    // Only the newest request may fill the page: a slow answer for the mood before must not replace it.
    const request = useRef(0);

    const getRecommendations = async (emotion, pageNum = 1) => {
        const mine = ++request.current;
        setIsLoading(true);
        setLoadFailed(false);
        try {
            const response = await Movie.filter([], [emotion], pageNum - 1, 20, false);
            if (mine !== request.current) return;
            setMovies(response.movies || []);
            setTotalHits(response.totalHits || 0);
        } catch (error) {
            if (mine !== request.current) return;
            setMovies([]);
            setLoadFailed(true);
        }
        setIsLoading(false);
    };

    const handleEmotionSelect = (emotion) => {
        setSelectedEmotion(emotion);
        setCurrentPage(1);
        setTotalHits(0);
        getRecommendations(emotion, 1);
    };

    const clearMood = () => {
        request.current += 1;
        setIsLoading(false);
        setLoadFailed(false);
        setSelectedEmotion(null);
        setMovies([]);
        setCurrentPage(1);
        setTotalHits(0);
    };

    const handleMovieSelect = (movie) => {
        setSelectedMovie(movie);
        setIsDetailsOpen(true);
    };

    const activeId = selectedMovie ? (selectedMovie.imdbId || selectedMovie.imdb_id || selectedMovie.imdbID || selectedMovie.id) : null;
    const currentIdx = activeId ? movies.findIndex(m => (m.imdbId || m.imdb_id || m.imdbID || m.id) === activeId) : -1;
    const handleNext = currentIdx >= 0 && currentIdx < movies.length - 1 ? () => handleMovieSelect(movies[currentIdx + 1]) : undefined;
    const handlePrevious = currentIdx > 0 ? () => handleMovieSelect(movies[currentIdx - 1]) : undefined;

    return (
        <div className="min-h-screen">
            <section className="relative overflow-hidden pb-7 pt-8 sm:pt-12">
                <div className="relative mx-auto max-w-7xl px-4 sm:px-6 lg:px-8">
                    <motion.h1
                        initial={{opacity: 0, y: 20}}
                        animate={{opacity: 1, y: 0}}
                        className="mb-2.5 text-[2.35rem] font-bold leading-[1.05] sm:text-5xl lg:text-6xl"
                    >
                        <Trans t={t} i18nKey="hero.title" components={{em: <span className="text-primary"/>}}/>
                    </motion.h1>
                    <motion.p
                        initial={{opacity: 0, y: 20}}
                        animate={{opacity: 1, y: 0}}
                        transition={{delay: 0.1}}
                        className="mb-6 max-w-2xl text-muted-foreground"
                    >
                        {t("hero.body")}
                    </motion.p>

                    <motion.div
                        initial={{opacity: 0, y: 20}}
                        animate={{opacity: 1, y: 0}}
                        transition={{delay: 0.2}}
                        className="-mx-4 mb-5 flex gap-2 overflow-x-auto px-4 py-0.5 [scrollbar-width:none] sm:mx-0 sm:flex-wrap sm:overflow-visible sm:px-0 [&::-webkit-scrollbar]:hidden"
                    >
                        {EMOTIONS.map((emotion) => (
                            <button
                                key={emotion.name}
                                onClick={() => handleEmotionSelect(emotion.name)}
                                aria-pressed={selectedEmotion === emotion.name}
                                className="ticket-chip shrink-0"
                            >
                                {t(`common:moods.${emotion.name.toLowerCase()}`)} <EmojiIcon emoji={emotion.emoji} className="ml-1"/>
                            </button>
                        ))}
                    </motion.div>

                    {user && (
                        <motion.div
                            initial={{opacity: 0, y: 20}}
                            animate={{opacity: 1, y: 0}}
                            transition={{delay: 0.3}}
                            className="flex"
                        >
                            <SurpriseMe
                                label={meUpgraded(user)
                                    ? t("surprise.button")
                                    : t("surprise.buttonLeft", {count: Math.max(0, (user.entitlements?.free?.surpriseMePerDay ?? 3) - (user.surpriseMeRollsToday || 0))})}
                                onDetails={(m) => handleMovieSelect(Movie.fromApi(m))}
                            />
                        </motion.div>
                    )}

                    {selectedEmotion && (
                        <motion.div
                            initial={{opacity: 0}}
                            animate={{opacity: 1}}
                            className="mt-4 flex items-center gap-3"
                        >
                            <Button
                                variant="outline"
                                onClick={clearMood}
                                className="rounded-xl border-border text-muted-foreground hover:text-foreground gap-2"
                            >
                                <X className="h-4 w-4"/>
                                {t("clearMood")}
                            </Button>
                        </motion.div>
                    )}
                </div>
            </section>

            {selectedEmotion && (
                <section className="mx-auto max-w-7xl px-4 pb-16 sm:px-6 lg:px-8">
                    <div ref={resultsTop} className="scroll-mt-list mb-3 flex items-center justify-between">
                        <div>
                            <h2 className="text-2xl font-bold text-foreground">
                                <Trans t={t} i18nKey="results.title" values={{mood: t(`common:moods.${selectedEmotion.toLowerCase()}`, {defaultValue: selectedEmotion})}} components={{em: <span className="text-primary"/>}}/>
                            </h2>
                            {!isLoading && movies.length > 0 && (
                                <p className="text-sm text-muted-foreground">
                                    {t("results.count", {count: totalHits > 0 ? totalHits : movies.length})}
                                </p>
                            )}
                        </div>
                    </div>

                    {isLoading && (
                        <div className="film-grid">
                            {Array(10)
                                .fill(0)
                                .map((_, i) => (
                                    <div key={i}
                                         className="aspect-[2/3] animate-pulse rounded-xl bg-card border border-border"/>
                                ))}
                        </div>
                    )}

                    {!isLoading && (
                        <AnimatePresence>
                            <motion.div
                                initial={{opacity: 0}}
                                animate={{opacity: 1}}
                                className="film-grid"
                            >
                                {movies.map((movie, index) => (
                                    <div key={`${movie.id || movie.imdb_id || 'movie'}-${index}`}>
                                        <MovieCard movie={movie} index={index} onSelect={handleMovieSelect}/>
                                    </div>
                                ))}
                            </motion.div>
                        </AnimatePresence>
                    )}

                    {totalHits > 20 && (
                        <div className="mt-8 flex justify-center pb-8 border-b-0">
                            <Pagination
                                currentPage={currentPage}
                                totalPages={Math.ceil(totalHits / 20)}
                                topRef={resultsTop}
                                onPageChange={(page) => {
                                    setCurrentPage(page);
                                    getRecommendations(selectedEmotion, page);
                                }}
                            />
                        </div>
                    )}

                    {loadFailed && (
                        <ServerUnreachable fullScreen={false} onRetry={() => getRecommendations(selectedEmotion, currentPage)}/>
                    )}

                    {!isLoading && !loadFailed && movies.length === 0 && (
                        <div className="py-16 text-center shadow-none">
                            <HangingTicket icon={Film}/>
                            <h2 className="mb-2 text-xl font-semibold text-foreground">{t("empty.title")}</h2>
                            <p className="mb-6 text-muted-foreground">
                                {t("empty.body")}
                            </p>
                            <div className="flex justify-center gap-3">
                                <Button variant="outline" onClick={clearMood}
                                        className="border-border text-muted-foreground">
                                    {t("empty.otherEmotion")}
                                </Button>
                                <Link to={createPageUrl("Search")}>
                                    <Button className="bg-primary text-primary-foreground shadow-ticket">
                                        {t("searchMovies")}
                                    </Button>
                                </Link>
                            </div>
                        </div>
                    )}
                </section>
            )}

            {user && !selectedEmotion && (
                <RecommendationSection onMovieSelect={handleMovieSelect}/>
            )}
            {!selectedEmotion && (
                <section className="mx-auto max-w-2xl px-4 pb-24 text-center">
                    <motion.div
                        initial={{opacity: 0}}
                        animate={{opacity: 1}}
                        transition={{delay: 0.5}}
                        className="rounded-2xl panel p-10"
                    >
                        <Search className="mx-auto mb-4 h-10 w-10 text-muted-foreground"/>
                        <h2 className="mb-2 text-lg font-semibold text-foreground">
                            {t("idle.title")}
                        </h2>
                        <p className="mb-6 text-sm text-muted-foreground">
                            {t("idle.body")}
                        </p>
                        <Link to={createPageUrl("Search")}>
                            <Button
                                className="bg-primary text-primary-foreground shadow-ticket rounded-xl gap-2">
                                <Search className="h-4 w-4"/>
                                {t("searchMovies")}
                            </Button>
                        </Link>
                    </motion.div>
                </section>
            )}

            <MovieDetails
                movie={selectedMovie}
                isOpen={isDetailsOpen}
                onClose={() => setIsDetailsOpen(false)}
                onNext={handleNext}
                onPrevious={handlePrevious}
            />
        </div>
    );
}
