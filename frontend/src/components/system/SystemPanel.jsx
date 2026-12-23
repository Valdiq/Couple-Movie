import React, {useEffect, useState} from 'react';
import {useTranslation} from 'react-i18next';
import {keepPreviousData, useQuery} from '@tanstack/react-query';
import {Activity, AlertTriangle, CheckCircle2, Database, HeartPulse, Loader2, PauseCircle, RefreshCw, Sparkles, Wallet, XCircle} from 'lucide-react';
import {systemService} from '@/services/systemService';
import {cn} from '@/lib/utils';
import BarChart from './BarChart';

// The admin System tab: traffic, costs, AI, database limits and uptime. It loads only while it is open, and stops
// refreshing by itself after a while: every request wakes the server and the database, whose free hours are limited.

const RANGES = ['HOUR', 'DAY', 'WEEK', 'MONTH'];
export const REFRESH_MS = 60_000;
export const PAUSE_AFTER_MS = 10 * 60_000;
// Checked for colour-blind readers against the dark cards (validate_palette.js); red is kept for errors.
const COLORS = {BACKEND: '#9b5cf0', AI: '#199e70', REST: '#c98500', ERROR: '#e5484d'};
const PARTS = ['BACKEND', 'AI', 'BACKUPS', 'OTHER'];

const SIZES = ['storageBytes', 'transferBytes'];

const card = 'min-w-0 rounded-2xl glass p-4 shadow-glass sm:p-5';

