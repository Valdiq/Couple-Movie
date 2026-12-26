import React, {useState, useEffect, useCallback, useRef} from "react";
import {motion, AnimatePresence} from "framer-motion";
import {Search as SearchIcon, SlidersHorizontal, Loader2, ChevronDown, Flame, Popcorn} from "lucide-react";
import debounce from "lodash/debounce";
import {Input} from "@/components/ui/input";
import {Button} from "@/components/ui/button";
import {Badge} from "@/components/ui/badge";
import {Movie} from "@/entities/Movie";
import MovieCard from "../components/movie/MovieCard";
import MovieDetails from "../components/movie/MovieDetails";
import Pagination from "../components/ui/Pagination";
import Poster from "@/components/ui/Poster";
import {ActiveFilterChips, FilterSections, FilterSheet, useIsDesktop} from "@/components/search/SearchFilters";
import ServerUnreachable from "@/components/ui/ServerUnreachable";
import HangingTicket from "@/components/ui/HangingTicket";
import {useToast} from "@/components/ui/use-toast";
import {useAuth} from "@/lib/AuthContext";
import {meUpgraded} from "@/lib/plan";
import {Trans, useTranslation} from "react-i18next";
import {genreNames} from "@/lib/filmText";
import {isPlanLimit} from "@/lib/planPrompt";
import {isServerUnreachable} from "@/lib/publicRoutes";
import {useTrending} from "@/components/movie/useTrending";

const ITEMS_PER_PAGE = 20;

// F-10: films, series or both. "all" sends no type, so the API answers as before.
const typeParam = (type) => (type === "all" ? undefined : type);
const ofType = (list, type) => type === "all" ? list
    : list.filter(m => ((m.type || "movie").toLowerCase() === "series") === (type === "series"));

