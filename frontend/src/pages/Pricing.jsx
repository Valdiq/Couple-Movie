import React, {useEffect, useState} from "react";
import {Link, useSearchParams} from "react-router-dom";
import {motion} from "framer-motion";
import {useQuery} from "@tanstack/react-query";
import {Check, Crown, Loader2, Minus, Plus, Sparkles, Users, X} from "lucide-react";
import {Trans, useTranslation} from "react-i18next";
import {createPageUrl} from "@/utils";
import {useAuth} from "@/lib/AuthContext";
import {currentLanguage} from "@/i18n";
import {formatPrice, groupMonthlyPrice, PRICES} from "@/lib/pricing";
import {openPlanPrompt, SOURCES} from "@/lib/planPrompt";
import {planInterestService} from "@/services/planInterestService";
import {subscriptionService} from "@/services/subscriptionService";
import {cn} from "@/lib/utils";
import LegalTrans from '@/legal/LegalTrans';

const PLANS = ["free", "solo", "duo", "group"];
const FAQ = ["searchVsChat", "duo", "soloPartner", "trial", "groups", "twoPlans", "slots", "yearly", "limits", "payments"];

/** Which plan card the signed-in user already has (Group is tracked separately: plans stack). */
function currentPlans(user) {
    const e = user?.entitlements;
    const own = user?.subscriptionPlan;
    return {
        free: own !== "SOLO" && own !== "DUO" && !e?.trialActive && !e?.coveredByPartnerDuo,
        solo: own === "SOLO",
        duo: own === "DUO",
        group: Boolean(e?.groupPlanSlots),
    };
}

/**
 * Rows of the comparison table: one value per plan (Free, Solo, Duo, Group), `true`/`false` or a translated string.
 * Each plan opens only its own space (EntitlementService): a paid value outside it would be wrong.
 */
function comparison(t, l) {
    const f = l.free;
    const v = (key, opts) => t(`compare.values.${key}`, opts);
    const unlimited = t("compare.unlimited");
    // [free value, paid value] in the columns of the plans that open the section.
    const me = (free, solo, duo = solo) => [free, solo, duo, free];
    const us = (free, duo) => [free, free, duo, free];
    const friends = (free, group) => [free, free, free, group];
    const ownTaste = v("ownTaste", {n: f.surpriseMePerDay});
    const swipe = v("swipeFree", {sessions: f.liveSwipeSessionsPerWeek, cards: f.liveSwipeCardsPerSession});
    return [
        ["me", [
            ["favorites", me(v("upToFilms", {n: f.favorites}), unlimited)],
            ["aiSearch", me(v("perDay", {n: f.aiSearchPerDay}), unlimited)],
            ["surprise", me(v("perDay", {n: f.surpriseMePerDay}), unlimited)],
            ["aiChat", me(v("perWeek", {n: f.aiChatPerWeek}), v("perMonth", {n: l.solo.aiChatPerMonth}),
                v("sharedChat", {n: l.duo.aiChatPerMonth}))],
            ["taste", me(v("basicTaste"), v("fullProfile"))],
            ["wrapped", me(v("shortWrapped"), v("full"))],
        ]],
        ["us", [
            ["sharedList", us(v("upToFilms", {n: f.coupleList}), unlimited)],
            ["liveSwipe", us(swipe, v("swipeFilters"))],
            ["surpriseUs", us(ownTaste, v("bothTastes"))],
            ["match", us(v("scoreOnly"), v("coupleInsights"))],
            ["wrappedUs", us(v("shortWrapped"), v("full"))],
            ["sealed", us(false, true)],
            ["nights", us(false, true)],
        ]],
        ["group", [
            ["createGroup", friends(v("joinOnly"), v("createSlots", {included: l.group.includedSlots, max: l.group.maxSlots}))],
            ["liveSwipeGroup", friends(swipe, v("swipeFilters"))],
            ["surpriseGroup", friends(ownTaste, v("everyonesTaste"))],
            ["matchGroup", friends(v("scoreOnly"), v("coupleInsights"))],
            ["wrappedGroup", friends(v("shortWrapped"), v("full"))],
            ["voting", friends(false, true)],
            ["sealed", friends(false, true)],
            ["nights", friends(false, true)],
        ]],
    ];
}

function Cell({value, t}) {
    if (value === true) {
        return <><Check className="mx-auto h-5 w-5 text-primary" aria-hidden="true"/><span className="sr-only">{t("compare.included")}</span></>;
    }
    if (value === false) {
        return <><X className="mx-auto h-5 w-5 text-muted-foreground" aria-hidden="true"/><span className="sr-only">{t("compare.notIncluded")}</span></>;
    }
    return <span>{value}</span>;
}