function useFormat() {
    const {i18n} = useTranslation();
    const lng = i18n.language;
    return {
        number: (v, digits = 0) => new Intl.NumberFormat(lng, {maximumFractionDigits: digits}).format(v),
        percent: (v, digits = 1) => new Intl.NumberFormat(lng, {style: 'percent', maximumFractionDigits: digits}).format(v / 100),
        money: (v, currency) => new Intl.NumberFormat(lng, {style: 'currency', currency, currencyDisplay: 'narrowSymbol'}).format(v),
        usd: (v) => new Intl.NumberFormat(lng, {style: 'currency', currency: 'USD', currencyDisplay: 'narrowSymbol'}).format(v),
        speed: (ms) => (ms < 1000
            ? new Intl.NumberFormat(lng, {style: 'unit', unit: 'millisecond'}).format(ms)
            : new Intl.NumberFormat(lng, {style: 'unit', unit: 'second', maximumFractionDigits: 1}).format(ms / 1000)),
        bytes: (b) => (b < 1e9
            ? new Intl.NumberFormat(lng, {style: 'unit', unit: 'megabyte', maximumFractionDigits: 0}).format(b / 1e6)
            : new Intl.NumberFormat(lng, {style: 'unit', unit: 'gigabyte', maximumFractionDigits: 2}).format(b / 1e9)),
        time: (d) => new Intl.DateTimeFormat(lng, {hour: '2-digit', minute: '2-digit'}).format(new Date(d)),
        // A plain date (UTC day) must not slip to the day before in western time zones.
        day: (d) => new Intl.DateTimeFormat(lng, {day: 'numeric', month: 'short', timeZone: 'UTC'}).format(new Date(d)),
        moment: (d) => new Intl.DateTimeFormat(lng, {day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit'}).format(new Date(d)),
    };
}

function Section({id, icon: Icon, title, note, children}) {
    return (
        <section aria-labelledby={id} className="space-y-3">
            <div>
                <h2 id={id} className="flex items-center gap-2 text-lg font-semibold text-foreground">
                    <Icon className="h-5 w-5 text-primary" aria-hidden="true"/>{title}
                </h2>
                {note && <p className="mt-0.5 text-sm text-muted-foreground">{note}</p>}
            </div>
            {children}
        </section>
    );
}

/** Shows the data, or why there is none. */
function Source({section, children}) {
    const {t} = useTranslation('system');
    if (section?.state === 'OK') return children(section.data);
    return <p className={cn(card, 'text-sm text-muted-foreground')}>{t(`state.${section?.state || 'OFF'}`)}</p>;
}

function Figure({label, value, hint, bad}) {
    return (
        <div className="min-w-0">
            <dt className="text-xs text-muted-foreground">{label}</dt>
            <dd className="mt-0.5 flex items-center gap-1.5 text-xl font-semibold tabular-nums text-foreground">
                {bad && <AlertTriangle className="h-4 w-4 shrink-0 text-destructive" aria-hidden="true"/>}{value}
            </dd>
            {hint && <dd className="text-[11px] text-muted-foreground">{hint}</dd>}
        </div>
    );
}

function Meter({label, used, limit, text}) {
    const {t} = useTranslation('system');
    const f = useFormat();
    const share = limit > 0 ? (used / limit) * 100 : 0;
    const level = share >= 90 ? 'high' : share >= 70 ? 'near' : 'fine';
    return (
        <div>
            <div className="mb-1 flex flex-wrap items-baseline justify-between gap-x-3 text-sm">
                <span className="text-foreground">{label}</span>
                <span className="tabular-nums text-muted-foreground">{text}</span>
            </div>
            <div role="meter" aria-label={label} aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.min(100, Math.round(share))} aria-valuetext={text}
                 className="h-2 overflow-hidden rounded-full bg-white/10">
                <div className={cn('h-full rounded-full', {fine: 'bg-primary', near: 'bg-yellow-400', high: 'bg-red-500'}[level])} style={{width: `${Math.min(100, share)}%`}}/>
            </div>
            <p className="mt-1 flex items-center gap-1 text-[11px] text-muted-foreground">
                {level !== 'fine' && <AlertTriangle className="h-3 w-3 text-yellow-400" aria-hidden="true"/>}
                {t(`meter.${level}`, {percent: f.percent(share)})}
            </p>
        </div>
    );
}

function Traffic({service, range}) {
    const {t} = useTranslation('system');
    const f = useFormat();
    const label = (end) => (range === 'MONTH' ? f.day(end) : range === 'WEEK' ? f.moment(end) : f.time(end));
    return (
        <article className={cn(card, 'space-y-4')}>
            <h3 className="font-semibold text-foreground">{t(`env.${service.environment}`)}</h3>
            <dl className="grid grid-cols-2 gap-x-4 gap-y-3 sm:grid-cols-4">
                <Figure label={t('traffic.requests')} value={f.number(service.requests)}/>
                <Figure label={t('traffic.errors')} value={f.number(service.serverErrors)} bad={service.serverErrors > 0}
                        hint={t('traffic.refused', {n: f.number(service.clientErrors)})}/>
                <Figure label={t('traffic.speed')} value={service.p50Ms == null ? '–' : f.speed(service.p50Ms)}
                        hint={service.p95Ms == null ? null : t('traffic.slow', {time: f.speed(service.p95Ms)})}/>
                <Figure label={t('traffic.servers')} value={service.serversNow > 0 ? f.number(service.serversNow) : t('traffic.asleep')}
                        hint={t('traffic.hours', {n: f.number(service.serverHours, 1)})}/>
            </dl>
            <BarChart title={t('traffic.chart')} format={(v) => f.number(v)}
                      series={[{key: 'fine', label: t('traffic.answered'), color: COLORS.BACKEND}, {key: 'failed', label: t('traffic.failed'), color: COLORS.ERROR}]}
                      rows={service.points.map((p) => ({id: p.end, label: label(p.end), values: {fine: p.requests - p.serverErrors, failed: p.serverErrors}}))}/>
        </article>
    );
}

function Costs({costs}) {
    const {t} = useTranslation('system');
    const f = useFormat();
    const money = (v) => f.money(Math.abs(v) < 0.005 ? 0 : v, costs.currency);
    const cost = PARTS.reduce((sum, p) => sum + costs.month[p].cost, 0);
    const credits = PARTS.reduce((sum, p) => sum + costs.month[p].credits, 0);
    const known = Object.entries(costs.backendByEnv).filter(([env]) => env !== 'unknown');
    const rows = [
        ['BACKEND', costs.month.BACKEND.cost, known.map(([env, a]) => `${t(`env.${env}`, {defaultValue: env})}: ${money(a.cost)}`).join(' · ')],
        ['AI', costs.month.AI.cost],
        ['DB', 0, t('costs.freePlan', {name: 'Neon'})],
        ['FRONTEND', 0, t('costs.freePlan', {name: 'Cloudflare'})],
        ['BACKUPS', costs.month.BACKUPS.cost],
        ['OTHER', costs.month.OTHER.cost, t('costs.otherHint')],
    ];
    return (
        <div className={cn(card, 'grid gap-6 lg:grid-cols-2')}>
            <div>
                <p className="text-xs text-muted-foreground">{t('costs.month')}</p>
                <p className="text-3xl font-bold tabular-nums text-foreground">{money(cost + credits)}</p>
                {credits < -0.005 && <p className="text-xs text-muted-foreground">{t('costs.credits', {cost: money(cost), credits: money(-credits)})}</p>}
                <ul className="mt-3">
                    {rows.map(([key, value, hint]) => (
                        <li key={key} className="flex items-baseline justify-between gap-4 border-t border-border py-2 first:border-t-0">
                            <span className="min-w-0 text-sm text-foreground">{t(`costs.${key}`)}{hint && <span className="block text-xs text-muted-foreground">{hint}</span>}</span>
                            <span className="shrink-0 font-semibold tabular-nums text-foreground">{money(value)}</span>
                        </li>
                    ))}
                </ul>
            </div>
            <div className="space-y-2">
                <BarChart title={t('costs.chart')} format={money}
                          series={[{key: 'BACKEND', label: t('costs.BACKEND'), color: COLORS.BACKEND}, {key: 'AI', label: t('costs.AI'), color: COLORS.AI}, {key: 'REST', label: t('costs.REST'), color: COLORS.REST}]}
                          rows={costs.days.map((d) => ({id: d.day, label: f.day(d.day), values: {BACKEND: d.costs.BACKEND || 0, AI: d.costs.AI || 0, REST: (d.costs.BACKUPS || 0) + (d.costs.OTHER || 0)}}))}/>
                <p className="text-xs text-muted-foreground">{t('costs.updated', {time: f.moment(costs.exportedAt)})}</p>
            </div>
        </div>
    );
}

function AiUse({ai}) {
    const {t} = useTranslation('system');
    const f = useFormat();
    const usd = (list) => list.reduce((sum, m) => sum + (m.usd || 0), 0);
    const calls = (list) => list.reduce((sum, m) => sum + m.calls, 0);
    return (
        <div className={cn(card, 'grid gap-6 lg:grid-cols-2')}>
            <div className="space-y-4">
                <dl className="grid grid-cols-2 gap-4">
                    <Figure label={t('ai.today')} value={`≈ ${f.usd(usd(ai.today))}`} hint={t('ai.calls', {n: f.number(calls(ai.today))})}/>
                    <Figure label={t('ai.month')} value={`≈ ${f.usd(usd(ai.month))}`} hint={t('ai.calls', {n: f.number(calls(ai.month))})}/>
                </dl>
                <Meter label={t('ai.limit')} used={ai.tokensToday} limit={ai.dailyLimit}
                       text={t('ai.tokens', {used: f.number(ai.tokensToday), limit: f.number(ai.dailyLimit)})}/>
                {ai.month.length > 0 && (
                    <ul className="text-xs text-muted-foreground">
                        {ai.month.map((m) => (
                            <li key={m.model} className="flex justify-between gap-3 border-t border-border py-1.5">
                                <span className="min-w-0 break-words">{m.model}</span>
                                <span className="shrink-0 tabular-nums">{m.usd == null ? t('ai.noPrice') : `≈ ${f.usd(m.usd)}`}</span>
                            </li>
                        ))}
                    </ul>
                )}
            </div>
            <BarChart title={t('ai.chart')} format={(v) => f.usd(v)} series={[{key: 'usd', label: t('costs.AI'), color: COLORS.AI}]}
                      rows={ai.days.map((d) => ({id: d.day, label: f.day(d.day), values: {usd: d.usd}}))}/>
        </div>
    );
}

function DatabaseUse({environment, section}) {
    const {t} = useTranslation('system');
    const f = useFormat();
    return (
        <article className={cn(card, 'space-y-4')}>
            <h3 className="font-semibold text-foreground">{t(`env.${environment}`)}</h3>
            {section.state !== 'OK' ? <p className="text-sm text-muted-foreground">{t(`state.${section.state}`)}</p> : (
                <>
                    <Meter label={t('db.hours')} used={section.data.computeHours.used} limit={section.data.computeHours.limit}
                           text={t('db.hoursOf', {used: f.number(section.data.computeHours.used, 1), limit: f.number(section.data.computeHours.limit)})}/>
                    {/* A project is never 0 bytes: Neon leaves its size out until it has measured it. */}
                    {SIZES.map((key) => (key === 'storageBytes' && !section.data[key].used) ? (
                        <p key={key} className="flex flex-wrap justify-between gap-x-3 text-sm">
                            <span className="text-foreground">{t(`db.${key}`)}</span>
                            <span className="text-muted-foreground">{t('db.notMeasured')}</span>
                        </p>
                    ) : (
                        <Meter key={key} label={t(`db.${key}`)} used={section.data[key].used} limit={section.data[key].limit}
                               text={t('db.of', {used: f.bytes(section.data[key].used), limit: f.bytes(section.data[key].limit)})}/>
                    ))}
                    {section.data.resetsAt && <p className="text-xs text-muted-foreground">{t('db.resets', {day: f.day(section.data.resetsAt)})}</p>}
                </>
            )}
        </article>
    );
}

const STATUS = {
    UP: [CheckCircle2, 'text-green-400'],
    DOWN: [XCircle, 'text-destructive'],
    PAUSED: [PauseCircle, 'text-muted-foreground'],
    UNKNOWN: [AlertTriangle, 'text-yellow-400'],
};

function Uptime({monitors}) {
    const {t} = useTranslation('system');
    const f = useFormat();
    if (monitors.length === 0) return <p className={cn(card, 'text-sm text-muted-foreground')}>{t('uptime.none')}</p>;
    return (
        <ul className={cn(card, 'py-1 sm:py-2')}>
            {monitors.map((m) => {
                const [Icon, color] = STATUS[m.status];
                return (
                    <li key={`${m.name}-${m.url}`} className="flex flex-wrap items-center justify-between gap-x-6 gap-y-1 border-t border-border py-3 first:border-t-0">
                        <span className="flex min-w-0 items-center gap-2 text-sm text-foreground">
                            <Icon className={cn('h-5 w-5 shrink-0', color)} aria-hidden="true"/>
                            <span className="min-w-0 break-words">{m.name}</span>
                        </span>
                        <span className="text-xs text-muted-foreground">
                            <strong className="font-semibold text-foreground">{t(`uptime.${m.status}`)}</strong>
                            {m.since && ` ${t('uptime.since', {time: f.moment(m.since)})}`}
                            {m.percent7 != null && ` · ${t('uptime.week', {percent: f.percent(m.percent7, 2)})}`}
                            {m.percent30 != null && ` · ${t('uptime.month', {percent: f.percent(m.percent30, 2)})}`}
                        </span>
                    </li>
                );
            })}
        </ul>
    );
}

export default function SystemPanel() {
    const {t} = useTranslation(['system', 'common']);
    const f = useFormat();
    const [range, setRange] = useState('DAY');
    const [paused, setPaused] = useState(false);
    const [awakeSince, setAwakeSince] = useState(() => Date.now());
    const {data, isError, isFetching, dataUpdatedAt, refetch} = useQuery({
        queryKey: ['system', range],
        queryFn: () => systemService.status(range),
        refetchInterval: paused ? false : REFRESH_MS,
        placeholderData: keepPreviousData,
        gcTime: 0,
    });

    useEffect(() => {
        const timer = setTimeout(() => setPaused(true), PAUSE_AFTER_MS);
        return () => clearTimeout(timer);
    }, [awakeSince]);

    const wake = () => {
        setPaused(false);
        setAwakeSince(Date.now());
    };

    return (
        <div className="space-y-8">
            <div className="flex flex-wrap items-center justify-between gap-3">
                <div role="group" aria-label={t('range.label')} className="flex rounded-xl glass p-1">
                    {RANGES.map((r) => (
                        <button key={r} type="button" aria-pressed={range === r} onClick={() => { setRange(r); wake(); }}
                                className={cn('min-h-10 cursor-pointer rounded-lg px-3 text-sm font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
                                    range === r ? 'bg-primary text-primary-foreground' : 'text-muted-foreground hover:text-foreground')}>
                            {t(`range.${r}`)}
                        </button>
                    ))}
                </div>
                <div className="flex items-center gap-2 text-xs text-muted-foreground">
                    <span role="status">{paused ? t('paused') : data ? t('updated', {time: f.time(dataUpdatedAt)}) : ''}</span>
                    <button type="button" onClick={() => { wake(); refetch(); }} disabled={isFetching} aria-label={t('refresh')}
                            className="inline-flex h-11 w-11 cursor-pointer items-center justify-center rounded-xl glass text-foreground hover:bg-white/10 disabled:cursor-default disabled:opacity-60">
                        <RefreshCw className={cn('h-4 w-4', isFetching && 'animate-spin')} aria-hidden="true"/>
                    </button>
                </div>
            </div>

            {isError && <p role="alert" className={cn(card, 'text-sm text-foreground')}>{t('loadError')}</p>}
            {!data && !isError && (
                <div className="flex min-h-[40vh] items-center justify-center" role="status">
                    <Loader2 className="h-8 w-8 animate-spin text-primary" aria-hidden="true"/><span className="sr-only">{t('loading')}</span>
                </div>
            )}
            {data && (
                <div className={cn('space-y-8 transition-opacity', data.range !== range && 'opacity-60')}>
                    <Section id="system-traffic" icon={Activity} title={t('traffic.title')} note={t('traffic.note')}>
                        <Source section={data.traffic}>
                            {(services) => <div className="grid gap-4 lg:grid-cols-2">{services.map((s) => <Traffic key={s.environment} service={s} range={data.range}/>)}</div>}
                        </Source>
                    </Section>
                    <Section id="system-costs" icon={Wallet} title={t('costs.title')} note={t('costs.note')}>
                        <Source section={data.costs}>{(costs) => <Costs costs={costs}/>}</Source>
                    </Section>
                    <Section id="system-ai" icon={Sparkles} title={t('ai.title')} note={t('ai.note')}>
                        <Source section={data.ai}>{(ai) => <AiUse ai={ai}/>}</Source>
                    </Section>
                    <Section id="system-db" icon={Database} title={t('db.title')} note={t('db.note')}>
                        {Object.keys(data.databases).length === 0 ? <Source section={{state: 'OFF'}}/> : (
                            <div className="grid gap-4 lg:grid-cols-2">
                                {Object.entries(data.databases).map(([env, section]) => <DatabaseUse key={env} environment={env} section={section}/>)}
                            </div>
                        )}
                    </Section>
                    <Section id="system-uptime" icon={HeartPulse} title={t('uptime.title')} note={t('uptime.note')}>
                        <Source section={data.uptime}>{(monitors) => <Uptime monitors={monitors}/>}</Source>
                    </Section>
                </div>
            )}
        </div>
    );
}
