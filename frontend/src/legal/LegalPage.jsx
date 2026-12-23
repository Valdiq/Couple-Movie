import React, {useMemo} from "react";
import ReactMarkdown from "react-markdown";
import {motion} from "framer-motion";
import {useQuery} from "@tanstack/react-query";
import {useTranslation} from "react-i18next";
import {currentLanguage} from "@/i18n";
import {subscriptionService} from "@/services/subscriptionService";
import {LAST_UPDATED, legalValues, loadTexts} from "./documents";

const slug = (children) => String(Array.isArray(children) ? children.join("") : children)
    .toLowerCase().replace(/[^\p{L}\p{N}]+/gu, "-").replace(/^-|-$/g, "");

const headings = (markdown) => [...markdown.matchAll(/^## (.+)$/gm)].map((m) => ({text: m[1], id: slug(m[1])}));

const link = "text-primary underline underline-offset-2 hover:text-primary/80 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded-sm";

const newTab = {target: "_blank", rel: "noopener noreferrer"};

const components = {
    h2: ({children}) => (
        <h2 id={slug(children)} className="mt-10 scroll-mt-24 text-xl font-bold text-foreground">{children}</h2>),
    p: ({children}) => <p className="mt-3 leading-relaxed text-muted-foreground">{children}</p>,
    ul: ({children}) => <ul className="mt-3 list-disc space-y-1.5 pl-6 text-muted-foreground">{children}</ul>,
    strong: ({children}) => <strong className="font-semibold text-foreground">{children}</strong>,
    code: ({children}) => <code className="rounded bg-secondary px-1.5 py-0.5 text-sm text-foreground">{children}</code>,
    a: ({href, children}) => (
        <a href={href} className={link} {...(href.startsWith("mailto:") ? {} : newTab)}>
            {children}
        </a>),
};

/** One legal document (P7.1), in the interface language; English while a language has no text. */
export default function LegalPage({doc}) {
    const {t} = useTranslation("legal");
    const language = currentLanguage();
    const {data: loaded} = useQuery({
        queryKey: ["legal-texts", language], queryFn: () => loadTexts(language), staleTime: Infinity,
    });
    const {data: limits} = useQuery({
        queryKey: ["plans"], queryFn: subscriptionService.getPlans, enabled: doc === "terms", staleTime: 5 * 60_000,
    });
    const markdown = useMemo(
        () => (loaded ? loaded.texts[doc](legalValues(loaded.language, limits)) : ""), [loaded, doc, limits]);
    const toc = useMemo(() => headings(markdown), [markdown]);
    const date = new Intl.DateTimeFormat(language, {dateStyle: "long"}).format(new Date(`${LAST_UPDATED}T12:00:00Z`));

    return (
        <div className="min-h-screen px-4 py-12 sm:py-16">
            <motion.article initial={{opacity: 0, y: 12}} animate={{opacity: 1, y: 0}}
                            transition={{duration: 0.25, ease: "easeOut"}}
                            aria-labelledby="legal-title" className="mx-auto max-w-3xl">
                <h1 id="legal-title" className="text-3xl font-bold text-foreground sm:text-4xl">
                    {t(`pages.${doc}`)}
                </h1>
                <p className="mt-2 text-sm text-muted-foreground">{t("lastUpdated", {date})}</p>

                <nav aria-label={t("onThisPage")} className="mt-8 rounded-2xl panel p-5">
                    <h2 className="text-sm font-semibold uppercase tracking-wide text-muted-foreground">{t("onThisPage")}</h2>
                    <ul className="mt-3 grid gap-1.5 text-sm sm:grid-cols-2">
                        {toc.map((h) => (
                            <li key={h.id}><a href={`#${h.id}`} className={link}>{h.text}</a></li>
                        ))}
                    </ul>
                </nav>

                <div lang={loaded?.language} className="mt-4 rounded-2xl panel px-5 pb-6 pt-1 sm:px-8">
                    <ReactMarkdown components={components}>{markdown}</ReactMarkdown>
                </div>

            </motion.article>
        </div>
    );
}
