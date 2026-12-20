import React, {useMemo} from "react";
import {Link} from "react-router-dom";
import ReactMarkdown from "react-markdown";
import {motion} from "framer-motion";
import {useQuery} from "@tanstack/react-query";
import {useTranslation} from "react-i18next";
import {FileWarning} from "lucide-react";
import {currentLanguage} from "@/i18n";
import {subscriptionService} from "@/services/subscriptionService";
import {DOCUMENTS, LAST_UPDATED} from "./documents";
import {LEGAL_PAGES} from "./links";

const slug = (children) => String(Array.isArray(children) ? children.join("") : children)
    .toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");

const headings = (markdown) => [...markdown.matchAll(/^## (.+)$/gm)].map((m) => ({text: m[1], id: slug(m[1])}));

const link = "text-primary underline underline-offset-2 hover:text-primary/80 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded-sm";

const components = {
    h2: ({children}) => (
        <h2 id={slug(children)} className="mt-10 scroll-mt-24 text-xl font-bold text-foreground">{children}</h2>),
    p: ({children}) => <p className="mt-3 leading-relaxed text-muted-foreground">{children}</p>,
    ul: ({children}) => <ul className="mt-3 list-disc space-y-1.5 pl-6 text-muted-foreground">{children}</ul>,
    strong: ({children}) => <strong className="font-semibold text-foreground">{children}</strong>,
    code: ({children}) => <code className="rounded bg-secondary px-1.5 py-0.5 text-sm text-foreground">{children}</code>,
    a: ({href, children}) => <a href={href} target="_blank" rel="noopener noreferrer" className={link}>{children}</a>,
};

/**
 * IMP-13 (P7.1): one draft legal document. The text is English everywhere (the binding version); the page chrome is
 * translated, and other languages say so above the text.
 */
export default function LegalPage({doc}) {
    const {t} = useTranslation("legal");
    const english = currentLanguage() === "en";
    const {data: limits} = useQuery({
        queryKey: ["plans"], queryFn: subscriptionService.getPlans, enabled: doc === "terms", staleTime: 5 * 60_000,
    });
    const markdown = useMemo(() => DOCUMENTS[doc](limits), [doc, limits]);
    const toc = useMemo(() => headings(markdown), [markdown]);
    const date = new Intl.DateTimeFormat(currentLanguage(), {dateStyle: "long"}).format(new Date(`${LAST_UPDATED}T12:00:00Z`));

    return (
        <div className="min-h-screen px-4 py-12 sm:py-16">
            <motion.article initial={{opacity: 0, y: 12}} animate={{opacity: 1, y: 0}}
                            transition={{duration: 0.25, ease: "easeOut"}}
                            aria-labelledby="legal-title" className="mx-auto max-w-3xl">
                <h1 id="legal-title" className="text-3xl font-extrabold tracking-tight text-foreground sm:text-4xl">
                    {t(`pages.${doc}`)}
                </h1>
                <p className="mt-2 text-sm text-muted-foreground">{t("lastUpdated", {date})}</p>

                <div role="note" className="mt-6 flex gap-3 rounded-2xl border border-amber-400/30 bg-amber-400/10 p-4 text-sm text-foreground">
                    <FileWarning className="mt-0.5 h-5 w-5 shrink-0 text-amber-300" aria-hidden="true"/>
                    <p>{t("draft")}</p>
                </div>
                {!english && (
                    <p role="note" className="mt-3 rounded-2xl glass p-4 text-sm text-muted-foreground">{t("englishOnly")}</p>
                )}

                <nav aria-label={t("onThisPage")} className="mt-8 rounded-2xl glass p-5">
                    <h2 className="text-sm font-semibold uppercase tracking-wide text-muted-foreground">{t("onThisPage")}</h2>
                    <ul className="mt-3 grid gap-1.5 text-sm sm:grid-cols-2">
                        {toc.map((h) => (
                            <li key={h.id}><a href={`#${h.id}`} className={link}>{h.text}</a></li>
                        ))}
                    </ul>
                </nav>

                <div lang="en" className="mt-2">
                    <ReactMarkdown components={components}>{markdown}</ReactMarkdown>
                </div>

                <nav aria-label={t("footer.label")} className="mt-12 flex flex-wrap gap-x-5 gap-y-2 border-t border-white/[0.06] pt-6 text-sm">
                    {LEGAL_PAGES.filter((p) => p.doc !== doc).map((p) => (
                        <Link key={p.doc} to={p.path} className={link}>{t(`pages.${p.doc}`)}</Link>
                    ))}
                </nav>
            </motion.article>
        </div>
    );
}
