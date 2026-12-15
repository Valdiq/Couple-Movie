import React, { useState } from "react";
import { motion } from "framer-motion";
import { Crown, Sparkles, Check, X, Loader2 } from "lucide-react";
import { createPageUrl } from "@/utils";
import { useAuth } from "@/lib/AuthContext";
import { hasOwnPaidPlan } from "@/lib/plan";
import { subscriptionService } from "@/services/subscriptionService";

export default function Pricing() {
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
                setError(err.response?.data?.message || err.response?.data?.error || "Failed to initiate checkout. Please try again later.");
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
            setError("Failed to open subscription portal. Please try again later.");
            setIsLoading(false);
        }
    };

    return (
        <div className="min-h-screen py-16 px-4 bg-background">
            <motion.div initial={{ opacity: 0, y: 20 }} animate={{ opacity: 1, y: 0 }} className="text-center max-w-3xl mx-auto mb-16">
                <h1 className="mb-4 text-4xl font-extrabold tracking-tight sm:text-5xl text-foreground">
                    Simple, transparent <span className="gradient-text">pricing</span>
                </h1>
                <p className="text-lg text-muted-foreground">
                    Choose the perfect plan for you and your partner. Upgrade anytime to unlock the full potential of CoupleMovie.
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
                    <h3 className="text-2xl font-bold text-foreground mb-2">Free Plan</h3>
                    <div className="mb-6 flex items-baseline text-foreground">
                        <span className="text-5xl font-extrabold tracking-tight">$0</span>
                        <span className="ml-1 text-xl font-semibold text-muted-foreground">/mo</span>
                    </div>
                    <p className="text-muted-foreground mb-6">Perfect for couples just getting started.</p>
                    
                    <ul className="space-y-4 mb-8 flex-1">
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-green-500" />
                            <span className="text-foreground">Connect with 1 partner</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-green-500" />
                            <span className="text-foreground">Favorites list (Max 15 movies)</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-green-500" />
                            <span className="text-foreground">Shared Watchlist (Max 15 movies)</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-green-500" />
                            <span className="text-foreground">AI Search (3 queries/day)</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-green-500" />
                            <span className="text-foreground">Surprise Me! (3 rolls/day)</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-green-500" />
                            <span className="text-foreground">Personal AI recommendations</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-green-500" />
                            <span className="text-foreground">AI Chatbot (3 messages/week)</span>
                        </li>
                        <li className="flex items-center gap-3 opacity-50">
                            <X className="h-5 w-5 text-muted-foreground" />
                            <span className="text-muted-foreground">Group Space (connect with up to 7 members)</span>
                        </li>
                        <li className="flex items-center gap-3 opacity-50">
                            <X className="h-5 w-5 text-muted-foreground" />
                            <span className="text-muted-foreground">AI recommendations specific for group</span>
                        </li>
                        <li className="flex items-center gap-3 opacity-50">
                            <X className="h-5 w-5 text-muted-foreground" />
                            <span className="text-muted-foreground">Early access to new features</span>
                        </li>
                    </ul>

                    <div className="mt-auto">
                        {isPro ? (
                            <button 
                                onClick={handleManageSubscription}
                                disabled={isLoading}
                                className="w-full flex items-center justify-center gap-2 rounded-xl border border-border bg-transparent py-4 font-semibold text-muted-foreground transition-all hover:bg-secondary/40 disabled:opacity-50"
                            >
                                Downgrade to Free
                            </button>
                        ) : (
                            <button disabled className="w-full rounded-xl bg-secondary py-4 font-semibold text-secondary-foreground opacity-70 cursor-not-allowed">
                                Current Plan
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
                        MOST POPULAR
                    </div>

                    <h3 className="text-2xl font-bold text-foreground mb-2 mt-4 flex items-center gap-2">
                        Pro Plan <Sparkles className="h-5 w-5 text-accent" />
                    </h3>
                    <div className="mb-6 flex items-baseline text-foreground">
                        <span className="text-5xl font-extrabold tracking-tight">$15</span>
                        <span className="ml-1 text-xl font-semibold text-muted-foreground">/mo</span>
                    </div>
                    <p className="text-muted-foreground mb-6">Unlock everything and invite friends to watch together.</p>
                    
                    <ul className="space-y-4 mb-8 flex-1">
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">Group Space (connect with Up to 7 members)</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">Unlimited Watchlist & Favorites size</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">Unlimited AI Search</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">Unlimited AI Chatbot</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">Unlimited Surprise Me rolls</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">Personal recommendations</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">AI recommendations for group</span>
                        </li>
                        <li className="flex items-center gap-3">
                            <Check className="h-5 w-5 text-primary" />
                            <span className="text-foreground font-medium">Early access to new features</span>
                        </li>
                    </ul>

                    {comingSoon && (
                        <div role="status" className="mb-4 text-sm text-foreground bg-primary/10 p-3 rounded-lg border border-primary/20 text-center">
                            Payments are coming soon. You can keep using the free plan until then.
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
                                {isLoading ? <Loader2 className="h-5 w-5 animate-spin" /> : "Manage Subscription"}
                            </button>
                        ) : (
                            <button 
                                onClick={handleSubscribe}
                                disabled={isLoading}
                                className="w-full flex items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-primary to-accent py-4 font-bold text-primary-foreground shadow-lg transition-all hover:opacity-90 hover:shadow-primary/25 disabled:opacity-50"
                            >
                                {isLoading ? <Loader2 className="h-5 w-5 animate-spin" /> : "Upgrade to Pro"}
                            </button>
                        )}
                    </div>
                </motion.div>
            </div>
        </div>
    );
}
