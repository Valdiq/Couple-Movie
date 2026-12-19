import React, {useCallback, useEffect, useState} from 'react';
import {motion} from 'framer-motion';
import {useTranslation} from 'react-i18next';
import {Link} from 'react-router-dom';
import {Clapperboard, Loader2, Lock, Sparkles, TrendingDown, TrendingUp, Upload, Star} from 'lucide-react';
import {tasteService} from '@/services/tasteService';
import {createPageUrl} from '@/utils';

// F-06: compatibility score (free) and taste insights (Duo for a couple, the host's Group plan for a group).
// Locked insights show a blurred sample and what is waiting, with an unlock link, instead of a dead end.

const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-primary to-accent px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl border border-border px-4 py-2 text-sm font-medium text-foreground transition-colors hover:bg-secondary";
const BAR_COLOURS = ['bg-primary', 'bg-accent', 'bg-green-400', 'bg-yellow-400', 'bg-sky-400', 'bg-pink-400', 'bg-orange-400', 'bg-violet-400', 'bg-teal-400', 'bg-red-400'];

function ScoreRing({score, label}) {
    const radius = 42;
    const circumference = 2 * Math.PI * radius;
    return (
        <div className="relative h-28 w-28 shrink-0" role="img" aria-label={label}>
            <svg viewBox="0 0 100 100" className="h-full w-full -rotate-90" aria-hidden="true">
                <circle cx="50" cy="50" r={radius} fill="none" strokeWidth="8" className="stroke-secondary"/>
                <circle cx="50" cy="50" r={radius} fill="none" strokeWidth="8" strokeLinecap="round"
                        className="stroke-primary" strokeDasharray={circumference}
                        strokeDashoffset={circumference * (1 - score / 100)}/>
            </svg>
            <span className="absolute inset-0 flex items-center justify-center text-3xl font-bold text-foreground" aria-hidden="true">
                {score}%
            </span>
        </div>
    );
}

function Sparkline({history, label}) {
    if (!history || history.length < 2) return null;
    const w = 120;
    const h = 32;
    const points = history.map((p, i) => `${(i / (history.length - 1)) * w},${h - (p.score / 100) * h}`).join(' ');
    return (
        <svg viewBox={`0 0 ${w} ${h}`} className="h-8 w-32" role="img" aria-label={label}>
            <polyline points={points} fill="none" strokeWidth="2" className="stroke-primary"/>
        </svg>
    );
}

function ShareBars({title, shares, members, labelOf, t}) {
    if (!shares?.length) return null;
    return (
        <div>
            <h4 className="mb-2 text-sm font-semibold text-foreground">{title}</h4>
            <ul className="space-y-2">
                {shares.map((s) => (
                    <li key={s.key}>
                        <p className="mb-1 text-xs text-muted-foreground">{labelOf(s.key)}</p>
                        <div className="space-y-1">
                            {s.percents.map((p, i) => (
                                <div key={i} className="flex items-center gap-2">
                                    <span className="sr-only">{t('insights.shareLabel', {name: members[i]?.label, percent: p})}</span>
                                    <div className="h-1.5 flex-1 overflow-hidden rounded-full bg-secondary" aria-hidden="true">
                                        <div className={`h-full rounded-full ${BAR_COLOURS[i % BAR_COLOURS.length]}`} style={{width: `${p}%`}}/>
                                    </div>
                                    <span className="w-9 text-right text-[11px] text-muted-foreground" aria-hidden="true">{p}%</span>
                                </div>
                            ))}
                        </div>
                    </li>
                ))}
            </ul>
        </div>
    );
}

