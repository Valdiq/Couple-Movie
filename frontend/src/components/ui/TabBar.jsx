import React from "react";
import {Link} from "react-router-dom";
import {useTranslation} from "react-i18next";
import {createPageUrl} from "@/utils";
import {cn} from "@/lib/utils";

/**
 * The main pages one thumb away on phones; everything else is in the menu. Its height is `--tab-bar` (index.css), which
 * whatever is fixed to the bottom of the screen adds to its own distance.
 *
 * @param items [{page, label, short, icon}], at most five; `short` where the label is too long for a tab
 */
export default function TabBar({items, current}) {
    const {t} = useTranslation();
    return (
        <nav aria-label={t("nav.tabs")} className="tab-bar fixed inset-x-0 bottom-0 z-40 md:hidden">
            <ul className="flex h-16 items-stretch px-1">
                {items.map(({page, label, short, icon: Icon}) => (
                    <li key={page} className="min-w-0 flex-1">
                        <Link to={createPageUrl(page)} aria-current={current === page ? "page" : undefined}
                              className={cn("flex h-full flex-col items-center justify-center gap-1 rounded-md px-0.5 text-xs font-semibold focus-visible:outline-offset-[-3px]",
                                  current === page ? "text-primary" : "text-muted-foreground")}>
                            <Icon className="h-[1.4rem] w-[1.4rem]" aria-hidden="true"/>
                            <span className="max-w-full truncate">{short || label}</span>
                        </Link>
                    </li>
                ))}
            </ul>
        </nav>
    );
}
