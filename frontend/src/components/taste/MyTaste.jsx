import React, {useCallback, useEffect, useRef, useState} from 'react';
import {useTranslation} from 'react-i18next';
import {Link} from 'react-router-dom';
import {Lock, Sparkles, TrendingDown, TrendingUp} from 'lucide-react';
import PanelSection from '@/components/space/PanelSection';
import {tasteService} from '@/services/tasteService';
import {pricingUrl} from '@/lib/planPrompt';

// The person's own taste on the Favorites page: the full profile with Solo or Duo, else one true fact from it and what
// else there is. The basic numbers above it are free for everyone.

const heading = 'mb-2 text-sm font-semibold text-foreground';

function Bars({title, shares, labelOf}) {
    if (!shares.length) return null;
    const most = shares[0].percent || 1;
    return (
        <div>
            <h3 className={heading}>{title}</h3>
            <ul className="space-y-1.5">
                {shares.map((s) => (
                    <li key={s.key} className="relative flex justify-between gap-3 overflow-hidden rounded-md bg-night/40 px-2.5 py-1 text-sm text-foreground">
                        <span aria-hidden="true" className="absolute inset-y-0 left-0 bg-secondary" style={{width: `${(s.percent / most) * 100}%`}}/>
                        <span className="relative min-w-0 truncate">{labelOf(s.key)}</span>
                        <span className="relative tabular-nums">{s.percent}%</span>
                    </li>
                ))}
            </ul>
        </div>
    );
}

function Names({title, names, t}) {
    return (
        <div>
            <h3 className={heading}>{title}</h3>
            {names.length === 0 ? <p className="text-sm text-muted-foreground">{t('taste.none')}</p> : (
                <ol className="space-y-1.5 text-sm text-foreground">
                    {names.map((n) => (
                        <li key={n.name} className="flex justify-between gap-3">
                            <span className="min-w-0 truncate">{n.name}</span>
                            <span className="shrink-0 text-muted-foreground">{t('taste.films', {count: n.films})}</span>
                        </li>
                    ))}
                </ol>
            )}
        </div>
    );
}

export default function MyTaste({films}) {
    const {t} = useTranslation(['favorites', 'taste', 'common']);
    const [report, setReport] = useState(null);
    const [failed, setFailed] = useState(false);

    const load = useCallback(async () => {
        setFailed(false);
        try {
            setReport(await tasteService.me());
        } catch {
            setFailed(true);
        }
    }, []);

    // `films` changes when a film is added, removed or rated; that change needs a moment to reach the server.
    const first = useRef(true);
    useEffect(() => {
        const timer = setTimeout(load, first.current ? 0 : 1500);
        first.current = false;
        return () => clearTimeout(timer);
    }, [load, films]);

    if (!report && !failed) return null;
    const genre = (g) => t(`common:genres.${g}`, {defaultValue: g});
    const decade = (d) => t('taste:insights.decadeLabel', {decade: d.slice(0, 4)});
    const {profile, preview} = report || {};

    return (
        <PanelSection id="favorites-taste" titleId="my-taste-title" title={t('taste.title')} icon={Sparkles}>
            {failed && (
                <p role="alert" className="flex flex-wrap items-center gap-3 text-sm text-muted-foreground">
                    {t('taste.error')}
                    <button type="button" onClick={load} className="cursor-pointer rounded-md glass px-4 py-2 font-medium text-foreground hover:bg-white/10">{t('common:actions.tryAgain')}</button>
                </p>
            )}
            {!failed && report.status === 'COLD_START' && (
                <p className="text-sm text-muted-foreground">{t('taste.cold', {n: report.minFilms, films: report.films})}</p>
            )}
            {!failed && preview && (
                <div className="space-y-3">
                    {preview.topDecade && <p className="font-display text-xl font-bold text-foreground">{t('taste.topDecade', {decade: decade(preview.topDecade)})}</p>}
                    <div className="space-y-1 text-sm text-muted-foreground">
                        <p className="flex items-center gap-2 font-semibold text-foreground"><Lock className="h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>{t('taste.locked')}</p>
                        <p>{t('taste.lockedBody')}</p>
                    </div>
                    <Link to={pricingUrl('TASTE')} className="inline-flex min-h-11 cursor-pointer items-center rounded-md bg-primary px-5 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90">
                        {t('taste.plans')}
                    </Link>
                </div>
            )}
            {!failed && profile && (
                <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
                    <Bars title={t('taste.genres')} shares={profile.genres} labelOf={genre}/>
                    <Bars title={t('taste.decades')} shares={profile.decades} labelOf={decade}/>
                    <Names title={t('taste.directors')} names={profile.directors} t={t}/>
                    <Names title={t('taste.actors')} names={profile.actors} t={t}/>
                    <div className="sm:col-span-2 lg:col-span-4">
                        <h3 className={heading}>{t('taste.changes')}</h3>
                        {profile.changes.length === 0 ? <p className="text-sm text-muted-foreground">{t('taste.noChanges')}</p> : (
                            <>
                                <ul className="flex flex-wrap gap-2">
                                    {profile.changes.map((c) => {
                                        const Icon = c.now > c.before ? TrendingUp : TrendingDown;
                                        return (
                                            <li key={c.genre} className="flex items-center gap-2 rounded-md bg-night/40 px-3 py-2 text-sm text-foreground">
                                                <Icon className={`h-4 w-4 shrink-0 ${c.now > c.before ? 'text-lamp' : 'text-primary'}`} aria-hidden="true"/>
                                                {t(c.now > c.before ? 'taste.more' : 'taste.less', {genre: genre(c.genre), before: c.before, now: c.now})}
                                            </li>
                                        );
                                    })}
                                </ul>
                                <p className="mt-2 text-xs text-muted-foreground">{t('taste.changesHint')}</p>
                            </>
                        )}
                    </div>
                </div>
            )}
        </PanelSection>
    );
}
