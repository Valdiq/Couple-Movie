import React, { useState } from "react";
import { motion } from "framer-motion";
import { Crown, Sparkles, Check, X, Loader2 } from "lucide-react";
import { createPageUrl } from "@/utils";
import { useAuth } from "@/lib/AuthContext";
import { hasOwnPaidPlan } from "@/lib/plan";
import { subscriptionService } from "@/services/subscriptionService";
import { Trans, useTranslation } from "react-i18next";

const FREE_INCLUDED = ["partner", "favorites", "watchlist", "aiSearch", "surprise", "personalAi", "chatbot"];
const FREE_EXCLUDED = ["group", "groupAi", "earlyAccess"];
const PRO_FEATURES = ["group", "unlimitedLists", "unlimitedAiSearch", "unlimitedChatbot", "unlimitedSurprise", "personal", "groupAi", "earlyAccess"];

export default function Pricing() {
    const { t } = useTranslation("pricing");
    const { user } = useAuth();
    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState(null);
    const [comingSoon, setComingSoon] = useState(false);

    const isPro = hasOwnPaidPlan(user);

    const handleSubscribe = async () => {
        if (!user) {
            window.location.href = createPageUrl("Login");
            return;
        }
        setIsLoading(true);
        setError(null);
        setComingSoon(false);
        try {
            const data = await subscriptionService.createCheckoutSession();
            if (data.url) {
                window.location.href = data.url;
            }
        } catch (err) {
            // Stripe is not switched on yet: the API answers 503 (IMP-07; real checkout is IMP-18).
            if (err.response?.status === 503) {
                setComingSoon(true);
            } else {
                setError(err.response?.data?.message || err.response?.data?.error || t("errors.checkout"));
            }
            setIsLoading(false);
        }
    };

    const handleManageSubscription = async () => {
        setIsLoading(true);
        setError(null);
        try {
            const data = await subscriptionService.createPortalSession();
            if (data.url) {
                window.location.href = data.url;
            }
        } catch (err) {
            setError(t("errors.portal"));
            setIsLoading(false);
        }
    };

    return (
        <div className="min-h-screen py-16 px-4 bg-background">
            <motion.div initial={{ opacity: 0, y: 20 }} animate={{ opacity: 1, y: 0 }} className="text-center max-w-3xl mx-auto mb-16">
                <h1 className="mb-4 text-4xl font-extrabold tracking-tight sm:text-5xl text-foreground">
                    <Trans t={t} i18nKey="title" components={{ em: <span className="gradient-text" /> }} />
                </h1>
                <p className="text-lg text-muted-foreground">
                    {t("subtitle")}
                </p>
            </motion.div>

            <div className="max-w-5xl mx-auto grid md:grid-cols-2 gap-8 px-4">
                {/* Free Plan */}
                <motion.div 
                    initial={{ opacity: 0, x: -20 }} 
                    animate={{ opacity: 1, x: 0 }} 
                    transition={{ delay: 0.1 }}
                    className="rounded-3xl border border-border bg-card p-8 shadow-sm flex flex-col"
                >
                    <h2 className="text-2xl font-bold text-foreground mb-2">{t("free.name")}</h2>
                    <div className="mb-6 flex items-baseline text-foreground">
                        <span className="text-5xl font-extrabold tracking-tight">$0</span>
                        <span className="ml-1 text-xl font-semibold text-muted-foreground">{t("perMonth")}</span>
                    </div>
                    <p className="text-muted-foreground mb-6">{t("free.tagline")}</p>
                    
                    <ul className="space-y-4 mb-8 flex-1">
                        {FREE_INCLUDED.map((key) => (
                            <li key={key} className="flex items-center gap-3">
                                <Check className="h-5 w-5 text-green-500" />
                                <span className="text-foreground">{t(`free.features.${key}`)}</span>
                            </li>
                        ))}
                        {FREE_EXCLUDED.map((key) => (
                            <li key={key} className="flex items-center gap-3">
                                <X className="h-5 w-5 text-muted-foreground" />
                                <span className="text-muted-foreground">{t(`free.excluded.${key}`)}</span>
                            </li>
                        ))}
                    </ul>

                    <div className="mt-auto">
                        {isPro ? (
                            <button 
                                onClick={handleManageSubscription}
                                disabled={isLoading}
                                className="w-full flex items-center justify-center gap-2 rounded-xl border border-border bg-transparent py-4 font-semibold text-muted-foreground transition-all hover:bg-secondary/40 disabled:opacity-50"
                            >
                                {t("free.downgrade")}
                            </button>
                        ) : (
                            <button disabled className="w-full rounded-xl bg-secondary py-4 font-semibold text-secondary-foreground opacity-70 cursor-not-allowed">
                                {t("free.current")}
                            </button>
                        )}
                    </div>
                </motion.div>

                {/* Pro Plan */}
                <motion.div 
                    initial={{ opacity: 0, x: 20 }} 
                    animate={{ opacity: 1, x: 0 }} 
                    transition={{ delay: 0.2 }}
                    className="relative rounded-3xl border border-primary bg-card p-8 shadow-xl flex flex-col overflow-hidden"
                >
                    <div className="absolute top-0 right-0 p-4">
                        <Crown className="h-8 w-8 text-primary opacity-20" />
                    </div>
                    <div className="absolute top-0 left-1/2 -translate-x-1/2 bg-gradient-to-r from-primary to-accent text-primary-foreground px-4 py-1 rounded-b-xl text-sm font-bold shadow-sm">
                        {t("pro.badge")}
                    </div>

                    <h2 className="text-2xl font-bold text-foreground mb-2 mt-4 flex items-center gap-2">
                        {t("pro.name")} <Sparkles className="h-5 w-5 text-accent" />
                    </h2>
                    <div className="mb-6 flex items-baseline text-foreground">
                        <span className="text-5xl font-extrabold tracking-tight">$15</span>
                        <span className="ml-1 text-xl font-semibold text-muted-foreground">{t("perMonth")}</span>
                    </div>
                    <p className="text-muted-foreground mb-6">{t("pro.tagline")}</p>
                    
                    <ul className="space-y-4 mb-8 flex-1">
                        {PRO_FEATURES.map((key) => (
                            <li key={key} className="flex items-center gap-3">
                                <Check className="h-5 w-5 text-primary" />
                                <span className="text-foreground font-medium">{t(`pro.features.${key}`)}</span>
                            </li>
                        ))}
                    </ul>

                    {comingSoon && (
                        <div role="status" className="mb-4 text-sm text-foreground bg-primary/10 p-3 rounded-lg border border-primary/20 text-center">
                            {t("comingSoon")}
                        </div>
                    )}
                    {error && (
                        <div className="mb-4 text-sm text-red-500 bg-red-500/10 p-3 rounded-lg border border-red-500/20 text-center">
                            {error}
                        </div>
                    )}

                    <div className="mt-auto">
                        {isPro ? (
                            <button 
                                onClick={handleManageSubscription}
                                disabled={isLoading}
                                className="w-full flex items-center justify-center gap-2 rounded-xl border-2 border-primary bg-transparent py-4 font-bold text-primary transition-all hover:bg-primary/5 disabled:opacity-50"
                            >
                                {isLoading ? <Loader2 className="h-5 w-5 animate-spin" /> : t("pro.manage")}
                            </button>
                        ) : (
                            <button 
                                onClick={handleSubscribe}
                                disabled={isLoading}
                                className="w-full flex items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-primary to-accent py-4 font-bold text-primary-foreground shadow-lg transition-all hover:opacity-90 hover:shadow-primary/25 disabled:opacity-50"
                            >
                                {isLoading ? <Loader2 className="h-5 w-5 animate-spin" /> : t("pro.upgrade")}
                            </button>
                        )}
                    </div>
                </motion.div>
            </div>
        </div>
    );
}
