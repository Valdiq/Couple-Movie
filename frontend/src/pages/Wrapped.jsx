import React, {useCallback, useEffect, useRef, useState} from 'react';
import {motion} from 'framer-motion';
import {useTranslation} from 'react-i18next';
import {Link, useLocation, useSearchParams} from 'react-router-dom';
import {pricingUrl} from '@/lib/planPrompt';
import {CalendarClock, Clapperboard, Link2, Loader2, Play, Users} from 'lucide-react';
import {useAuth} from '@/lib/AuthContext';
import {createPageUrl} from '@/utils';
import {wrappedService} from '@/services/wrappedService';
import WrappedStory from '@/components/wrapped/WrappedStory';
import Scene, {themeOf} from '@/components/wrapped/scenes';
import {cardModel, wordsFor} from '@/components/wrapped/cardModel';

// F-08: a person's own Wrapped (/Wrapped?mine=1), Couple Wrapped (/Wrapped) and Group Wrapped (/Wrapped?group=12), for
// ?year=2025 or the newest open year. The link is private by design: the page only loads for the person, the couple or
// the group's members (the API answers 404).

const HOME = {ME: ['Favorites', 'toFavorites'], COUPLE: ['Couple', 'toCouple'], GROUP: ['Group', 'toGroup']};

const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl glass px-4 py-2 text-sm font-medium text-foreground transition-colors hover:bg-white/10";

function Centered({children}) {
    return <div className="flex min-h-[60vh] flex-col items-center justify-center gap-4 text-center">{children}</div>;
}

/** The first story as a poster with the button that starts them all. */
function Cover({report, onPlay, t}) {
    const first = report.cards[0];
    const theme = themeOf(first.type);
    const say = wordsFor(t, report.kind);
    return (
        <div className="overflow-hidden rounded-2xl" style={{background: theme.bg, color: theme.ink}}>
            <div className="h-72 overflow-hidden sm:h-80"><Scene type={first.type} data={first.data} report={report}/></div>
            <div className="relative space-y-4 p-5 pt-3" style={{background: theme.bg}}>
                <h2 className="text-2xl font-bold">{cardModel(first, report, t).title}</h2>
                <button type="button" onClick={onPlay} className={`${primaryButton} min-h-12 w-full text-base`}>
                    <Play className="h-5 w-5 fill-current" aria-hidden="true"/>{say('play')}
                </button>
            </div>
        </div>
    );
}

