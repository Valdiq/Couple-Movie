import React from "react";
import {Link} from "react-router-dom";
import {useTranslation} from "react-i18next";
import {LEGAL_PAGES} from "./links";

/** IMP-13: footer links to the legal pages. */
export default function LegalLinks() {
    const {t} = useTranslation("legal");
    return (
        <nav aria-label={t("footer.label")}>
            <ul className="flex flex-wrap justify-center gap-x-5 gap-y-2 text-xs text-muted-foreground">
                {LEGAL_PAGES.map((p) => (
                    <li key={p.doc}>
                        <Link to={p.path}
                              className="cursor-pointer underline-offset-2 hover:text-foreground hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded-sm">
                            {t(`pages.${p.doc}`)}
                        </Link>
                    </li>
                ))}
            </ul>
        </nav>
    );
}
