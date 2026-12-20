import React from "react";
import {motion} from "framer-motion";
import {Link} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {Film, Heart, Search, Sparkles, Star, Users, ArrowRight, Quote} from "lucide-react";
import {Button} from "@/components/ui/button";
import {Trans, useTranslation} from "react-i18next";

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
        <div className="min-h-screen bg-background text-foreground">
            <section className="relative flex min-h-[85vh] items-center justify-center overflow-hidden px-4">
                <div className="absolute inset-0 bg-gradient-to-b from-primary/5 via-transparent to-transparent"/>
                <div
                    className="pointer-events-none absolute left-1/2 top-1/4 h-96 w-96 -translate-x-1/2 rounded-full bg-primary/10 blur-[120px]"/>

                <motion.div
                    initial={{opacity: 0, y: 30}}
                    animate={{opacity: 1, y: 0}}
                    transition={{duration: 0.8}}
                    className="relative z-10 max-w-4xl text-center"
                >
                    <div
                        className="mb-6 inline-flex items-center gap-2 rounded-full border border-border bg-card/50 px-4 py-1.5 text-sm text-muted-foreground backdrop-blur-sm">
                        <Sparkles className="h-4 w-4 text-primary"/>
                        {t("hero.eyebrow")}
                    </div>

                    <h1 className="mb-6 text-5xl font-extrabold tracking-tight sm:text-7xl">
                        {t("hero.titleLine1")}
                        <br/>
                        <span className="gradient-text">{t("hero.titleLine2")}</span>
                    </h1>

                    <p className="mx-auto mb-10 max-w-2xl text-lg text-muted-foreground sm:text-xl">
                        {t("hero.body")}
                    </p>

                    <div className="flex flex-col items-center justify-center gap-4 sm:flex-row">
                        <Link to={createPageUrl("Register")}>
                            <Button size="lg"
                                    className="bg-gradient-to-r from-primary to-accent text-primary-foreground hover:opacity-90 rounded-full gap-2 px-8 shadow-lg shadow-primary/20">
                                {t("cta.start")}
                                <ArrowRight className="h-4 w-4"/>
                            </Button>
                        </Link>
                        <Link to={createPageUrl("Login")}>
                            <Button variant="outline" size="lg"
                                    className="rounded-full border-border text-foreground hover:bg-secondary px-8">
                                {t("cta.signIn")}
                            </Button>
                        </Link>
                    </div>
                    <Link to={createPageUrl("Pricing")}
                          className="mt-4 inline-block text-sm font-medium text-muted-foreground underline-offset-4 hover:text-foreground hover:underline">
                        {t("cta.pricing")}
                    </Link>

                    <div className="mt-16 flex items-center justify-center gap-8 text-muted-foreground">
                        <div className="text-center">
                            <p className="text-2xl font-bold text-foreground">50K+</p>
                            <p className="text-xs">{t("stats.movies")}</p>
                        </div>
                        <div className="h-8 w-px bg-border"/>
                        <div className="text-center">
                            <p className="text-2xl font-bold text-foreground">32</p>
                            <p className="text-xs">{t("stats.emotions")}</p>
                        </div>
                        <div className="h-8 w-px bg-border"/>
                        <div className="text-center">
                            <p className="text-2xl font-bold text-foreground">100%</p>
                            <p className="text-xs">{t("stats.free")}</p>
                        </div>
                    </div>
                </motion.div>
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
                            className="group rounded-xl border border-border bg-card p-6 transition-all hover:border-primary/30 hover:shadow-lg hover:shadow-primary/5"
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
                            className="flex items-start gap-6 rounded-xl border border-border bg-card p-6"
                        >
              <span
                  className="flex h-12 w-12 flex-shrink-0 items-center justify-center rounded-lg bg-gradient-to-br from-primary to-accent text-lg font-bold text-primary-foreground">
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
                            className="rounded-xl border border-border bg-card p-6"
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
                    className="text-center rounded-2xl border border-border bg-gradient-to-b from-primary/5 to-transparent p-12"
                >
                    <Film className="mx-auto mb-4 h-10 w-10 text-primary"/>
                    <h2 className="mb-4 text-3xl font-bold">{t("final.title")}</h2>
                    <p className="mx-auto mb-8 max-w-lg text-muted-foreground">
                        {t("final.body")}
                    </p>
                    <Link to={createPageUrl("Register")}>
                        <Button size="lg"
                                className="bg-gradient-to-r from-primary to-accent text-primary-foreground hover:opacity-90 rounded-full gap-2 px-8 shadow-lg shadow-primary/20">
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