export default function Wrapped() {
    const {t, i18n} = useTranslation(['wrapped', 'common']);
    const {user, isLoading} = useAuth();
    const [params, setParams] = useSearchParams();
    const groupId = params.get('group');
    const mine = groupId == null && params.get('mine') != null;
    const kind = groupId != null ? 'GROUP' : mine ? 'ME' : 'COUPLE';
    const say = wordsFor(t, kind);
    const year = params.get('year');
    const from = params.get('from');
    const to = params.get('to');
    const [report, setReport] = useState(null);
    const [state, setState] = useState('loading');
    const [hideNames, setHideNames] = useState(false);
    const [copied, setCopied] = useState('');
    // The way in from the Couple and Group pages starts the stories at once; closing them shows this page.
    const location = useLocation();
    const autoplay = useRef(Boolean(location.state?.play));
    const [playing, setPlaying] = useState(false);

    const load = useCallback(async () => {
        setState('loading');
        try {
            const period = {year, from, to};
            const loaded = groupId ? await wrappedService.group(groupId, period)
                : mine ? await wrappedService.mine(period) : await wrappedService.couple(period);
            setReport(loaded);
            if (autoplay.current && loaded.status === 'READY') setPlaying(true);
            autoplay.current = false;
            setState('ready');
        } catch (e) {
            const status = e?.response?.status;
            setState(status === 404 ? 'notFound' : status === 400 || status === 403 ? 'badPeriod' : 'error');
        }
    }, [groupId, mine, year, from, to]);

    useEffect(() => {
        if (user) load();
    }, [user, load]);

    if (isLoading) {
        return <Centered><Loader2 className="h-8 w-8 animate-spin text-primary" aria-hidden="true"/></Centered>;
    }
    if (!user) {
        return (
            <Centered>
                <h1 className="text-2xl font-bold text-foreground">{say('loginPrompt')}</h1>
                <a href="/login" className={primaryButton}>{t('common:actions.logIn')}</a>
            </Centered>
        );
    }

    const whose = groupId ? {group: groupId} : mine ? {mine: '1'} : {};
    const pickYear = (value) => setParams({...whose, year: value});
    const copyLink = async () => {
        const path = `${window.location.origin}/Wrapped?${new URLSearchParams({
            ...whose,
            ...(report?.period?.year ? {year: String(report.period.year)} : {}),
        })}`;
        try {
            await navigator.clipboard.writeText(path);
            setCopied(say('link.copied'));
        } catch {
            setCopied(t('link.failed'));
        }
    };
    const date = (iso) => new Intl.DateTimeFormat(i18n.language, {day: 'numeric', month: 'long', year: 'numeric'})
        .format(new Date(`${iso}T12:00:00Z`));
    const years = report?.availableYears || [];
    const [homePage, homeText] = HOME[kind];
    const home = <Link to={createPageUrl(homePage)} className={secondaryButton}>{t(homeText)}</Link>;

    return (
        <div className="min-h-screen pb-10">
            <div className="mx-auto max-w-xl px-4 py-6 sm:px-6">
                <motion.div initial={{opacity: 0, y: 12}} animate={{opacity: 1, y: 0}}
                            transition={{duration: 0.25, ease: 'easeOut'}} className="mb-5">
                    <h1 className="text-3xl font-bold text-foreground sm:text-4xl">
                        {say('title')}
                    </h1>
                    <p className="mt-1 text-sm text-muted-foreground">{say('subtitle')}</p>
                </motion.div>

                {state === 'loading' && (
                    <p role="status" className="flex items-center gap-2 text-sm text-muted-foreground">
                        <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>{say('loading')}
                    </p>
                )}

                {state === 'error' && (
                    <div role="alert" className="flex flex-wrap items-center gap-3 text-sm text-muted-foreground">
                        {t('error')}
                        <button type="button" onClick={load} className={secondaryButton}>{t('retry')}</button>
                    </div>
                )}

                {state === 'badPeriod' && (
                    <div role="alert" className="space-y-3 text-sm text-muted-foreground">
                        <p>{t('badPeriod')}</p>
                        <button type="button" onClick={() => setParams(whose)}
                                className={secondaryButton}>{t('latest')}</button>
                    </div>
                )}

                {state === 'notFound' && (
                    <div className="space-y-3 rounded-2xl panel p-5">
                        <p className="flex items-center gap-2 font-medium text-foreground">
                            <Users className="h-4 w-4 text-primary" aria-hidden="true"/>
                            {say('notFound')}
                        </p>
                        <div className="flex flex-wrap gap-3">
                            {home}
                            {kind === 'COUPLE' && (
                                <button type="button" onClick={() => setParams({mine: '1', ...(year ? {year} : {})})} className={secondaryButton}>
                                    {t('toMine')}
                                </button>
                            )}
                        </div>
                    </div>
                )}

                {state === 'ready' && report && (
                    <div className="space-y-5">
                        <div className="flex flex-wrap items-end gap-4">
                            {years.length > 0 && report.period?.year && (
                                <div className="flex flex-col gap-1">
                                    <label htmlFor="wrapped-year" className="text-xs font-medium text-muted-foreground">{t('year')}</label>
                                    <select id="wrapped-year" value={String(report.period.year)}
                                            onChange={(e) => pickYear(e.target.value)}
                                            className="cursor-pointer rounded-xl glass px-3 py-2 text-sm text-foreground">
                                        {(years.includes(report.period.year) ? years : [report.period.year, ...years]).map((y) => (
                                            <option key={y} value={y}>{y}</option>
                                        ))}
                                    </select>
                                </div>
                            )}
                            {report.status === 'READY' && kind !== 'ME' && (
                                <label className="flex cursor-pointer items-center gap-2 pb-2 text-sm text-foreground">
                                    <input type="checkbox" checked={hideNames} onChange={(e) => setHideNames(e.target.checked)}
                                           className="h-4 w-4 cursor-pointer accent-primary"/>
                                    {t('hideNames')}
                                </label>
                            )}
                        </div>

                        {report.status === 'NOT_READY' && (
                            <div className="space-y-2 rounded-2xl panel p-5">
                                <p className="flex items-center gap-2 font-medium text-foreground">
                                    <CalendarClock className="h-4 w-4 text-primary" aria-hidden="true"/>
                                    {t('notReady', {year: report.period.year, date: date(report.availableFrom)})}
                                </p>
                                <p className="text-sm text-muted-foreground">{say(years.length ? 'notReadyPast' : 'notReadyFirst')}</p>
                            </div>
                        )}

                        {report.status === 'EMPTY' && (
                            <div className="space-y-3 rounded-2xl panel p-5">
                                <p className="flex items-center gap-2 font-medium text-foreground">
                                    <Clapperboard className="h-4 w-4 text-primary" aria-hidden="true"/>
                                    {say('empty', {period: report.period.year || t('customPeriod', report.period)})}
                                </p>
                                <p className="text-sm text-muted-foreground">{say('emptyHint')}</p>
                                {home}
                            </div>
                        )}

                        {report.status === 'READY' && (
                            <>
                                {!report.full && (
                                    <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-primary/30 bg-primary/5 p-3 text-sm text-foreground">
                                        <p className="min-w-0 flex-1 basis-56">{say('shortVersion')}</p>
                                        <Link to={pricingUrl('WRAPPED')} className="inline-flex min-h-11 cursor-pointer items-center rounded-md bg-primary px-4 py-2 font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background">
                                            {t(`locked.${report.unlockPlan.toLowerCase()}`)}
                                        </Link>
                                    </div>
                                )}
                                <Cover report={report} t={t} onPlay={() => setPlaying(true)}/>
                                <WrappedStory report={report} hideNames={hideNames} open={playing} onOpenChange={setPlaying} t={t}/>
                                <div className="space-y-2 rounded-2xl panel p-4">
                                    <button type="button" onClick={copyLink} className={secondaryButton}>
                                        <Link2 className="h-4 w-4" aria-hidden="true"/>{t('link.copy')}
                                    </button>
                                    <p className="text-xs text-muted-foreground">{say('link.private')}</p>
                                    {copied && <p role="status" className="text-xs text-foreground">{copied}</p>}
                                </div>
                            </>
                        )}
                    </div>
                )}
            </div>
        </div>
    );
}
