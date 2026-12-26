import React, {useEffect, useState} from "react";
import {Link, useLocation} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {Film, Search, Heart, Users, User, Crown, Menu, X, HelpCircle, Flame, Tv, Sparkles} from "lucide-react";
import {cn} from "@/lib/utils";
import {useAuth} from "@/lib/AuthContext";
import {meUpgraded, planLabel} from "@/lib/plan";
import {FeedbackModal} from "@/components/ui/FeedbackModal";
import ChatWidget from "@/components/chat/ChatWidget";
import {useTranslation} from "react-i18next";
import LanguageSwitcher from "@/components/ui/LanguageSwitcher";
import LegalLinks from "@/legal/LegalLinks";
import Avatar from "@/components/ui/Avatar";
import TabBar from "@/components/ui/TabBar";
import TogetherSwitch, {isTogether, useTogetherPage} from "@/components/space/TogetherSwitch";

export default function Layout({children, currentPageName}) {
    const location = useLocation();
    const [mobileOpen, setMobileOpen] = useState(false);
    // The phone menu closes like every other window: Escape, or a tap beside it.
    useEffect(() => {
        if (!mobileOpen) return undefined;
        const onKey = (e) => e.key === "Escape" && setMobileOpen(false);
        const onPointer = (e) => !e.target.closest?.("header") && setMobileOpen(false);
        document.addEventListener("keydown", onKey);
        document.addEventListener("pointerdown", onPointer);
        return () => {
            document.removeEventListener("keydown", onKey);
            document.removeEventListener("pointerdown", onPointer);
        };
    }, [mobileOpen]);
    const [feedbackOpen, setFeedbackOpen] = useState(false);
    const {user} = useAuth();
    const {t} = useTranslation();

    const activeNavItems = [];
    activeNavItems.push({page: "Home", label: t("nav.home"), icon: Film});
    activeNavItems.push({page: "Trending", label: t("nav.trending"), icon: Flame});
    activeNavItems.push({page: "Search", label: t("nav.search"), icon: Search});
    activeNavItems.push({page: "Couple", label: t("nav.couple"), icon: Users});
    // IMP-14: anyone can join a group for free.
    if (user) {
        activeNavItems.push({page: "Group", label: t("nav.group"), icon: Tv});
        // F-02: live swipe sessions.
        activeNavItems.push({page: "Swipe", label: t("nav.swipe"), icon: Sparkles});
    }
    activeNavItems.push({page: "Favorites", label: t("nav.favorites"), icon: Heart});

    // Phones: Couple and Group share one tab, which opens the one used last. Trending is part of Search there.
    const togetherPage = useTogetherPage(currentPageName);
    const tabs = [
        {page: "Home", label: t("nav.home"), icon: Film},
        {page: "Search", label: t("nav.search"), icon: Search},
        {page: "Swipe", label: t("nav.swipe"), icon: Sparkles},
        {page: togetherPage, label: t("nav.together"), icon: Users},
        {page: "Favorites", label: t("nav.favorites"), icon: Heart},
    ];

    return (
        <div className="min-h-screen text-foreground">
            {/* The page may run under a phone's status bar (viewport-fit=cover), so the header pads itself below it.
                It is solid for the installed app, see index.css. */}
            <header className="fixed top-0 left-0 right-0 z-50 glass-strong pt-[env(safe-area-inset-top)]">
                <nav aria-label={t("nav.main")} className="mx-auto flex max-w-[1920px] items-center justify-between gap-4 px-4 py-3 lg:px-8 xl:grid xl:grid-cols-[1fr_auto_1fr] 2xl:gap-6">
                    <Link to={createPageUrl("Home")} className="flex items-center gap-2" aria-label={t("nav.homeLink")}>
                        <img src="/icons/logo-mark.svg" alt="" width="36" height="36" className="h-9 w-9"/>
                        {/* The wordmark is the brand name and is not translated. */}
                        {/* eslint-disable-next-line i18next/no-literal-string */}
                        <span className="font-display text-lg font-bold text-foreground">Couple<span className="text-primary">Movie</span></span>
                    </Link>

                    <div className="hidden items-center gap-0.5 xl:flex min-[1900px]:gap-1">
                        {activeNavItems.map((item) => {
                            const isActive = currentPageName === item.page;
                            return (
                                <Link
                                    key={item.page}
                                    to={createPageUrl(item.page)}
                                    aria-current={isActive ? "page" : undefined}
                                    className={cn(
                                        "relative flex items-center gap-2 whitespace-nowrap rounded-lg px-2 py-2 text-sm min-[1900px]:px-2.5 font-medium transition-colors",
                                        isActive
                                            ? "text-foreground bg-white/[0.08] ring-1 ring-inset ring-white/10"
                                            : "text-muted-foreground hover:text-foreground hover:bg-white/[0.05]"
                                    )}
                                >
                                    {/* Text only on laptops: with icons the longer languages push the profile off the screen. */}
                                    <item.icon className="hidden h-4 w-4 min-[1900px]:block" aria-hidden="true"/>
                                    {item.label}
                                </Link>
                            );
                        })}
                    </div>

                    <div className="hidden shrink-0 items-center justify-end gap-1.5 xl:flex min-[1440px]:gap-2 2xl:gap-3">
                        <LanguageSwitcher id="language-switcher-header" compact/>
                        <button
                            onClick={() => setFeedbackOpen(true)}
                            title={t("nav.help")}
                            className="flex items-center gap-1.5 rounded-lg px-2 py-1.5 text-xs font-semibold text-muted-foreground transition-colors hover:text-foreground hover:bg-secondary/50 min-[1440px]:px-3"
                        >
                            <HelpCircle className="h-4 w-4" aria-hidden="true"/>
                            {/* Icon-only below 1900px so the nav fits on one line; the name stays for screen readers. */}
                            <span className="sr-only min-[1900px]:not-sr-only min-[1900px]:whitespace-nowrap">{t("nav.help")}</span>
                        </button>
                        {meUpgraded(user) ? (
                            <Link
                                to={createPageUrl("Pricing")}
                                className="flex items-center gap-1.5 rounded-lg bg-primary px-3 py-1.5 text-xs font-semibold text-primary-foreground shadow-ticket transition-opacity hover:opacity-90"
                            >
                                <Crown className="h-3.5 w-3.5"/>
                                {planLabel(user)}
                            </Link>
                        ) : (
                            <Link
                                to={createPageUrl("Pricing")}
                                className="flex items-center gap-1.5 rounded-lg glass hover:bg-white/10 px-3 py-1.5 text-xs font-semibold text-foreground transition-colors"
                            >
                                <Crown className="h-3.5 w-3.5 text-muted-foreground"/>
                                {user ? t("plan.free") : t("nav.pricing")}
                            </Link>
                        )}
                        <Link
                            to={createPageUrl("Profile")}
                            aria-label={t("nav.profile")}
                            className="flex h-9 w-9 shrink-0 rounded-full transition-colors hover:ring-2 hover:ring-primary/50"
                        >
                            <Avatar src={user?.avatar_url} fallback={<User className="h-4 w-4"/>}
                                    className="h-9 w-9 bg-secondary text-muted-foreground"/>
                        </Link>
                    </div>

                    <button
                        onClick={() => setMobileOpen(!mobileOpen)}
                        aria-expanded={mobileOpen}
                        aria-controls="mobile-nav"
                        className="flex h-9 w-9 items-center justify-center rounded-lg text-muted-foreground transition-colors hover:text-foreground xl:hidden"
                        aria-label={mobileOpen ? t("nav.closeMenu") : t("nav.openMenu")}
                    >
                        {mobileOpen ? <X className="h-5 w-5"/> : <Menu className="h-5 w-5"/>}
                    </button>
                </nav>

                {mobileOpen && (
                    <div
                        id="mobile-nav"
                        className="glass-strong max-h-[calc(100dvh-4rem-env(safe-area-inset-top))] overflow-y-auto overscroll-contain border-t border-border px-4 pb-[calc(1rem+env(safe-area-inset-bottom))] xl:hidden animate-in fade-in slide-in-from-top-2 duration-200">
                        <div className="flex flex-col gap-1 pt-2">
                            {activeNavItems.map((item) => {
                                const isActive = currentPageName === item.page;
                                return (
                                    <Link
                                        key={item.page}
                                        to={createPageUrl(item.page)}
                                        onClick={() => setMobileOpen(false)}
                                        className={cn(
                                            "flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium transition-colors",
                                            isActive
                                                ? "bg-white/[0.08] text-foreground ring-1 ring-inset ring-white/10"
                                                : "text-muted-foreground hover:text-foreground"
                                        )}
                                    >
                                        <item.icon className="h-4 w-4" aria-hidden="true"/>
                                        {item.label}
                                    </Link>
                                );
                            })}
                            <div className="my-2 h-px bg-border"/>
                            <LanguageSwitcher id="language-switcher-mobile" className="px-3 py-1.5"/>
                            <button
                                onClick={() => {
                                    setMobileOpen(false);
                                    setFeedbackOpen(true);
                                }}
                                className="flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium text-muted-foreground transition-colors hover:bg-secondary/50 hover:text-foreground text-left"
                            >
                                <HelpCircle className="h-4 w-4"/>
                                {t("nav.help")}
                            </button>
                            <Link
                                to={createPageUrl("Pricing")}
                                onClick={() => setMobileOpen(false)}
                                className="flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium text-muted-foreground hover:text-foreground"
                            >
                                <Crown className="h-4 w-4"/>
                                {t("nav.pricing")}
                            </Link>
                            <Link
                                to={createPageUrl("Profile")}
                                onClick={() => setMobileOpen(false)}
                                className="flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium text-muted-foreground hover:text-foreground"
                            >
                                {user?.avatar_url ? (
                                    <Avatar src={user.avatar_url} className="h-6 w-6"/>
                                ) : (
                                    <User className="h-4 w-4"/>
                                )}
                                {t("nav.profile")}
                            </Link>
                        </div>
                    </div>
                )}
            </header>

            <main id="main" className="overflow-x-clip pt-[calc(4rem+env(safe-area-inset-top))]">
                {user && isTogether(currentPageName) && <TogetherSwitch current={currentPageName}/>}
                {children}
            </main>

            <footer className="mx-auto flex max-w-7xl flex-col items-center gap-3 border-t border-white/[0.06] px-4 pt-6 pb-[calc(1.5rem+var(--tab-bar)+env(safe-area-inset-bottom))] lg:px-8">
                <LegalLinks/>
            </footer>

            <TabBar items={tabs} current={currentPageName}/>

            <FeedbackModal isOpen={feedbackOpen} onClose={() => setFeedbackOpen(false)}/>
            <ChatWidget />
        </div>
    );
}