function Insights({insights, members, group, t}) {
    const genre = (g) => t(`common:genres.${g}`, {defaultValue: g});
    const mood = (m) => t(`common:moods.${m}`, {defaultValue: m});
    const pick = insights.matchOfTheWeek;
    return (
        <div className="mt-6 space-y-6 border-t border-border pt-5">
            <h3 className="flex items-center gap-2 text-base font-semibold text-foreground">
                <Sparkles className="h-4 w-4 text-primary" aria-hidden="true"/>{t('insights.title')}
            </h3>
            <ul className="flex flex-wrap gap-3 text-xs text-muted-foreground" aria-label={t('insights.legend')}>
                {members.map((m, i) => (
                    <li key={m.id} className="flex items-center gap-1.5">
                        <span className={`h-2 w-2 rounded-full ${BAR_COLOURS[i % BAR_COLOURS.length]}`} aria-hidden="true"/>{m.label}
                    </li>
                ))}
            </ul>
            <div className="grid gap-6 md:grid-cols-3">
                <ShareBars title={t('insights.genres')} shares={insights.genres} members={members} labelOf={genre} t={t}/>
                <ShareBars title={t('insights.moods')} shares={insights.moods} members={members} labelOf={mood} t={t}/>
                <ShareBars title={t('insights.decades')} shares={insights.decades} members={members} labelOf={(d) => t('insights.decadeLabel', {decade: d.slice(0, 4)})} t={t}/>
            </div>

            {pick && (
                <div className="flex items-center gap-4 rounded-xl border border-primary/30 bg-primary/5 p-4">
                    {pick.poster && pick.poster !== 'N/A'
                        ? <img src={pick.poster} alt="" className="h-20 w-14 rounded-md object-cover" loading="lazy"/>
                        : <Clapperboard className="h-10 w-10 text-primary" aria-hidden="true"/>}
                    <div>
                        <p className="text-xs font-semibold uppercase tracking-wider text-primary">{t('insights.match')}</p>
                        <p className="text-base font-semibold text-foreground">{pick.title}{pick.year ? ` (${pick.year})` : ''}</p>
                        <p className="text-xs text-muted-foreground">{t(group ? 'insights.matchHintGroup' : 'insights.matchHint')}</p>
                    </div>
                </div>
            )}

            <div className="grid gap-6 md:grid-cols-2">
                <div>
                    <h4 className="mb-1 text-sm font-semibold text-foreground">{t('insights.bridges')}</h4>
                    <p className="mb-2 text-xs text-muted-foreground">{t(group ? 'insights.bridgesHintGroup' : 'insights.bridgesHint')}</p>
                    {insights.bridges.length === 0 ? <p className="text-sm text-muted-foreground">{t('insights.none')}</p> : (
                        <ul className="space-y-2">
                            {insights.bridges.map((b) => (
                                <li key={`${b.imdbId}-${b.lovedBy}`} className="flex items-center gap-3">
                                    {b.poster && b.poster !== 'N/A'
                                        ? <img src={b.poster} alt="" className="h-12 w-8 rounded object-cover" loading="lazy"/>
                                        : <Star className="h-5 w-5 text-yellow-400" aria-hidden="true"/>}
                                    <div>
                                        <p className="text-sm font-medium text-foreground">{b.title}{b.year ? ` (${b.year})` : ''}</p>
                                        <p className="text-xs text-muted-foreground">{t('insights.lovedBy', {name: members[b.lovedBy]?.label})}</p>
                                    </div>
                                </li>
                            ))}
                        </ul>
                    )}
                </div>
                <div>
                    <h4 className="mb-2 text-sm font-semibold text-foreground">{t('insights.people')}</h4>
                    {insights.people.length === 0 ? <p className="text-sm text-muted-foreground">{t('insights.none')}</p> : (
                        <ul className="space-y-1.5">
                            {insights.people.map((p) => (
                                <li key={`${p.role}-${p.name}`} className="text-sm text-foreground">
                                    {p.name} <span className="text-xs text-muted-foreground">· {t(p.role === 'DIRECTOR' ? 'insights.director' : 'insights.actor')}</span>
                                </li>
                            ))}
                        </ul>
                    )}
                </div>
            </div>
        </div>
    );
}

function Locked({report, group, t}) {
    const teaser = report.teaser || {sharedGenres: 0, bridges: 0, people: 0};
    return (
        <div className="relative mt-6 overflow-hidden rounded-xl border border-border p-5">
            <div className="pointer-events-none select-none space-y-2 blur-[3px]" aria-hidden="true">
                <p className="text-sm text-foreground">{t('locked.sample1')}</p>
                <p className="text-sm text-foreground">{t('locked.sample2')}</p>
                <div className="h-1.5 w-2/3 rounded-full bg-primary"/>
                <div className="h-1.5 w-1/2 rounded-full bg-accent"/>
            </div>
            <div className="relative mt-4 space-y-3">
                <p className="flex items-center gap-2 text-sm font-semibold text-foreground">
                    <Lock className="h-4 w-4 text-primary" aria-hidden="true"/>{t('locked.title')}
                </p>
                <p className="text-sm text-muted-foreground">
                    {t('locked.teaser', {genres: teaser.sharedGenres, bridges: teaser.bridges, people: teaser.people})}
                </p>
                <p className="text-sm text-muted-foreground">{t(group ? 'locked.bodyGroup' : 'locked.body')}</p>
                <Link to={createPageUrl('Pricing')} className={primaryButton}>
                    {t(report.unlockPlan === 'GROUP' ? 'locked.group' : 'locked.duo')}
                </Link>
            </div>
        </div>
    );
}

