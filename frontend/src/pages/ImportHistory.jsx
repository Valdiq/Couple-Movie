import React, {useState} from "react";
import {motion} from "framer-motion";
import {AlertCircle, CheckCircle2, FileUp, HelpCircle, Loader2, SearchX, Upload} from "lucide-react";
import {Trans, useTranslation} from "react-i18next";
import {Link} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {useAuth} from "@/lib/AuthContext";
import {importService} from "@/services/importService";
import {pricingUrl} from "@/lib/planPrompt";

// F-04: import ratings, watched films and the watchlist from a Letterboxd or IMDb export.
// Step 1 uploads the file for a preview, step 2 lets the user pick ambiguous films and confirm, step 3 shows the result.

const card = "rounded-2xl panel p-5";
const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-5 py-2.5 font-semibold text-primary-foreground transition-opacity hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl glass px-5 py-2.5 font-medium text-foreground transition-colors hover:bg-white/10";

function Stat({value, label, tone = "text-foreground"}) {
    return (
        <div className="rounded-xl glass p-4 text-center">
            <p className={`text-3xl font-bold ${tone}`}>{value}</p>
            <p className="mt-1 text-xs text-muted-foreground">{label}</p>
        </div>
    );
}

function filmLabel(title, year) {
    return year ? `${title} (${year})` : title;
}

function FilmLine({entry}) {
    const {t} = useTranslation('import');
    return (
        <li className="flex flex-wrap items-baseline justify-between gap-2 border-b border-border/50 py-2 text-sm last:border-0">
            <span className="text-foreground">{filmLabel(entry.matchedTitle || entry.title, entry.matchedYear || entry.year)}</span>
            <span className="text-xs text-muted-foreground">
                {entry.rating != null ? t('preview.rating', {value: entry.rating})
                    : entry.watched ? t('preview.watched') : t('preview.watchlist')}
            </span>
        </li>
    );
}

function errorText(error, t) {
    return error?.response?.data?.message || t('error');
}