function SlotCalculator({limits, slots, setSlots, t, lang}) {
    const {includedSlots, maxSlots} = limits.group;
    const total = groupMonthlyPrice(slots);
    const btn = "flex h-10 w-10 cursor-pointer items-center justify-center rounded-md border border-input text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:cursor-not-allowed disabled:opacity-40";
    return (
        <section aria-labelledby="slot-calculator" className="mx-auto mt-16 max-w-xl rounded-3xl panel p-8 text-center">
            <h2 id="slot-calculator" className="mb-6 flex items-center justify-center gap-2 text-2xl font-bold text-foreground">
                <Users className="h-6 w-6 text-primary" aria-hidden="true"/>{t("calculator.title")}
            </h2>
            <div className="flex items-center justify-center gap-4">
                <button type="button" className={btn} onClick={() => setSlots(slots - 1)} disabled={slots <= includedSlots}
                        aria-label={t("calculator.fewer")} aria-controls="group-slots">
                    <Minus className="h-4 w-4" aria-hidden="true"/>
                </button>
                <div>
                    <label htmlFor="group-slots" className="sr-only">{t("calculator.people")}</label>
                    <input id="group-slots" type="range" min={includedSlots} max={maxSlots} value={slots}
                           onChange={(e) => setSlots(Number(e.target.value))}
                           className="w-40 cursor-pointer accent-primary sm:w-56"/>
                    <div className="mt-1 text-sm text-muted-foreground" aria-hidden="true">{t("calculator.peopleCount", {n: slots})}</div>
                </div>
                <button type="button" className={btn} onClick={() => setSlots(slots + 1)} disabled={slots >= maxSlots}
                        aria-label={t("calculator.more")} aria-controls="group-slots">
                    <Plus className="h-4 w-4" aria-hidden="true"/>
                </button>
            </div>
            <output htmlFor="group-slots" aria-live="polite" className="mt-6 block">
                <span className="block text-4xl font-bold text-foreground" data-testid="group-total">
                    {t("calculator.total", {price: formatPrice(total, lang)})}
                </span>
                <span className="text-sm text-muted-foreground">
                    {t("calculator.perPerson", {price: formatPrice(total / slots, lang)})}
                </span>
            </output>
            <p className="mt-4 text-sm text-muted-foreground">
                {t("calculator.range", {min: includedSlots, max: maxSlots})}
            </p>
        </section>
    );
}

