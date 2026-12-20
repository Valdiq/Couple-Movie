import React from "react";
import {useTranslation} from "react-i18next";

// F-13: TMDB attribution. Trending lists and translated titles, plots and taglines come from TMDB, whose terms ask
// apps to credit it and say they are not endorsed by it.
const TMDB_URL = "https://www.themoviedb.org/";
const TMDB_SITE = "themoviedb.org";

/** Site-wide notice, shown in the page footer. */
export function TmdbNotice() {
    const {t} = useTranslation();
    return (
        <p className="text-xs text-muted-foreground">
            {t("tmdb.notice")}{" "}
            <a href={TMDB_URL} target="_blank" rel="noopener noreferrer"
               className="underline underline-offset-2 hover:text-foreground cursor-pointer">{TMDB_SITE}</a>
        </p>
    );
}

/** Under a film's plot: credits TMDB for translated text, or marks a machine translation. Nothing for English data. */
export function TranslationCredit({source}) {
    const {t} = useTranslation("movie");
    if (source === "TMDB") {
        return (
            <p className="text-xs text-muted-foreground">
                {t("details.translationTmdb")}{" "}
                <a href={TMDB_URL} target="_blank" rel="noopener noreferrer"
                   className="underline underline-offset-2 hover:text-foreground cursor-pointer">TMDB</a>
            </p>
        );
    }
    if (source === "AI") {
        return <p className="text-xs text-muted-foreground">{t("details.translationAi")}</p>;
    }
    return null;
}
