import React from "react";
import {motion} from "framer-motion";
import {Link} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {Film, Heart, Search, Sparkles, Star, Users, ArrowRight, Quote} from "lucide-react";
import {LANGUAGES} from '@/i18n';
import {Button} from "@/components/ui/button";
import {Trans, useTranslation} from "react-i18next";
import AmbientLoop from "@/components/landing/AmbientLoop";

const features = [
    {icon: Sparkles, key: "emotions"},
    {icon: Users, key: "couple"},
    {icon: Heart, key: "favorites"},
    {icon: Search, key: "search"},
];

const steps = [
    {num: "01", key: "mood"},
    {num: "02", key: "browse"},
    {num: "03", key: "together"},
];

const testimonials = [
    {name: "Alex & Jordan", key: "first", rating: 5},
    {name: "Sam & Riley", key: "second", rating: 5},
];

export default function Welcome() {
    const {t} = useTranslation("welcome");
    return (
        <div className="min-h-screen text-foreground">
            {/* Design C, Round 4 example B: the ambient scene fills the first screen; the copy sits bottom-left
                on a dark scrim, so the screen glow and the two silhouettes stay clearly visible. On phones the
                scene sits above the copy. */}
            <section className="relative overflow-hidden md:flex md:min-h-[calc(100svh-4rem)] md:items-end">
                <div className="relative h-[46svh] min-h-[260px] md:absolute md:inset-0 md:h-auto">
                    <AmbientLoop/>
                    <div className="absolute inset-x-0 bottom-0 h-2/5 bg-gradient-to-t from-background to-transparent md:hidden"/>
                </div>
                {/* Desktop scrim: dark at the bottom and on the left, where the copy is; clear over the scene. */}
                <div aria-hidden="true" className="pointer-events-none absolute inset-0 hidden md:block bg-[linear-gradient(to_top,hsl(var(--background)/0.95)_0%,hsl(var(--background)/0.7)_30%,transparent_58%),linear-gradient(to_right,hsl(var(--background)/0.6)_0%,transparent_45%)]"/>

                <motion.div
                    initial={{opacity: 0, y: 16}}
                    animate={{opacity: 1, y: 0}}
                    transition={{duration: 0.4, ease: "easeOut"}}
                    className="relative z-10 mx-auto -mt-10 w-full max-w-7xl px-5 pb-10 md:mt-0 md:px-8 md:pb-16 lg:pb-20"
                >
                    <div className="max-w-xl">
                        <p className="mb-3 inline-flex items-center gap-2 text-sm font-semibold text-secondary-foreground">
                            <Sparkles className="h-4 w-4 text-primary" aria-hidden="true"/>
                            {t("hero.eyebrow")}
                        </p>

                        <h1 className="mb-4 text-4xl font-extrabold leading-[1.05] tracking-tight sm:text-5xl lg:text-6xl">
                            <span className="block">{t("hero.titleLine1")}</span>
                            <span className="-mb-[0.12em] block gradient-text">{t("hero.titleLine2")}</span>
                        </h1>

                        <p className="mb-7 max-w-[52ch] text-base text-secondary-foreground sm:text-lg">
                            {t("hero.body")}
                        </p>

                        <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
                            <Button asChild size="lg" className="w-full rounded-xl px-7 sm:w-auto">
                                <Link to={createPageUrl("Register")}>
                                    {t("cta.start")}
                                    <ArrowRight className="h-4 w-4" aria-hidden="true"/>
                                </Link>
                            </Button>
                            <Button asChild variant="outline" size="lg" className="w-full rounded-xl px-7 sm:w-auto">
                                <Link to={createPageUrl("Login")}>{t("cta.signIn")}</Link>
                            </Button>
                        </div>
                        <Link to={createPageUrl("Pricing")}
                              className="mt-4 inline-block text-sm font-medium text-secondary-foreground underline underline-offset-4 hover:text-foreground">
                            {t("cta.pricing")}
                        </Link>
                    </div>
                </motion.div>
            </section>

            {/* From md up: starts as dark as the end of the scene above, so the page light behind it does not cut in with a hard edge. */}
            <section className="border-y border-white/10 bg-white/[0.03] md:border-t-0 md:bg-gradient-to-b md:from-background md:to-transparent">
                <div className="mx-auto flex max-w-3xl items-center justify-center gap-8 px-4 py-6 text-muted-foreground sm:gap-14">
                    <div className="text-center">
                        <p className="text-2xl font-bold text-foreground">50K+</p>
                        <p className="text-xs">{t("stats.movies")}</p>
                    </div>
                    <div className="h-8 w-px bg-border" aria-hidden="true"/>
                    <div className="text-center">
                        <p className="text-2xl font-bold text-foreground">32</p>
                        <p className="text-xs">{t("stats.emotions")}</p>
                    </div>
                    <div className="h-8 w-px bg-border" aria-hidden="true"/>
                    <div className="text-center">
                        <p className="text-2xl font-bold text-foreground">{LANGUAGES.length}</p>
                        <p className="text-xs">{t("stats.languages")}</p>
                    </div>
                </div>
            </section>

            <section className="mx-auto max-w-6xl px-4 py-24 sm:px-6 lg:px-8">
                <motion.div
                    initial={{opacity: 0, y: 20}}
                    whileInView={{opacity: 1, y: 0}}
                    viewport={{once: true}}
                    className="mb-12 text-center"
                >
                    <h2 className="mb-4 text-3xl font-bold sm:text-4xl">
                        <Trans t={t} i18nKey="features.title" components={{em: <span className="gradient-text"/>}}/>
                    </h2>
                    <p className="mx-auto max-w-2xl text-muted-foreground">
                        {t("features.body")}
                    </p>
                </motion.div>

                <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
                    {features.map((feat, i) => (
                        <motion.div
                            key={feat.key}
                            initial={{opacity: 0, y: 20}}
                            whileInView={{opacity: 1, y: 0}}
                            viewport={{once: true}}
                            transition={{delay: i * 0.1}}
                            className="group rounded-2xl glass p-6 shadow-glass transition-[border-color,box-shadow] duration-300 hover:border-primary/40 hover:shadow-neon"
                        >
                            <div
                                className="mb-4 flex h-10 w-10 items-center justify-center rounded-lg bg-primary/10 text-primary transition-colors group-hover:bg-primary/20">
                                <feat.icon className="h-5 w-5"/>
                            </div>
                            <h3 className="mb-2 font-semibold text-foreground">{t(`features.items.${feat.key}.title`)}</h3>
                            <p className="text-sm text-muted-foreground leading-relaxed">{t(`features.items.${feat.key}.desc`)}</p>
                        </motion.div>
                    ))}
                </div>
            </section>

            <section className="mx-auto max-w-4xl px-4 py-24 sm:px-6 lg:px-8">
                <motion.div
                    initial={{opacity: 0, y: 20}}
                    whileInView={{opacity: 1, y: 0}}
                    viewport={{once: true}}
                    className="mb-12 text-center"
                >
                    <h2 className="mb-4 text-3xl font-bold sm:text-4xl">
                        <Trans t={t} i18nKey="steps.title" components={{em: <span className="gradient-text"/>}}/>
                    </h2>
                </motion.div>

                <div className="space-y-8">
                    {steps.map((step, i) => (
                        <motion.div
                            key={step.num}
                            initial={{opacity: 0, x: -20}}
                            whileInView={{opacity: 1, x: 0}}
                            viewport={{once: true}}
                            transition={{delay: i * 0.15}}
                            className="flex items-start gap-6 rounded-2xl glass p-6 shadow-glass"
                        >
              <span
                  className="flex h-12 w-12 flex-shrink-0 items-center justify-center rounded-xl bg-neon text-lg font-bold shadow-neon text-primary-foreground">
                {step.num}
              </span>
                            <div>
                                <h3 className="mb-1 text-lg font-semibold text-foreground">{t(`steps.items.${step.key}.title`)}</h3>
                                <p className="text-muted-foreground">{t(`steps.items.${step.key}.desc`)}</p>
                            </div>
                        </motion.div>
                    ))}
                </div>
            </section>

            <section className="mx-auto max-w-4xl px-4 py-24 sm:px-6 lg:px-8">
                <motion.div
                    initial={{opacity: 0, y: 20}}
                    whileInView={{opacity: 1, y: 0}}
                    viewport={{once: true}}
                    className="mb-12 text-center"
                >
                    <h2 className="mb-4 text-3xl font-bold sm:text-4xl">
                        <Trans t={t} i18nKey="testimonials.title" components={{em: <span className="gradient-text"/>}}/>
                    </h2>
                </motion.div>

                <div className="grid gap-6 sm:grid-cols-2">
                    {testimonials.map((item, i) => (
                        <motion.div
                            key={item.key}
                            initial={{opacity: 0, y: 20}}
                            whileInView={{opacity: 1, y: 0}}
                            viewport={{once: true}}
                            transition={{delay: i * 0.1}}
                            className="rounded-2xl glass p-6 shadow-glass"
                        >
                            <Quote className="mb-4 h-6 w-6 text-primary/40"/>
                            <p className="mb-4 text-muted-foreground leading-relaxed">{t(`testimonials.items.${item.key}`)}</p>
                            <div className="flex items-center justify-between">
                                <span className="text-sm font-medium text-foreground">{item.name}</span>
                                <div className="flex gap-0.5">
                                    {Array.from({length: item.rating}).map((_, j) => (
                                        <Star key={j} className="h-3.5 w-3.5 fill-yellow-400 text-yellow-400"/>
                                    ))}
                                </div>
                            </div>
                        </motion.div>
                    ))}
                </div>
            </section>

            <section className="mx-auto max-w-3xl px-4 pb-24 sm:px-6 lg:px-8">
                <motion.div
                    initial={{opacity: 0, y: 20}}
                    whileInView={{opacity: 1, y: 0}}
                    viewport={{once: true}}
                    className="text-center rounded-3xl glass bg-gradient-to-b from-primary/15 to-accent/5 p-12 shadow-glass"
                >
                    <Film className="mx-auto mb-4 h-10 w-10 text-primary"/>
                    <h2 className="mb-4 text-3xl font-bold">{t("final.title")}</h2>
                    <p className="mx-auto mb-8 max-w-lg text-muted-foreground">
                        {t("final.body")}
                    </p>
                    <Link to={createPageUrl("Register")}>
                        <Button size="lg"
                                className="rounded-full px-8">
                            {t("cta.start")}
                            <ArrowRight className="h-4 w-4"/>
                        </Button>
                    </Link>
                </motion.div>
            </section>

            <footer className="border-t border-border px-4 py-8 text-center text-sm text-muted-foreground">
                <Link to={createPageUrl("Pricing")} className="mb-2 inline-block hover:text-foreground">{t("cta.pricing")}</Link>
                <p>{t("footer", {year: new Date().getFullYear()})}</p>
            </footer>
        </div>
    );
}