export default function ImportHistory() {
    const {t} = useTranslation('import');
    const {user, isLoading, refreshUser} = useAuth();
    const [file, setFile] = useState(null);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);
    const [preview, setPreview] = useState(null);
    const [choices, setChoices] = useState({});
    const [result, setResult] = useState(null);

    if (isLoading) {
        return <div className="flex min-h-screen items-center justify-center"><Loader2
            className="h-8 w-8 animate-spin text-primary" aria-hidden="true"/></div>;
    }

    if (!user) {
        return (
            <div className="flex min-h-screen items-center justify-center">
                <div className="text-center">
                    <h1 className="mb-4 text-2xl font-bold text-foreground">{t("loginPrompt")}</h1>
                    <a href="/login" className={primaryButton}>{t("common:actions.logIn")}</a>
                </div>
            </div>
        );
    }

    const reset = () => {
        setFile(null);
        setPreview(null);
        setChoices({});
        setResult(null);
        setError(null);
    };

    const check = async (e) => {
        e.preventDefault();
        if (!file) return;
        setBusy(true);
        setError(null);
        try {
            const data = await importService.preview(file);
            const picks = {};
            (data.ambiguous || []).forEach((a) => {
                picks[a.id] = a.suggested || '';
            });
            setChoices(picks);
            setPreview(data);
        } catch (err) {
            setError(errorText(err, t));
        }
        setBusy(false);
    };

    const confirm = async () => {
        setBusy(true);
        setError(null);
        try {
            setResult(await importService.confirm(preview.id, choices));
            refreshUser(); // the imported films are favorites now
        } catch (err) {
            setError(errorText(err, t));
        }
        setBusy(false);
    };

    const totals = preview?.totals;
    const plan = preview?.plan;

    return (
        <div className="min-h-screen pb-8">
            <div className="mx-auto max-w-3xl px-4 py-8 sm:px-6 lg:px-8">
                <motion.div initial={{opacity: 0, y: 12}} animate={{opacity: 1, y: 0}}
                            transition={{duration: 0.25, ease: "easeOut"}} className="mb-8 text-center">
                    <h1 className="mb-3 text-4xl font-bold sm:text-5xl">
                        <Trans t={t} i18nKey="title" components={{em: <span className="text-primary"/>}}/>
                    </h1>
                    <p className="mt-2 text-muted-foreground">{t("subtitle")}</p>
                </motion.div>

                {error && (
                    <div role="alert"
                         className="mb-6 flex items-start gap-3 rounded-xl border border-destructive/40 bg-destructive/10 p-4 text-sm text-foreground">
                        <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-destructive" aria-hidden="true"/>
                        <span>{error}</span>
                    </div>
                )}

                {!preview && (
                    <motion.div initial={{opacity: 0, y: 12}} animate={{opacity: 1, y: 0}}
                                transition={{duration: 0.25, ease: "easeOut", delay: 0.05}} className="space-y-4">
                        <div className="grid gap-4 sm:grid-cols-2">
                            <section className={card}>
                                <h2 className="mb-2 font-semibold text-foreground">{t("how.letterboxdTitle")}</h2>
                                <p className="text-sm text-muted-foreground">{t("how.letterboxdSteps")}</p>
                            </section>
                            <section className={card}>
                                <h2 className="mb-2 font-semibold text-foreground">{t("how.imdbTitle")}</h2>
                                <p className="text-sm text-muted-foreground">{t("how.imdbSteps")}</p>
                            </section>
                        </div>
                        <form onSubmit={check} className={card}>
                            <label htmlFor="import-file" className="mb-2 block font-semibold text-foreground">
                                {t("file.label")}
                            </label>
                            <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
                                <input id="import-file" type="file" accept=".csv,.zip,text/csv,application/zip"
                                       aria-describedby="import-file-hint"
                                       onChange={(e) => setFile(e.target.files?.[0] || null)}
                                       className="block w-full cursor-pointer text-sm text-muted-foreground file:mr-3 file:cursor-pointer file:rounded-lg file:border-0 file:bg-secondary file:px-4 file:py-2 file:font-medium file:text-foreground"/>
                                <button type="submit" disabled={!file || busy} className={primaryButton}>
                                    {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>
                                        : <Upload className="h-4 w-4" aria-hidden="true"/>}
                                    {busy ? t("actions.checking") : t("actions.preview")}
                                </button>
                            </div>
                            <p id="import-file-hint" className="mt-2 text-xs text-muted-foreground">{t("file.hint")}</p>
                        </form>
                    </motion.div>
                )}

                {preview && !result && (
                    <motion.div initial={{opacity: 0, y: 12}} animate={{opacity: 1, y: 0}}
                                transition={{duration: 0.25, ease: "easeOut"}} className="space-y-6">
                        <section aria-labelledby="import-found">
                            <h2 id="import-found" className="mb-3 text-xl font-bold text-foreground">{t("preview.heading")}</h2>
                            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                                <Stat value={totals.matched} label={t("preview.matched")} tone="text-green-400"/>
                                <Stat value={totals.ambiguous} label={t("preview.ambiguous")} tone="text-primary"/>
                                <Stat value={totals.notFound} label={t("preview.notFound")}/>
                                <Stat value={totals.alreadyInList} label={t("preview.already")}/>
                            </div>
                            {totals.invalid > 0 && (
                                <p className="mt-2 text-xs text-muted-foreground">{t("preview.invalid", {rows: totals.invalid})}</p>
                            )}
                        </section>

                        <div className={`${card} text-sm text-foreground`} role="note">
                            {plan.favoritesLimit == null ? t("preview.unlimited")
                                : plan.room > 0 ? t("preview.limitFree", {limit: plan.favoritesLimit, room: plan.room})
                                    : t("preview.limitFull", {limit: plan.favoritesLimit})}
                            {plan.favoritesLimit != null && (
                                <Link to={pricingUrl("FAVORITES")}
                                      className="ml-2 font-semibold text-primary underline-offset-4 hover:underline">
                                    {t("actions.upgrade")}
                                </Link>
                            )}
                        </div>

                        {preview.ambiguous.length > 0 && (
                            <section aria-labelledby="import-pick" className="space-y-3">
                                <h2 id="import-pick" className="flex items-center gap-2 text-lg font-semibold text-foreground">
                                    <HelpCircle className="h-5 w-5 text-primary" aria-hidden="true"/>
                                    {t("preview.ambiguous")}
                                </h2>
                                <p className="text-sm text-muted-foreground">{t("preview.ambiguousHint")}</p>
                                {preview.ambiguous.map((entry) => (
                                    <fieldset key={entry.id} className={card}>
                                        <legend className="px-1 text-sm font-semibold text-foreground">
                                            {filmLabel(entry.title, entry.year)}
                                        </legend>
                                        <div className="mt-1 space-y-1">
                                            {entry.options.map((o) => (
                                                <label key={o.imdbId}
                                                       className="flex cursor-pointer items-center gap-3 rounded-lg px-2 py-1.5 text-sm hover:bg-secondary">
                                                    <input type="radio" name={`pick-${entry.id}`} value={o.imdbId}
                                                           checked={choices[entry.id] === o.imdbId}
                                                           onChange={() => setChoices((c) => ({...c, [entry.id]: o.imdbId}))}
                                                           className="h-4 w-4 accent-primary"/>
                                                    <span className="text-foreground">{filmLabel(o.title, o.year)}</span>
                                                </label>
                                            ))}
                                            <label
                                                className="flex cursor-pointer items-center gap-3 rounded-lg px-2 py-1.5 text-sm hover:bg-secondary">
                                                <input type="radio" name={`pick-${entry.id}`} value=""
                                                       checked={!choices[entry.id]}
                                                       onChange={() => setChoices((c) => ({...c, [entry.id]: ''}))}
                                                       className="h-4 w-4 accent-primary"/>
                                                <span className="text-muted-foreground">{t("preview.skip")}</span>
                                            </label>
                                        </div>
                                    </fieldset>
                                ))}
                            </section>
                        )}

                        {preview.matched.length > 0 && (
                            <details className={card}>
                                <summary className="cursor-pointer font-medium text-foreground">{t("preview.showMatched")}</summary>
                                {preview.matched.length < totals.matched && (
                                    <p className="mt-2 text-xs text-muted-foreground">
                                        {t("preview.sample", {shown: preview.matched.length, total: totals.matched})}
                                    </p>
                                )}
                                <ul className="mt-2">{preview.matched.map((e) => <FilmLine key={e.id} entry={e}/>)}</ul>
                            </details>
                        )}

                        {preview.notFound.length > 0 && (
                            <details className={card}>
                                <summary className="flex cursor-pointer items-center gap-2 font-medium text-foreground">
                                    <SearchX className="h-4 w-4 text-muted-foreground" aria-hidden="true"/>
                                    {t("preview.showNotFound")}
                                </summary>
                                {preview.notFound.length < totals.notFound && (
                                    <p className="mt-2 text-xs text-muted-foreground">
                                        {t("preview.sample", {shown: preview.notFound.length, total: totals.notFound})}
                                    </p>
                                )}
                                <ul className="mt-2">{preview.notFound.map((e) => <FilmLine key={e.id} entry={e}/>)}</ul>
                            </details>
                        )}

                        <div className="flex flex-col gap-3 sm:flex-row sm:justify-end">
                            <button type="button" onClick={reset} className={secondaryButton}>{t("actions.startOver")}</button>
                            <button type="button" onClick={confirm} disabled={busy} className={primaryButton}>
                                {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>
                                    : <FileUp className="h-4 w-4" aria-hidden="true"/>}
                                {busy ? t("actions.importing") : t("actions.confirm")}
                            </button>
                        </div>
                    </motion.div>
                )}

                {result && (
                    <motion.section initial={{opacity: 0, y: 12}} animate={{opacity: 1, y: 0}}
                                    transition={{duration: 0.25, ease: "easeOut"}} className="space-y-5"
                                    aria-labelledby="import-done" role="status">
                        <h2 id="import-done" className="flex items-center gap-2 text-xl font-bold text-foreground">
                            <CheckCircle2 className="h-6 w-6 text-green-400" aria-hidden="true"/>
                            {t("done.heading")}
                        </h2>
                        <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
                            <Stat value={result.added} label={t("done.added")} tone="text-green-400"/>
                            <Stat value={result.updated} label={t("done.updated")} tone="text-primary"/>
                            <Stat value={result.unchanged} label={t("done.unchanged")}/>
                            <Stat value={result.skippedByLimit} label={t("done.skipped")}/>
                            <Stat value={result.notImported} label={t("done.notImported")}/>
                        </div>
                        {result.skippedByLimit > 0 && (
                            <div className={`${card} text-sm`}>
                                <p className="text-foreground">{t("done.limitNote", {limit: result.favoritesLimit})}</p>
                                {result.skippedTitles?.length > 0 && (
                                    <ul className="mt-2 list-inside list-disc text-muted-foreground">
                                        {result.skippedTitles.map((title, i) => <li key={`${i}-${title}`}>{title}</li>)}
                                    </ul>
                                )}
                            </div>
                        )}
                        {result.notImported > 0 && <p className="text-sm text-muted-foreground">{t("done.notImportedNote")}</p>}
                        <p className="text-sm text-muted-foreground">{t("done.aiNote")}</p>
                        <div className="flex flex-col gap-3 sm:flex-row">
                            <Link to={createPageUrl("Favorites")} className={primaryButton}>{t("actions.toFavorites")}</Link>
                            <button type="button" onClick={reset} className={secondaryButton}>{t("actions.another")}</button>
                        </div>
                    </motion.section>
                )}
            </div>
        </div>
    );
}