export default function Pricing() {
    const {t} = useTranslation("pricing");
    const {user, refreshUser} = useAuth();
    const lang = currentLanguage();
    const [yearly, setYearly] = useState(false);
    const [slots, setSlots] = useState(PRICES.group.includedSlots);
    const [busy, setBusy] = useState(null);
    const [params] = useSearchParams();
    const from = SOURCES.includes(params.get("from")) ? params.get("from") : null;
    const [notice, setNotice] = useState(null); // {plan, kind: 'info' | 'error', text}

    const {data: limits, isLoading, isError, refetch} = useQuery({
        queryKey: ["plans"],
        queryFn: subscriptionService.getPlans,
        staleTime: 60 * 60 * 1000,
    });

    // One count per visit of the page, for signed-in people only.
    const signedIn = Boolean(user);
    useEffect(() => {
        if (signedIn) planInterestService.view(from);
    }, [signedIn, from]);

    const mine = currentPlans(user);
    const e = user?.entitlements;
    const trialAvailable = !user || e?.trialAvailable;

    const run = async (plan, action) => {
        setBusy(plan);
        setNotice(null);
        try {
            await action();
        } finally {
            setBusy(null);
        }
    };

    const checkout = (plan) => run(plan, async () => {
        try {
            const data = await subscriptionService.createCheckoutSession();
            if (data.url) window.location.href = data.url;
        } catch (err) {
            // Stripe is mocked until IMP-18: the API answers 503.
            setNotice(err.response?.status === 503
                ? {plan, kind: "info", text: t("comingSoon")}
                : {plan, kind: "error", text: err.response?.data?.message || err.response?.data?.error || t("errors.checkout")});
        }
    });

    const manage = (plan) => run(plan, async () => {
        try {
            const data = await subscriptionService.createPortalSession();
            if (data.url) window.location.href = data.url;
        } catch (err) {
            setNotice(err.response?.status === 503
                ? {plan, kind: "info", text: t("comingSoon")}
                : {plan, kind: "error", text: t("errors.portal")});
        }
    });

    const startTrial = () => run("duo", async () => {
        try {
            const result = await subscriptionService.startTrial();
            await refreshUser?.();
            const date = result?.trialEndsAt ? new Date(result.trialEndsAt).toLocaleDateString(lang) : "";
            setNotice({plan: "duo", kind: "info", text: t("trialStarted", {date})});
        } catch (err) {
            setNotice({plan: "duo", kind: "error", text: err.response?.status === 409 ? t("errors.trialUsed") : t("errors.trial")});
        }
    });

    const price = (plan) => {
        if (plan === "free") return {main: formatPrice(0, lang), unit: t("perMonth")};
        if (plan === "group") {
            return {main: formatPrice(PRICES.group.month, lang), unit: t("perMonth"),
                note: yearly ? t("monthlyOnly") : t("plans.group.slotsIncluded", {n: PRICES.group.includedSlots})};
        }
        const p = PRICES[plan];
        return yearly
            ? {main: formatPrice(p.year, lang), unit: t("perYear"), note: t("yearlyEquivalent", {price: formatPrice(Math.round(p.year / 12 * 100) / 100, lang)})}
            : {main: formatPrice(p.month, lang), unit: t("perMonth")};
    };

    const highlights = (plan) => {
        const h = (key, opts) => t(`plans.${plan}.highlights.${key}`, opts);
        const l = limits;
        switch (plan) {
            case "free":
                return [h("favorites", {n: l.free.favorites}), h("aiSearch", {n: l.free.aiSearchPerDay}),
                    h("surprise", {n: l.free.surpriseMePerDay}), h("aiChat", {n: l.free.aiChatPerWeek}),
                    h("liveSwipe", {sessions: l.free.liveSwipeSessionsPerWeek, cards: l.free.liveSwipeCardsPerSession}),
                    h("wrapped"), h("join")];
            case "solo":
                return [h("unlimited"), h("aiChat", {n: l.solo.aiChatPerMonth}), h("taste"), h("wrapped")];
            case "duo":
                return [h("both"), h("shared"), h("liveSwipe"), h("surprise"), h("aiChat", {n: l.duo.aiChatPerMonth}),
                    h("wrapped"), h("together"), h("trial", {days: l.trialDays})];
            default:
                return [h("create", {included: l.group.includedSlots, max: l.group.maxSlots}),
                    h("extra", {price: formatPrice(PRICES.group.extraSlot, lang)}), h("liveSwipe"), h("surprise"),
                    h("wrapped"), h("voting")];
        }
    };

    const primary = "flex w-full cursor-pointer items-center justify-center gap-2 rounded-xl px-3 py-3.5 text-center font-semibold transition-all focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background disabled:cursor-not-allowed disabled:opacity-50";
    const filled = `${primary} bg-primary text-primary-foreground shadow-ticket hover:opacity-90`;
    const outline = `${primary} glass text-foreground hover:bg-white/10`;

    const actions = (plan) => {
        const name = t(`plans.${plan}.name`);
        const spinner = busy === plan ? <Loader2 className="h-5 w-5 animate-spin" aria-hidden="true"/> : null;
        if (!user) {
            const label = plan === "free" ? t("cta.startFree")
                : plan === "duo" ? t("cta.startTrial", {days: limits.trialDays}) : t("cta.signUp", {plan: name});
            return <Link to={createPageUrl("Register")} className={plan === "duo" ? filled : outline}>{label}</Link>;
        }
        if (mine[plan]) {
            if (plan === "free") return <button type="button" disabled className={outline}>{t("cta.current")}</button>;
            return (
                <button type="button" onClick={() => manage(plan)} disabled={busy !== null} className={outline}>
                    {spinner}{t("cta.manage")}
                </button>
            );
        }
        if (plan === "free") return <button type="button" disabled className={outline}>{t("cta.includedFree")}</button>;
        // Until payments open, people say which plan they want instead of paying; then the same buttons sell it.
        const period = yearly && plan !== "group" ? "YEAR" : "MONTH";
        const buttons = [
            <button key="buy" type="button" disabled={busy !== null} className={plan === "duo" ? filled : outline}
                    onClick={() => (limits.paymentsOpen ? checkout(plan) : openPlanPrompt({plan: plan.toUpperCase(), period, source: from}))}>
                {spinner}{limits.paymentsOpen ? t("cta.choose", {plan: name})
                    : t(`interest:want.${period}`, {plan: name, price: formatPrice(period === "YEAR" ? PRICES[plan].year : PRICES[plan].month, lang)})}
            </button>,
        ];
        if (plan === "duo" && trialAvailable && !e?.trialActive) {
            buttons.push(
                <button key="trial" type="button" onClick={startTrial} disabled={busy !== null} className={outline}>
                    {t("cta.startTrial", {days: limits.trialDays})}
                </button>);
        }
        return <div className="space-y-2">{buttons}</div>;
    };

    return (
        <div className="min-h-screen px-4 py-16">
            <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} transition={{duration: 0.3, ease: "easeOut"}}
                        className="mx-auto mb-10 max-w-3xl text-center">
                <h1 className="mb-4 text-4xl font-bold text-foreground sm:text-5xl">
                    <Trans t={t} i18nKey="title" components={{em: <span className="text-primary"/>}}/>
                </h1>
                <p className="text-lg text-muted-foreground">{t("subtitle")}</p>
            </motion.div>

            <div role="group" aria-label={t("billing.label")} className="mx-auto mb-12 flex w-fit max-w-full items-center gap-1 rounded-md bg-night/60 p-1">
                {[false, true].map((y) => (
                    <button key={String(y)} type="button" aria-pressed={yearly === y} onClick={() => setYearly(y)}
                            className={cn("flex cursor-pointer items-center gap-2 whitespace-nowrap rounded-md px-3 py-2.5 text-sm font-semibold sm:px-5 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary",
                                yearly === y ? "bg-primary text-primary-foreground shadow-ticket" : "text-muted-foreground hover:text-foreground")}>
                        {y ? t("billing.yearly") : t("billing.monthly")}
                        {y && <span className={cn("rounded-full px-2 py-0.5 text-xs", yearly ? "bg-primary-foreground/20" : "bg-primary/15 text-foreground")}>{t("billing.yearlyBadge")}</span>}
                    </button>
                ))}
            </div>

            {isLoading && (
                <div role="status" className="flex justify-center py-16 text-muted-foreground">
                    <Loader2 className="h-8 w-8 animate-spin" aria-hidden="true"/><span className="sr-only">{t("loading")}</span>
                </div>
            )}
            {isError && (
                <div role="alert" className="mx-auto max-w-md rounded-2xl panel p-6 text-center">
                    <p className="mb-4 text-foreground">{t("loadError")}</p>
                    <button type="button" onClick={() => refetch()} className={`${outline} mx-auto max-w-40`}>{t("retry")}</button>
                </div>
            )}

            {limits && (
                <>
                    <div className="mx-auto grid max-w-7xl gap-6 md:grid-cols-2 xl:grid-cols-4">
                        {PLANS.map((plan, i) => {
                            const p = price(plan);
                            const featured = plan === "duo";
                            return (
                                <motion.section key={plan} aria-labelledby={`plan-${plan}`}
                                                initial={{opacity: 0, y: 16}} animate={{opacity: 1, y: 0}}
                                                transition={{duration: 0.25, ease: "easeOut", delay: 0.05 * i}}
                                                className="flex flex-col">
                                    {/* The ticket: name and price on top, the stub with the rest under the tear line. */}
                                    <div className={cn("ticket-hole relative min-h-[11rem] xl:min-h-[12.25rem] rounded-t-3xl px-7 pb-4 pt-7 [--r:12px] [--y:100%]", featured ? "on-ice" : "bg-card")}>
                                    {featured && (
                                        <div className="absolute left-1/2 top-0 -translate-x-1/2 whitespace-nowrap rounded-b-xl bg-background px-4 py-1 text-xs font-bold text-[#fff3ea]">
                                            {t("plans.duo.badge")}
                                        </div>
                                    )}
                                    <p className="mt-3 text-sm font-semibold text-primary">{t(`plans.${plan}.for`)}</p>
                                    <h2 id={`plan-${plan}`} className="mb-2 flex items-center gap-2 text-2xl font-bold text-foreground">
                                        {t(`plans.${plan}.name`)}
                                        {plan === "duo" && <Sparkles className="h-5 w-5 text-accent" aria-hidden="true"/>}
                                        {plan === "group" && <Crown className="h-5 w-5 text-primary" aria-hidden="true"/>}
                                    </h2>
                                    <div className="flex items-baseline text-foreground">
                                        <span className="whitespace-nowrap text-4xl font-bold xl:text-[2rem]" data-testid={`price-${plan}`}>{p.main}</span>
                                        <span className="ml-1 whitespace-nowrap text-base font-semibold text-muted-foreground">{p.unit}</span>
                                    </div>
                                    <p className="min-h-[1.25rem] text-sm text-muted-foreground">{p.note}</p>
                                    </div>
                                    <div className={cn("ticket-hole -mt-px flex flex-1 flex-col rounded-b-3xl px-7 pb-7 [--r:12px] [--y:0%]", featured ? "on-ice" : "bg-card")}>
                                    <p className={cn("mb-5 border-t-2 border-dashed pt-5 text-sm text-muted-foreground", !featured && "border-primary/70")}>{t(`plans.${plan}.tagline`)}</p>
                                    <ul className="mb-6 flex-1 space-y-3">
                                        {highlights(plan).map((text) => (
                                            <li key={text} className="flex items-start gap-3 text-sm text-foreground">
                                                <Check className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>{text}
                                            </li>
                                        ))}
                                    </ul>
                                    {notice?.plan === plan && (
                                        <div role={notice.kind === "error" ? "alert" : "status"}
                                             className={cn("mb-4 rounded-lg border p-3 text-center text-sm",
                                                 notice.kind === "error" ? "border-destructive/30 bg-destructive/10 text-foreground" : "border-primary/20 bg-primary/10 text-foreground")}>
                                            {notice.text}
                                        </div>
                                    )}
                                    <div className="mt-auto">{actions(plan)}</div>
                                    </div>
                                </motion.section>
                            );
                        })}
                    </div>

                    <SlotCalculator limits={limits} slots={slots} setSlots={setSlots} t={t} lang={lang}/>

                    <section aria-labelledby="compare-title" className="mx-auto mt-16 max-w-6xl">
                        <h2 id="compare-title" className="mb-6 text-center text-3xl font-bold text-foreground">{t("compare.title")}</h2>
                        {/* Focusable so keyboard users can scroll it; relative keeps the sr-only cell labels inside the scroll box. */}
                        <div tabIndex={0} role="region" aria-label={t("compare.caption")}
                             className="relative overflow-x-auto rounded-2xl panel focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary">
                            <table className="w-full min-w-[720px] text-sm">
                                <caption className="sr-only">{t("compare.caption")}</caption>
                                <thead>
                                <tr className="border-b border-border">
                                    <th scope="col" className="p-4 text-left font-semibold text-muted-foreground">{t("compare.feature")}</th>
                                    {PLANS.map((plan) => (
                                        <th key={plan} scope="col" className={cn("p-4 text-center font-bold text-foreground", plan === "duo" && "bg-primary/5")}>
                                            {t(`plans.${plan}.name`)}
                                        </th>
                                    ))}
                                </tr>
                                </thead>
                                {comparison(t, limits).map(([section, rows]) => (
                                    <tbody key={section}>
                                    <tr className="bg-secondary/40">
                                        <th scope="colgroup" colSpan={5} className="px-4 py-2 text-left text-xs font-semibold uppercase tracking-wide text-muted-foreground">
                                            {t(`compare.sections.${section}`)}
                                        </th>
                                    </tr>
                                    {rows.map(([row, values]) => (
                                        <tr key={row} className="border-t border-border">
                                            <th scope="row" className="p-4 text-left font-medium text-foreground">{t(`compare.rows.${row}`)}</th>
                                            {values.map((value, i) => (
                                                <td key={PLANS[i]} className={cn("p-4 text-center text-muted-foreground", PLANS[i] === "duo" && "bg-primary/5 text-foreground")}>
                                                    <Cell value={value} t={t}/>
                                                </td>
                                            ))}
                                        </tr>
                                    ))}
                                    </tbody>
                                ))}
                            </table>
                        </div>
                        <div className="mx-auto mt-4 max-w-3xl space-y-2 text-center text-sm text-muted-foreground">
                            <p>{t("compare.oneLimit")}</p>
                            <p>{t("compare.everyPlan")}</p>
                        </div>
                    </section>

                    <section aria-labelledby="faq-title" className="mx-auto mt-16 max-w-3xl">
                        <h2 id="faq-title" className="mb-6 text-center text-3xl font-bold text-foreground">{t("faq.title")}</h2>
                        <div className="space-y-3">
                            {FAQ.map((key) => (
                                <details key={key} className="group rounded-2xl panel px-5 py-4">
                                    <summary className="cursor-pointer list-none font-semibold text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary">
                                        {t(`faq.items.${key}.q`)}
                                    </summary>
                                    <p className="mt-3 text-sm text-muted-foreground">
                                        {t(`faq.items.${key}.a`, {
                                            days: limits.trialDays,
                                            included: limits.group.includedSlots,
                                            max: limits.group.maxSlots,
                                            price: formatPrice(PRICES.group.extraSlot, lang),
                                        })}
                                    </p>
                                </details>
                            ))}
                        </div>
                        <LegalTrans i18nKey="consent.pricing" className="mt-6 text-center text-sm text-muted-foreground"/>
                    </section>
                </>
            )}
        </div>
    );
}
