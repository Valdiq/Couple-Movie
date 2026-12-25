import React, {useState} from 'react';
import {useSearchParams} from 'react-router-dom';
import {useQuery} from '@tanstack/react-query';
import {useTranslation} from 'react-i18next';
import {Copy, Check, Loader2} from 'lucide-react';
import {currentLanguage} from '@/i18n';
import {useAuth} from '@/lib/AuthContext';
import PageNotFound from '@/lib/PageNotFound';
import SafetyPanel from '@/components/safety/SafetyPanel';
import SystemPanel from '@/components/system/SystemPanel';
import {planInterestService} from '@/services/planInterestService';

const PRESSES = ['SOLO:MONTH', 'SOLO:YEAR', 'DUO:MONTH', 'DUO:YEAR', 'GROUP:MONTH'];
/** The rows of the weekly table and, without the first two, the tiles of this week. */
const METRICS = ['newUsers', 'activePeople', 'couples', 'returningCouples', 'reachedLimit', 'sawPrices', 'pressed'];
const AFTER_PRESSES = ['leftEmail'];
const TILES = ['newUsers', 'couples', 'returningCouples', 'reachedLimit', 'sawPrices', 'pressed', 'leftEmail'];
const EMAIL_COLUMNS = ['email', 'plans', 'since'];

const card = 'rounded-2xl panel p-5';
const button = 'inline-flex cursor-pointer items-center gap-2 rounded-xl border border-border px-4 py-2 text-sm font-semibold text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary';
const dash = '–';

const day = (value, options = {day: 'numeric', month: 'short'}) =>
    new Date(value.length === 10 ? `${value}T00:00:00Z` : `${value}Z`)
        .toLocaleDateString(currentLanguage(), {timeZone: 'UTC', ...options});
const longDay = (value) => day(value, {day: 'numeric', month: 'long', year: 'numeric'});