export default function CompatibilityPanel({groupId}) {
    const {t} = useTranslation(['taste', 'common']);
    const group = groupId != null;
    const [report, setReport] = useState(null);
    const [state, setState] = useState('loading');

    const load = useCallback(async () => {
        setState('loading');
        try {
            setReport(group ? await tasteService.group(groupId) : await tasteService.couple());
            setState('ready');
        } catch (e) {
            setState(e?.response?.status === 404 ? 'hidden' : 'error');
        }
    }, [group, groupId]);

    useEffect(() => {
        load();
    }, [load]);

    if (state === 'hidden') return null;

    const members = (report?.members || []).map((m) => ({...m, label: m.you ? t('you') : m.name}));
    const reasonKey = group ? 'reasonsGroup' : 'reasons';
    const reasonText = (r) => t(`${reasonKey}.${r.type}`, {
        genre: r.genre ? t(`common:genres.${r.genre}`, {defaultValue: r.genre}) : undefined,
        decade: r.decade?.slice(0, 4), n: r.count, percent: r.percent,
    });

    return (
        <motion.section initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{duration: 0.25, ease: 'easeOut'}}
                        aria-labelledby="taste-title" className="rounded-2xl border border-border bg-card p-5">
            <h2 id="taste-title" className="mb-4 flex items-center gap-2 text-lg font-semibold text-foreground">
                <Sparkles className="h-5 w-5 text-primary" aria-hidden="true"/>{t('title')}
            </h2>

            {state === 'loading' && (
                <p role="status" className="flex items-center gap-2 text-sm text-muted-foreground">
                    <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>{t('loading')}
                </p>
            )}

            {state === 'error' && (
                <div role="alert" className="flex flex-wrap items-center gap-3 text-sm text-muted-foreground">
                    {t('error')}
                    <button type="button" onClick={load} className={secondaryButton}>{t('retry')}</button>
                </div>
            )}

            {state === 'ready' && report.status === 'COLD_START' && (
                <div className="space-y-3">
                    <p className="font-medium text-foreground">{t('cold.title')}</p>
                    <p className="text-sm text-muted-foreground">{t(group ? 'cold.bodyGroup' : 'cold.body', {n: report.minFilms})}</p>
                    <ul className="space-y-1 text-sm">
                        {members.map((m) => (
                            <li key={m.id} className={m.ready ? 'text-green-400' : 'text-muted-foreground'}>
                                {t('cold.progress', {name: m.label, films: Math.min(m.films, report.minFilms), n: report.minFilms})}
                            </li>
                        ))}
                    </ul>
                    <div className="flex flex-wrap gap-3">
                        <Link to={createPageUrl('Favorites')} className={primaryButton}><Star className="h-4 w-4" aria-hidden="true"/>{t('cold.rate')}</Link>
                        <Link to={createPageUrl('Import')} className={secondaryButton}><Upload className="h-4 w-4" aria-hidden="true"/>{t('cold.import')}</Link>
                    </div>
                </div>
            )}

            {state === 'ready' && report.status === 'READY' && (
                <>
                    <div className="flex flex-col gap-5 sm:flex-row sm:items-center">
                        <ScoreRing score={report.score} label={t('scoreLabel', {score: report.score})}/>
                        <div className="flex-1 space-y-2">
                            <ul className="space-y-1">
                                {report.reasons.map((r) => (
                                    <li key={r.type} className="text-base text-foreground">{reasonText(r)}</li>
                                ))}
                            </ul>
                            <div className="flex flex-wrap items-center gap-3">
                                {report.change != null && (
                                    <span className="inline-flex items-center gap-1 text-xs text-muted-foreground">
                                        {report.change > 0 && <TrendingUp className="h-3.5 w-3.5 text-green-400" aria-hidden="true"/>}
                                        {report.change < 0 && <TrendingDown className="h-3.5 w-3.5 text-destructive" aria-hidden="true"/>}
                                        {report.change === 0 ? t('change.same')
                                            : t(report.change > 0 ? 'change.up' : 'change.down', {n: Math.abs(report.change)})}
                                    </span>
                                )}
                                <Sparkline history={report.history} label={t('historyLabel', {
                                    n: report.history?.length, first: report.history?.[0]?.score,
                                    last: report.history?.[report.history.length - 1]?.score,
                                })}/>
                            </div>
                        </div>
                    </div>
                    {report.insightsUnlocked && report.insights
                        ? <Insights insights={report.insights} members={members} group={group} t={t}/>
                        : <Locked report={report} group={group} t={t}/>}
                </>
            )}
        </motion.section>
    );
}
