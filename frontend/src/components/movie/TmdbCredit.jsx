import React from "react";
import {useTranslation} from "react-i18next";

// F-13: TMDB attribution for translated text. The not-endorsed notice lives in the Credits section of the Terms page (R-25).
const TMDB_URL = "https://www.themoviedb.org/";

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