export default function Search() {
    const {t} = useTranslation("search");
    const {user, refreshUser} = useAuth();
    const {toast} = useToast();
    const [searchQuery, setSearchQuery] = useState("");
    const [movies, setMovies] = useState([]);
    const [filteredMovies, setFilteredMovies] = useState([]);
    const [selectedGenres, setSelectedGenres] = useState([]);
    const [selectedEmotions, setSelectedEmotions] = useState([]);
    const [showAwardedOnly, setShowAwardedOnly] = useState(false);
    const [contentType, setContentType] = useState("all");
    const [selectedMovie, setSelectedMovie] = useState(null);
    const [isDetailsOpen, setIsDetailsOpen] = useState(false);
    const [isLoading, setIsLoading] = useState(false);
    const [isSearching, setIsSearching] = useState(false);
    const [currentPage, setCurrentPage] = useState(1);
    const [totalHits, setTotalHits] = useState(0);
    const [showFilters, setShowFilters] = useState(false);
    const [isAiMode, setIsAiMode] = useState(false);

    const [hasSearched, setHasSearched] = useState(false);
    // What to repeat when the server did not answer; null while everything works.
    const [retry, setRetry] = useState(null);
    // Only the newest request may fill the page: a slow answer to an earlier one must not replace it.
    const request = useRef(0);
    // The AI search the results on screen belong to; null when they come from a title search or the filters.
    const aiResults = useRef(null);
    // A new search drops the genre, mood and award filters; the filter effect must not list anything then.
    const keepResults = useRef(false);

    const [searchSuggestions, setSearchSuggestions] = useState([]);
    const [showSuggestions, setShowSuggestions] = useState(false);
    const [isSuggesting, setIsSuggesting] = useState(false);
    const suggestionsRef = useRef(null);
    // The text the open suggestions belong to; null once a search has started, so a late answer does not cover the results.
    const suggestFor = useRef(null);
    const resultsRef = useRef(null);
    const isDesktop = useIsDesktop();

    const scrollToResults = () => {
        const reduce = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
        resultsRef.current?.scrollIntoView?.({block: "start", behavior: reduce ? "auto" : "smooth"});
    };

    const hasServerFilters = selectedGenres.length > 0 || selectedEmotions.length > 0 || showAwardedOnly;

    const showFailure = (error, again, fallback) => {
        // Nothing on the page means no answer, not an empty one.
        setHasSearched(filteredMovies.length > 0);
        if (isPlanLimit(error.response?.data)) return; // PlanPrompt shows the offer
        console.error(error);
        const message = error.response?.data?.message || error.response?.data?.error;
        if (isServerUnreachable(error) && !message) {
            setFilteredMovies([]);
            setTotalHits(0);
            setRetry(() => again);
            return;
        }
        toast({title: t("failedTitle"), description: message || fallback, variant: "destructive"});
    };

    useEffect(() => {
        if (keepResults.current) {
            keepResults.current = false;
            return;
        }
        if (hasServerFilters || (contentType !== "all" && movies.length === 0 && !isAiMode && !aiResults.current)) {
            // A type alone with nothing searched lists the most voted films or series.
            setHasSearched(true);
            fetchFilters(selectedGenres, selectedEmotions, 1, showAwardedOnly);
        } else if (aiResults.current) {
            // Searching again would use up the daily allowance, so the type narrows the films already here.
            const list = ofType(aiResults.current.movies, contentType);
            setFilteredMovies(list);
            setTotalHits(contentType === "all" ? aiResults.current.totalHits : list.length);
            setCurrentPage(contentType === "all" ? aiResults.current.page : 1);
            return;
        } else {
            if (!isSearching) {
                // A filter request may still be on its way.
                request.current += 1;
                setIsLoading(false);
                setRetry(null);
            }
            const list = ofType(movies, contentType);
            if (movies.length === 0) setHasSearched(false); // nothing was searched: back to the start page
            setFilteredMovies(list.slice(0, ITEMS_PER_PAGE));
            setTotalHits(list.length);
        }
        setCurrentPage(1);
    }, [selectedGenres, selectedEmotions, showAwardedOnly, contentType]);

    const fetchFilters = async (genres, emotions, page = 1, awarded = false) => {
        const mine = ++request.current;
        setIsLoading(true);
        setRetry(null);
        try {
            const {
                movies: pageMovies,
                totalHits: hits
            } = await Movie.filter(genres, emotions, page - 1, ITEMS_PER_PAGE, awarded, typeParam(contentType));
            if (mine !== request.current) return;
            aiResults.current = null;
            setFilteredMovies(pageMovies);
            setTotalHits(hits);
        } catch (error) {
            if (mine === request.current) showFailure(error, () => fetchFilters(genres, emotions, page, awarded), t("failed"));
        } finally {
            if (mine === request.current) setIsLoading(false);
        }
    };

    const loadAiPage = async (query, page, type) => {
        const mine = ++request.current;
        const {movies: pageMovies, totalHits: hits} = await Movie.aiSearch(query, page - 1, ITEMS_PER_PAGE, type);
        if (mine !== request.current) return;
        aiResults.current = {query, type, page, movies: pageMovies, totalHits: hits};
        setMovies([]);
        setFilteredMovies(pageMovies);
        setTotalHits(hits);
    };

    const closeSuggestions = () => {
        suggestFor.current = null;
        setSearchSuggestions([]);
        setShowSuggestions(false);
    };

    const search = async (query) => {
        setIsSearching(true);
        setRetry(null);
        const mine = request.current + 1; // the number the request below gets
        try {
            if (isAiMode) {
                await loadAiPage(query, 1, typeParam(contentType));
            } else {
                request.current = mine;
                const results = await Movie.search(query);
                if (mine !== request.current) return;
                aiResults.current = null;
                setMovies(results);
                const list = ofType(results, contentType);
                setTotalHits(list.length);
                setFilteredMovies(list.slice(0, ITEMS_PER_PAGE));
            }
        } catch (error) {
            if (mine === request.current) showFailure(error, () => search(query), t("failed"));
        } finally {
            setIsSearching(false);
            if (isAiMode) refreshUser?.();
        }
    };

    const handleSearch = async (e) => {
        e.preventDefault();
        closeSuggestions();
        setCurrentPage(1);
        setRetry(null);
        // The search looks through all films, so filters picked before it must not stay marked as active.
        if (hasServerFilters) {
            keepResults.current = true;
            setSelectedGenres([]);
            setSelectedEmotions([]);
            setShowAwardedOnly(false);
        }
        const query = searchQuery.trim();
        if (!query || (isAiMode && !user)) {
            // Nothing typed: back to the start page. AI search needs an account, so a visitor is asked to log in.
            request.current += 1;
            aiResults.current = null;
            setIsLoading(false);
            setMovies([]);
            setFilteredMovies([]);
            setTotalHits(0);
            setHasSearched(Boolean(query));
            return;
        }
        setIsLoading(false);
        setHasSearched(true);
        await search(query);
    };

    const handlePageChange = async (page) => {
        setCurrentPage(page);
        setRetry(null);
        if (hasServerFilters || (contentType !== "all" && movies.length === 0 && !aiResults.current)) {
            await fetchFilters(selectedGenres, selectedEmotions, page, showAwardedOnly);
        } else if (aiResults.current) {
            const {query, type} = aiResults.current;
            setIsLoading(true);
            try {
                await loadAiPage(query, page, type);
            } catch (error) {
                showFailure(error, () => handlePageChange(page), t("pageFailed"));
            } finally {
                setIsLoading(false);
                refreshUser?.();
            }
        } else {
            const startIndex = (page - 1) * ITEMS_PER_PAGE;
            setFilteredMovies(ofType(movies, contentType).slice(startIndex, startIndex + ITEMS_PER_PAGE));
        }
    };

    const fetchSuggestions = useCallback(
        debounce(async (query) => {
            if (suggestFor.current !== query) return;
            if (!query.trim()) {
                setSearchSuggestions([]);
                setShowSuggestions(false);
                setIsSuggesting(false);
                return;
            }
            setIsSuggesting(true);
            try {
                const results = await Movie.autocomplete(query.trim(), 5);
                if (suggestFor.current !== query) return;
                setSearchSuggestions(results);
                if (results.length > 0) {
                    setShowSuggestions(true);
                } else {
                    setShowSuggestions(false);
                }
            } catch (error) {
                console.error("Failed to fetch suggestions", error);
            } finally {
                setIsSuggesting(false);
            }
        }, 300),
        []
    );

    const toggleAiMode = () => {
        closeSuggestions();
        if (filteredMovies.length === 0) setHasSearched(false);
        setIsAiMode(!isAiMode);
    };

    const handleSuggestionClick = (suggestion) => {
        setShowSuggestions(false);
        handleMovieSelect(suggestion);
    };

    const filters = {genres: selectedGenres, emotions: selectedEmotions, awarded: showAwardedOnly, type: contentType};
    const changeFilters = (change) => {
        if (change.genres) setSelectedGenres(change.genres);
        if (change.emotions) setSelectedEmotions(change.emotions);
        if ("awarded" in change) setShowAwardedOnly(change.awarded);
        if (change.type) setContentType(change.type);
    };

    const clearFilters = () => {
        setSelectedGenres([]);
        setSelectedEmotions([]);
        setShowAwardedOnly(false);
        setContentType("all");
    };

    const handleMovieSelect = (movie) => {
        setSelectedMovie({...movie, imdb_rating: movie.imdb_rating || null});
        setIsDetailsOpen(true);
    };

    useEffect(() => {
        const handleClickOutside = (event) => {
            if (suggestionsRef.current && !suggestionsRef.current.contains(event.target)) {
                setShowSuggestions(false);
            }
        };
        document.addEventListener("mousedown", handleClickOutside);
        return () => document.removeEventListener("mousedown", handleClickOutside);
    }, []);

    const totalPages = Math.ceil(totalHits / ITEMS_PER_PAGE);
    const activeFiltersCount = selectedGenres.length + selectedEmotions.length + (showAwardedOnly ? 1 : 0)
        + (contentType !== "all" ? 1 : 0);

    // Before the first search the page shows what is trending (phones have no Trending tab).
    const showTrending = !hasSearched && !isLoading && !isSearching && filteredMovies.length === 0;
    const {data: trending} = useTrending();
    const listed = showTrending ? trending || [] : filteredMovies;

    const activeId = selectedMovie ? (selectedMovie.imdbId || selectedMovie.imdb_id || selectedMovie.imdbID || selectedMovie.id) : null;
    const currentIdx = activeId ? listed.findIndex(m => (m.imdbId || m.imdb_id || m.imdbID || m.id) === activeId) : -1;
    const handleNext = currentIdx >= 0 && currentIdx < listed.length - 1 ? () => handleMovieSelect(listed[currentIdx + 1]) : undefined;
    const handlePrevious = currentIdx > 0 ? () => handleMovieSelect(listed[currentIdx - 1]) : undefined;

    return (
        <div className="min-h-screen pb-8">
            <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
                <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} className="mb-10 text-center">
                    <h1 className="mb-3 text-4xl font-bold sm:text-5xl">
                        <Trans t={t} i18nKey="title" components={{em: <span className="text-primary"/>}}/>
                    </h1>
                    <p className="mx-auto max-w-2xl text-muted-foreground">
                        {t("subtitle")}
                    </p>
                </motion.div>

                <div className="space-y-6">
                    <motion.form onSubmit={handleSearch} initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}}
                                 transition={{delay: 0.1}}
                                 className="mx-auto flex max-w-2xl gap-2 z-40 relative"
                    >
                        <div className="relative flex-1" ref={suggestionsRef}>
                            <SearchIcon
                                className="pointer-events-none absolute left-4 top-1/2 z-10 h-5 w-5 -translate-y-1/2 text-muted-foreground" aria-hidden="true"/>
                            <Input
                                value={searchQuery}
                                onChange={(e) => {
                                    setSearchQuery(e.target.value);
                                    if (isAiMode) return; // a description, not a title
                                    suggestFor.current = e.target.value;
                                    fetchSuggestions(e.target.value);
                                    setShowSuggestions(true);
                                }}
                                onKeyDown={(e) => {
                                    if (e.key === "Escape") closeSuggestions();
                                }}
                                onFocus={() => {
                                    if (searchSuggestions.length > 0) setShowSuggestions(true);
                                }}
                                placeholder={t("placeholder")}
                                aria-label={t("placeholder")}
                                className="h-12 w-full rounded-xl glass pl-12 text-foreground placeholder:text-muted-foreground focus:border-primary"
                            />

                            <AnimatePresence>
                                {showSuggestions && searchSuggestions.length > 0 && (
                                    <motion.div
                                        initial={{opacity: 0, y: -10}}
                                        animate={{opacity: 1, y: 0}}
                                        exit={{opacity: 0, y: -10}}
                                        transition={{duration: 0.15}}
                                        className="absolute left-0 right-0 top-[calc(100%+8px)] z-50 overflow-hidden rounded-xl border border-border bg-popover shadow-xl"
                                    >
                                        <ul>
                                            {searchSuggestions.map((suggestion, index) => (
                                                <li key={suggestion.id || index}>
                                                    <button
                                                        type="button"
                                                        onClick={() => handleSuggestionClick(suggestion)}
                                                        className="flex w-full items-center gap-3 px-4 py-3 text-left transition-colors hover:bg-secondary/80 focus:bg-secondary/80 focus:outline-none"
                                                    >
                                                        <Poster src={suggestion.poster} imdbId={suggestion.id} className="h-10 w-7 shrink-0 rounded shadow-sm"/>
                                                        <div className="flex flex-col flex-1 truncate">
                                                            <span
                                                                className="truncate font-medium text-foreground">{suggestion.title}</span>
                                                            <div
                                                                className="flex items-center gap-2 text-xs text-muted-foreground">
                                                                {suggestion.year && <span>{suggestion.year}</span>}
                                                                {suggestion.genre && (
                                                                    <>
                                                                        <span
                                                                            className="h-1 w-1 rounded-full bg-border"/>
                                                                        <span
                                                                            className="truncate">{genreNames(t, suggestion.genre)[0]}</span>
                                                                    </>
                                                                )}
                                                            </div>
                                                        </div>
                                                        {suggestion.imdb_rating && suggestion.imdb_rating !== "N/A" && (
                                                            <Badge variant="secondary"
                                                                   className="ml-2 font-mono text-xs">⭐ {suggestion.imdb_rating}</Badge>
                                                        )}
                                                    </button>
                                                </li>
                                            ))}
                                        </ul>
                                    </motion.div>
                                )}
                            </AnimatePresence>
                        </div>
                        <Button type="submit" disabled={isSearching} aria-label={t("submit")}
                                className="h-12 rounded-xl bg-primary text-primary-foreground shadow-ticket gap-2"
                        >
                            {isSearching ? <Loader2 className="h-5 w-5 animate-spin"/> :
                                <SearchIcon className="h-5 w-5"/>}
                            <span className="hidden sm:inline">{isSearching ? t("searching") : t("submit")}</span>
                        </Button>
                    </motion.form>

                    <motion.div initial={{opacity: 0}} animate={{opacity: 1}} transition={{delay: 0.15}}
                                className="mx-auto flex max-w-2xl items-center justify-end pr-2 -mt-4 z-30 relative">
                        <label
                            title={t("ai.hint")}
                            className="flex items-center gap-2 text-sm text-muted-foreground cursor-pointer hover:text-foreground transition-colors group">
                            <span className="text-xl group-hover:scale-110 transition-transform">✨</span>
                            <span className="font-medium">
                                {user && !meUpgraded(user)
                                    ? t("ai.labelLeft", {count: Math.max(0, (user.entitlements?.free?.aiSearchPerDay ?? 3) - (user.aiSearchPromptsToday || 0))})
                                    : t("ai.label")}
                            </span>
                            <button type="button" onClick={toggleAiMode} role="switch" aria-checked={isAiMode}
                                    aria-label={t("ai.label")}
                                    className={`relative inline-flex h-5 w-9 items-center rounded-full transition-colors focus:outline-none ${isAiMode ? 'bg-primary shadow-ticket' : 'bg-secondary'}`}>
                                <span
                                    className={`inline-block h-3 w-3 transform rounded-full bg-white transition-transform ${isAiMode ? 'translate-x-5' : 'translate-x-1'}`}/>
                            </button>
                        </label>
                    </motion.div>

                    <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} transition={{delay: 0.2}}
                                className="flex justify-center">
                        <button type="button" onClick={() => setShowFilters(!showFilters)}
                                aria-expanded={isDesktop ? showFilters : undefined}
                                aria-controls={isDesktop ? "search-filters" : undefined}
                                aria-haspopup={isDesktop ? undefined : "dialog"}
                                className="inline-flex min-h-11 cursor-pointer items-center gap-2 rounded-xl glass px-5 text-sm font-semibold text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background"
                        >
                            <SlidersHorizontal className="h-4 w-4" aria-hidden="true"/>
                            {t("filters.title")}
                            {activeFiltersCount > 0 && (
                                <span className="rounded-full bg-primary px-2 py-0.5 text-xs font-bold text-primary-foreground">
                                    <span aria-hidden="true">{activeFiltersCount}</span>
                                    <span className="sr-only">{t("filters.selectedCount", {count: activeFiltersCount})}</span>
                                </span>
                            )}
                            {isDesktop && <ChevronDown aria-hidden="true"
                                                       className={`h-4 w-4 transition-transform motion-reduce:transition-none ${showFilters ? "rotate-180" : ""}`}/>}
                        </button>
                    </motion.div>

                    {isDesktop ? (
                        showFilters && (
                            <div id="search-filters" className="rounded-2xl panel p-5 lg:p-6">
                                <FilterSections filters={filters} onChange={changeFilters} desktop/>
                            </div>
                        )
                    ) : (
                        <FilterSheet open={showFilters} onOpenChange={setShowFilters} filters={filters}
                                     onChange={changeFilters} activeCount={activeFiltersCount} onClear={clearFilters}
                                     totalHits={totalHits} loading={isLoading || isSearching}
                                     onShowResults={() => {
                                         setShowFilters(false);
                                         scrollToResults();
                                     }}/>
                    )}

                    <div ref={resultsRef} tabIndex={-1}
                         className="scroll-mt-list space-y-4 focus:outline-none">
                        <ActiveFilterChips filters={filters} onChange={changeFilters} onClear={clearFilters}/>
                        {!(isLoading || isSearching) && filteredMovies.length > 0 && (
                            <p className="text-sm text-muted-foreground" aria-live="polite">
                                {t("results", {count: totalHits})}{totalPages > 1 ? ` · ${t("common:pagination.pageOf", {page: currentPage, total: totalPages})}` : ''}
                            </p>
                        )}
                        {(isLoading || isSearching) && (
                            <p className="text-sm text-muted-foreground" aria-live="polite">{t("common:status.loading")}</p>
                        )}
                    </div>

                    {(isLoading || isSearching) && (
                        <div className="film-grid">
                            {Array(10).fill(0).map((_, i) => (
                                <div key={i}
                                     className="aspect-[2/3] animate-pulse rounded-xl bg-card border border-border"/>
                            ))}
                        </div>
                    )}

                    {!(isLoading || isSearching) && (
                        <AnimatePresence>
                            <motion.div initial={{opacity: 0}} animate={{opacity: 1}}
                                        className="film-grid"
                            >
                                {filteredMovies.map((movie, index) => (
                                    <div key={`${movie.id || movie.imdb_id || 'movie'}-${index}`}>
                                        <MovieCard movie={movie} index={index} onSelect={handleMovieSelect}/>
                                    </div>
                                ))}
                            </motion.div>
                        </AnimatePresence>
                    )}

                    {showTrending && trending?.length > 0 && (
                        <section aria-labelledby="search-trending-title">
                            <h2 id="search-trending-title" className="mb-2 flex items-center gap-2 text-2xl font-bold text-foreground">
                                <Flame className="h-5 w-5 text-lamp" aria-hidden="true"/>{t("trending")}
                            </h2>
                            <div className="film-grid">
                                {trending.map((movie, index) => (
                                    <div key={movie.id}>
                                        <MovieCard movie={movie} index={index} onSelect={handleMovieSelect}/>
                                    </div>
                                ))}
                            </div>
                        </section>
                    )}

                    {!(isLoading || isSearching) && filteredMovies.length > 0 && (
                        <Pagination currentPage={currentPage} totalPages={totalPages} onPageChange={handlePageChange} topRef={resultsRef}/>
                    )}

                    {retry && !(isLoading || isSearching) && <ServerUnreachable fullScreen={false} onRetry={retry}/>}

                    {!(isLoading || isSearching) && !retry && filteredMovies.length === 0 && hasSearched && (
                        <motion.div initial={{opacity: 0}} animate={{opacity: 1}} className="py-2 text-center sm:py-16">
                            {isAiMode && !user ? (
                                <>
                                    <h2 className="mb-4 text-2xl font-bold text-foreground">{t("ai.loginPrompt")}</h2>
                                    <Button asChild size="lg"><a href="/login">{t("common:actions.logIn")}</a></Button>
                                </>
                            ) : (
                                <>
                                    <HangingTicket icon={Popcorn}/>
                                    <h2 className="mb-2 text-2xl font-bold text-foreground">{t("empty.title")}</h2>
                                    <p className="text-muted-foreground">{t("empty.line1")}<br/>{t("empty.line2")}</p>
                                </>
                            )}
                        </motion.div>
                    )}
                </div>
            </div>

            <MovieDetails movie={selectedMovie} isOpen={isDetailsOpen} onClose={() => setIsDetailsOpen(false)}
                          onNext={handleNext} onPrevious={handlePrevious}/>
        </div>
    );
}