function Report({data}) {
    const {t} = useTranslation('stats');
    const [copied, setCopied] = useState(false);
    const planName = (plan) => t(`pricing:plans.${plan.toLowerCase()}.name`);
    const pressName = (key) => {
        const [plan, period] = key.split(':');
        return t(`press.${period}`, {plan: planName(plan)});
    };
    const {weeks, sources, answers, emails} = data;
    const most = Math.max(1, ...sources.map((s) => s.pressed));

    const copy = async () => {
        await navigator.clipboard.writeText(emails.map((e) => e.email).join(', '));
        setCopied(true);
        setTimeout(() => setCopied(false), 2500);
    };
    const row = (key, label, value, sub = false) => (
        <tr key={key} className="border-t border-border">
            <th scope="row" className={`sticky left-0 z-10 bg-popover p-3 text-left font-medium ${sub ? 'pl-6 text-muted-foreground' : 'text-foreground'}`}>{label}</th>
            {weeks.map((w) => (
                <td key={w.start} className={`whitespace-nowrap p-3 text-right tabular-nums ${value(w) ? 'text-foreground' : 'text-muted-foreground'}`}>{value(w)}</td>
            ))}
        </tr>
    );

    return (
        <div className="space-y-8">
            {weeks.length === 0 ? <p className={`${card} text-muted-foreground`}>{t('empty')}</p> : (
                <>
                    <section aria-labelledby="stats-now">
                        <h2 id="stats-now" className="mb-3 text-xl font-bold text-foreground">{t('thisWeek')}</h2>
                        <dl className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-7">
                            {TILES.map((key) => (
                                <div key={key} className="flex flex-col-reverse justify-end rounded-2xl panel p-4">
                                    <dt className="mt-1 text-xs leading-snug text-muted-foreground">{t(`metrics.${key}`)}</dt>
                                    <dd className="text-3xl font-bold text-foreground" data-testid={`tile-${key}`}>{weeks[0][key]}</dd>
                                </div>
                            ))}
                        </dl>
                    </section>

                    <div>
                        <h2 id="stats-weeks" className="text-xl font-bold text-foreground">{t('weekly')}</h2>
                        <p className="mb-3 mt-1 text-sm text-muted-foreground">{t('since', {date: longDay(data.countingSince)})}</p>
                        <div tabIndex={0} role="region" aria-labelledby="stats-weeks"
                             className="relative overflow-x-auto rounded-2xl border border-border bg-popover focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary">
                            <table className="w-full text-sm">
                                <thead>
                                <tr>
                                    <th scope="col" className="sticky left-0 z-10 min-w-40 bg-popover p-3 text-left font-semibold text-muted-foreground sm:min-w-64">{t('metric')}</th>
                                    {weeks.map((w) => (
                                        <th key={w.start} scope="col" className="whitespace-nowrap p-3 text-right font-semibold text-muted-foreground">
                                            <span aria-hidden="true">{day(w.start)}</span>
                                            <span className="sr-only">{t('weekOf', {date: longDay(w.start)})}</span>
                                        </th>
                                    ))}
                                </tr>
                                </thead>
                                <tbody>
                                {METRICS.map((key) => row(key, t(`metrics.${key}`), (w) => w[key]))}
                                {PRESSES.map((key) => row(key, pressName(key), (w) => w.presses[key] || 0, true))}
                                {AFTER_PRESSES.map((key) => row(key, t(`metrics.${key}`), (w) => w[key]))}
                                </tbody>
                            </table>
                        </div>
                    </div>

                    <section aria-labelledby="stats-sources" className={card}>
                        <h2 id="stats-sources" className="text-xl font-bold text-foreground">{t('sources.title')}</h2>
                        <p className="mb-4 mt-1 text-sm text-muted-foreground">{t('sources.note')}</p>
                        {sources.length === 0 ? <p className="text-sm text-muted-foreground">{t('sources.none')}</p> : (
                            <table className="w-full text-sm">
                                <thead>
                                <tr className="text-xs text-muted-foreground">
                                    <th scope="col" className="pb-2 pr-3 text-left font-semibold">{t('sources.name')}</th>
                                    <th scope="col" className="pb-2 pr-3 text-left font-semibold sm:w-1/2">{t('sources.pressed')}</th>
                                    <th scope="col" className="pb-2 text-right font-semibold">{t('sources.reached')}</th>
                                </tr>
                                </thead>
                                <tbody>
                                {sources.map((s) => (
                                    <tr key={s.source || 'direct'} className="border-t border-border">
                                        <th scope="row" className="py-3 pr-3 text-left font-medium text-foreground">
                                            {s.source ? t(`sources.names.${s.source}`) : t('sources.direct')}
                                        </th>
                                        <td className="py-3 pr-3">
                                            <span className="flex items-center gap-2">
                                                {s.pressed > 0 && <span aria-hidden="true" className="h-3 min-w-1 rounded-r bg-primary" style={{width: `${s.pressed / most * 80}%`}}/>}
                                                <span className="tabular-nums text-foreground">{s.pressed}</span>
                                            </span>
                                        </td>
                                        <td className="py-3 text-right tabular-nums text-muted-foreground">{s.reached ?? dash}</td>
                                    </tr>
                                ))}
                                </tbody>
                            </table>
                        )}
                    </section>
                </>
            )}

            <section aria-labelledby="stats-answers" className={card}>
                <h2 id="stats-answers" className="mb-4 text-xl font-bold text-foreground">{t('answers.title')}</h2>
                {answers.length === 0 ? <p className="text-sm text-muted-foreground">{t('answers.none')}</p> : (
                    <ul className="space-y-4">
                        {answers.map((a, i) => (
                            <li key={`${a.at}-${i}`} className="border-l-2 border-primary/50 pl-4">
                                <p className="whitespace-pre-line break-words text-foreground">{a.text}</p>
                                <p className="mt-1 text-xs text-muted-foreground">{[planName(a.plan), day(a.at)].join(' · ')}</p>
                            </li>
                        ))}
                    </ul>
                )}
            </section>

            <section aria-labelledby="stats-emails" className={card}>
                <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
                    <h2 id="stats-emails" className="text-xl font-bold text-foreground">{t('emails.title')}</h2>
                    {emails.length > 0 && (
                        <button type="button" onClick={copy} className={button}>
                            {copied ? <Check className="h-4 w-4 text-primary" aria-hidden="true"/> : <Copy className="h-4 w-4" aria-hidden="true"/>}
                            <span aria-live="polite">{copied ? t('emails.copied') : t('emails.copy')}</span>
                        </button>
                    )}
                </div>
                {emails.length === 0 ? <p className="text-sm text-muted-foreground">{t('emails.none')}</p> : (
                    <table className="w-full text-sm">
                        <thead>
                        <tr className="text-xs text-muted-foreground">
                            {EMAIL_COLUMNS.map((c) => <th key={c} scope="col" className="pb-2 pr-3 text-left font-semibold">{t(`emails.${c}`)}</th>)}
                        </tr>
                        </thead>
                        <tbody>
                        {emails.map((e) => (
                            <tr key={e.email} className="border-t border-border">
                                <td className="break-all py-3 pr-3 text-foreground">{e.email}</td>
                                <td className="py-3 pr-3 text-muted-foreground">{e.plans.map(planName).join(', ')}</td>
                                <td className="whitespace-nowrap py-3 text-muted-foreground">{day(e.since)}</td>
                            </tr>
                        ))}
                        </tbody>
                    </table>
                )}
            </section>
        </div>
    );
}

