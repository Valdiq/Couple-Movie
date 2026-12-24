package vladyslav.stasyshyn.couple_movie.wrapped;

import java.time.LocalDate;
import java.util.List;

/**
 * F-08: a person's, a couple's or a group's Wrapped for one period, as a list of story cards. Locked cards (free plan, or a group
 * without the host's Group plan) carry only their type, so the preview promises them without revealing anything.
 *
 * @param status         READY, EMPTY (nothing happened in the period) or NOT_READY (the current year before Dec 1)
 * @param kind           ME, COUPLE or GROUP
 * @param availableFrom  for NOT_READY, the day it opens
 * @param availableYears the years that can be opened now, newest first
 * @param members        the viewer first; only first names (null without one), never emails or usernames
 * @param full           the plan unlocks every card; false = the short version
 * @param unlockPlan     the plan that unlocks the full version: SOLO for a person (Solo or Duo), DUO for a couple, GROUP for a group
 */
public record WrappedReport(String status, String kind, Period period, LocalDate availableFrom,
                            List<Integer> availableYears, List<Member> members, boolean full, String unlockPlan,
                            List<Card> cards) {

    /** {@code to} is inclusive; {@code year} is null for a custom (preview) range. */
    public record Period(LocalDate from, LocalDate to, Integer year) {
    }

    public record Member(String name, boolean you) {
    }

    /** {@code data} is null when {@code locked}. */
    public record Card(String type, boolean locked, Object data) {
    }

    public record FilmRef(String imdbId, String title, String poster, String year) {
    }

    /** One genre, mood or decade: how many films, and their share of all films in percent. */
    public record Share(String key, int count, int percent) {
    }

    // ------------------------------------------------------------------ card data

    /** @param minutes total runtime of the films with a known runtime ({@code timedFilms} of them) */
    public record Intro(int films, int minutes, int timedFilms, FilmRef first, FilmRef last) {
    }

    public record Ranked(List<Share> items) {
    }

    /** The film matched most often in live swipes, and the year's totals. */
    public record BestMatch(FilmRef film, int times, int matches, int sessions) {
    }

    /** @param member index into {@code members} */
    public record MemberRating(int member, double rating) {
    }

    /** The film the ratings spread the most on (sealed ratings first); {@code gap} is highest minus lowest. */
    public record Disagreement(FilmRef film, List<MemberRating> ratings, double gap, boolean sealed) {
    }

    /** {@code months} holds the last stored score of each month ("2026-03"). */
    public record Compatibility(int first, int last, int high, List<MonthScore> months) {
    }

    public record MonthScore(String month, int score) {
    }

    public record Votes(int count, List<FilmRef> winners) {
    }

    public record Nights(int held) {
    }

    /** The evening with the most film time: its date, the minutes, and the films in the order they were watched. */
    public record LongestNight(LocalDate date, int minutes, List<FilmRef> films) {
    }

    /** One member's average rating over {@code count} films. */
    public record MemberAverage(int member, double average, int count) {
    }

    /** Who rates lower and who rates higher, strictest first. */
    public record Critic(List<MemberAverage> averages) {
    }

    /** Personal: the film the person rated highest. */
    public record FavoriteFilm(FilmRef film, double rating) {
    }

    /** Personal: a director or an actor and how many of the films they made. */
    public record Name(String name, int films) {
    }

    /** Personal: the director and the actor of the most films; one of them may be null. */
    public record People(Name director, Name actor) {
    }

    /** Personal: the month with the most films ("2026-03") and the films of each of its year's months. */
    public record BusiestMonth(String month, int films, List<MonthCount> months) {
    }

    public record MonthCount(String month, int films) {
    }

    /** Personal: the average of {@code count} ratings. */
    public record OwnRating(double average, int count) {
    }

    /** Fun labels as codes ("TASTE_TWINS"); the app words them in each language. */
    public record Labels(List<String> labels) {
    }

    /** The share card. {@code bestMatch} and {@code label} are only filled in the full version. */
    public record Summary(int films, int minutes, String topGenre, FilmRef bestMatch, String label) {
    }
}