const TABS = {statistics: 'stats:title', system: 'system:title', safety: 'safety:title'};

function Tabs({tab, onChange}) {
    const {t} = useTranslation(['stats', 'system', 'safety']);
    const keys = Object.keys(TABS);
    const move = (e) => {
        if (!['ArrowLeft', 'ArrowRight'].includes(e.key)) return;
        const next = keys[(keys.indexOf(tab) + (e.key === 'ArrowRight' ? 1 : keys.length - 1)) % keys.length];
        onChange(next);
        document.getElementById(`tab-${next}`)?.focus();
    };
    return (
        <div role="tablist" aria-label={t('stats:tabs')} onKeyDown={move} className="mb-6 flex flex-wrap gap-x-6 border-b border-border">
            {keys.map((key) => (
                <button key={key} id={`tab-${key}`} type="button" role="tab" aria-selected={tab === key} aria-controls="stats-panel" tabIndex={tab === key ? 0 : -1}
                        onClick={() => onChange(key)}
                        className={`-mb-px min-h-11 cursor-pointer border-b-2 text-base font-semibold transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary ${tab === key ? 'border-primary text-foreground' : 'border-transparent text-muted-foreground hover:text-foreground'}`}>
                    {t(TABS[key])}
                </button>
            ))}
        </div>
    );
}

function StatisticsPanel() {
    const {t} = useTranslation('stats');
    const [withoutMe, setWithoutMe] = useState(false);
    const {data, isError, refetch} = useQuery({
        queryKey: ['statistics', withoutMe],
        queryFn: () => planInterestService.statistics(withoutMe),
        placeholderData: (previous) => previous,
    });

    return (
        <>
            <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
                <p className="max-w-2xl text-sm text-muted-foreground">{t('intro')}</p>
                <label className="flex cursor-pointer items-center gap-2 text-sm text-foreground">
                    <input type="checkbox" checked={withoutMe} onChange={(e) => setWithoutMe(e.target.checked)}
                           className="h-4 w-4 cursor-pointer accent-primary focus-visible:ring-2 focus-visible:ring-ring"/>
                    {t('withoutMe')}
                </label>
            </div>
            {data ? <Report data={data}/> : isError ? (
                <div role="alert" className={`${card} text-center`}>
                    <p className="mb-4 text-foreground">{t('loadError')}</p>
                    <button type="button" className={button} onClick={() => refetch()}>{t('retry')}</button>
                </div>
            ) : (
                <p role="status" className="flex justify-center py-16">
                    <Loader2 className="h-8 w-8 animate-spin text-primary" aria-hidden="true"/><span className="sr-only">{t('loading')}</span>
                </p>
            )}
        </>
    );
}

/** The owner's private page (role ADMIN; the server checks it too). Anyone else gets the normal "not found". */
export default function Statistics() {
    const {t} = useTranslation(['stats', 'system', 'safety']);
    const {user} = useAuth();
    const [params, setParams] = useSearchParams();
    const tab = Object.keys(TABS).find((key) => key === params.get('tab')) || 'statistics';
    if (user?.role !== 'ADMIN') return <PageNotFound/>;

    return (
        <div className="mx-auto max-w-6xl px-4 py-8 lg:px-8">
            <h1 className="mb-4 text-3xl font-bold text-foreground">{t(TABS[tab])}</h1>
            <Tabs tab={tab} onChange={(key) => setParams(key === 'statistics' ? {} : {tab: key}, {replace: true})}/>
            {/* Only the open tab is on the page, so System asks for nothing until it is opened. */}
            <div id="stats-panel" role="tabpanel" aria-labelledby={`tab-${tab}`}>
                {tab === 'system' ? <SystemPanel/> : tab === 'safety' ? <SafetyPanel/> : <StatisticsPanel/>}
            </div>
        </div>
    );
}
