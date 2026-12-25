import React, {useEffect, useState} from 'react';
import {useTranslation} from 'react-i18next';
import {keepPreviousData, useMutation, useQuery, useQueryClient} from '@tanstack/react-query';
import {Ban, Loader2, PauseCircle, Play, Search, Sparkles} from 'lucide-react';
import {currentLanguage} from '@/i18n';
import ModalOverlay from '@/components/ui/ModalOverlay';
import {safetyService} from '@/services/safetyService';
import {cn} from '@/lib/utils';

// The admin "Users and safety" tab: pause or ban an account, and switch the AI chat off for everyone.

const card = 'min-w-0 rounded-2xl panel p-4 shadow-ticket sm:p-5';
const button = 'inline-flex min-h-11 cursor-pointer items-center justify-center gap-1.5 rounded-xl border border-border px-3 py-2 text-sm font-semibold text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:cursor-default disabled:opacity-60';
const danger = 'border-destructive/60 text-destructive hover:bg-destructive/10';
const PAUSES = [1, 7, null];
const COLUMNS = ['user', 'joined', 'plan', 'ai', 'status'];

const date = (value, options) => new Date(value).toLocaleString(currentLanguage(), options);
const joinedDate = (value) => date(value, {day: 'numeric', month: 'short', year: 'numeric'});
const untilDate = (value) => date(value, {day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit'});

function LoadError({onRetry}) {
    const {t} = useTranslation('safety');
    return (
        <div role="alert" className="flex flex-wrap items-center gap-3 text-sm text-muted-foreground">
            {t('loadError')}<button type="button" onClick={onRetry} className={button}>{t('retry')}</button>
        </div>
    );
}

function AiChatCard() {
    const {t} = useTranslation('safety');
    const client = useQueryClient();
    const {data: on, isError, refetch} = useQuery({queryKey: ['safety', 'ai-chat'], queryFn: safetyService.aiChat});
    const change = useMutation({
        mutationFn: safetyService.setAiChat,
        onSuccess: (value) => client.setQueryData(['safety', 'ai-chat'], value),
    });
    return (
        <section aria-labelledby="safety-ai" className={card}>
            <div className="flex items-center justify-between gap-4">
                <div>
                    <h2 id="safety-ai" className="flex items-center gap-2 text-xl font-bold text-foreground">
                        <Sparkles className="h-5 w-5 text-primary" aria-hidden="true"/>{t('ai.title')}
                    </h2>
                    <p id="safety-ai-note" className="mt-1 text-sm text-muted-foreground">
                        {on === false ? t('ai.noteOff') : t('ai.noteOn')}
                    </p>
                </div>
                {on !== undefined && (
                    <button type="button" role="switch" aria-checked={on} aria-labelledby="safety-ai"
                            aria-describedby="safety-ai-note" disabled={change.isPending}
                            onClick={() => change.mutate(!on)}
                            className="flex min-h-11 shrink-0 cursor-pointer items-center gap-3 rounded-xl font-semibold text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:opacity-60">
                        <span aria-hidden="true">{on ? t('ai.on') : t('ai.off')}</span>
                        <span aria-hidden="true" className={cn('flex h-8 w-14 items-center rounded-full p-1 transition-colors', on ? 'bg-primary' : 'bg-secondary')}>
                            <span className={cn('h-6 w-6 rounded-full transition-transform', on ? 'translate-x-6 bg-primary-foreground' : 'bg-muted-foreground')}/>
                        </span>
                    </button>
                )}
            </div>
            {isError && <LoadError onRetry={refetch}/>}
            {change.isError && <p role="alert" className="mt-2 text-sm text-destructive">{t('changeError')}</p>}
        </section>
    );
}

function Status({user}) {
    const {t} = useTranslation('safety');
    if (user.status === 'BANNED') return <span className="text-destructive">{t('status.BANNED')}</span>;
    if (user.status === 'PAUSED') {
        return <span className="text-lamp">{user.until ? t('status.pausedUntil', {date: untilDate(user.until)}) : t('status.PAUSED')}</span>;
    }
    return <span className="text-foreground">{t('status.ACTIVE')}</span>;
}

const ACTIONS = {
    pause: {icon: PauseCircle, ask: 'pause'},
    ban: {icon: Ban, ask: 'ban', className: danger},
    unpause: {icon: Play, ask: 'restore'},
    unban: {icon: Play, ask: 'restore'},
};
const POSSIBLE = {ACTIVE: ['pause', 'ban'], PAUSED: ['ban', 'unpause'], BANNED: ['unban']};

function Actions({user, onAsk}) {
    const {t} = useTranslation('safety');
    if (user.locked) return <span className="block text-sm text-muted-foreground sm:text-right">{t('admin')}</span>;
    return (
        <span className="flex gap-2 sm:justify-end">
            {POSSIBLE[user.status].map((key) => {
                const {icon: Icon, ask, className} = ACTIONS[key];
                return (
                    <button key={key} type="button" aria-label={t('actionFor', {action: t(`actions.${key}`), email: user.email})}
                            onClick={() => onAsk({action: ask, user})} className={cn(button, className)}>
                        <Icon className="h-4 w-4" aria-hidden="true"/>{t(`actions.${key}`)}
                    </button>
                );
            })}
        </span>
    );
}

/** Asks before every change; `asked` is {action: pause | ban | restore, user}. */
function ConfirmDialog({asked, onClose}) {
    const {t} = useTranslation('safety');
    const client = useQueryClient();
    const [days, setDays] = useState(PAUSES[0]);
    // The window keeps its text while it fades out.
    const [shown, setShown] = useState(asked);
    useEffect(() => {
        if (asked) {
            setShown(asked);
            setDays(PAUSES[0]);
        }
    }, [asked]);
    const change = useMutation({
        mutationFn: ({action, user}) => (action === 'pause' ? safetyService.pause(user.id, days) : safetyService[action](user.id)),
        onSuccess: () => {
            client.invalidateQueries({queryKey: ['safety', 'users']});
            onClose();
        },
    });
    const close = () => {
        if (change.isPending) return;
        change.reset();
        onClose();
    };
    const kind = shown && (shown.action !== 'restore' ? shown.action : shown.user.status === 'BANNED' ? 'unban' : 'unpause');
    const pauseLabel = (d) => (d ? t('dialog.days', {count: d}) : t('dialog.untilUndone'));
    return (
        <ModalOverlay open={Boolean(asked)} onClose={close} labelledBy="safety-dialog-title" describedBy="safety-dialog-body">
            {shown && (
                <>
                    <h2 id="safety-dialog-title" className="break-words text-xl font-bold text-foreground">
                        {t(`dialog.${kind}.title`, {email: shown.user.email})}
                    </h2>
                    <p id="safety-dialog-body" className="mt-2 text-sm text-muted-foreground">{t(`dialog.${kind}.body`)}</p>
                    {kind === 'pause' && (
                        <div role="radiogroup" aria-label={t('dialog.howLong')} className="mt-4 flex flex-wrap gap-2">
                            {PAUSES.map((d) => (
                                <label key={String(d)} className={cn('flex min-h-11 cursor-pointer items-center rounded-xl border px-3 py-2 text-sm font-semibold focus-within:ring-2 focus-within:ring-primary',
                                    days === d ? 'border-primary bg-primary/10 text-primary' : 'border-border text-foreground')}>
                                    <input type="radio" name="pause-days" className="sr-only" checked={days === d}
                                           onChange={() => setDays(d)}/>{pauseLabel(d)}
                                </label>
                            ))}
                        </div>
                    )}
                    {change.isError && (
                        <p role="alert" className="mt-4 text-sm text-destructive">{change.error?.response?.data?.message || t('changeError')}</p>
                    )}
                    <div className="mt-6 flex flex-wrap justify-end gap-3">
                        <button type="button" onClick={close} disabled={change.isPending} className={button}>{t('common:actions.cancel')}</button>
                        <button type="button" onClick={() => change.mutate(shown)} disabled={change.isPending}
                                className={cn(button, kind === 'ban' ? 'border-destructive bg-destructive text-destructive-foreground hover:bg-destructive/90'
                                    : 'border-primary bg-primary text-primary-foreground hover:bg-primary/90')}>
                            {change.isPending && <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>}
                            {t(`dialog.${kind}.confirm`)}
                        </button>
                    </div>
                </>
            )}
        </ModalOverlay>
    );
}

/** On phones every person is a small card, so nothing has to be scrolled sideways. */
function PhoneLabel({column}) {
    const {t} = useTranslation('safety');
    return <span className="text-muted-foreground sm:hidden">{t(`columns.${column}`)}: </span>;
}

function Users() {
    const {t} = useTranslation('safety');
    const [typed, setTyped] = useState('');
    const [search, setSearch] = useState({query: '', page: 0});
    const [asked, setAsked] = useState(null);
    useEffect(() => {
        const timer = setTimeout(() => setSearch((s) => (s.query === typed.trim() ? s : {query: typed.trim(), page: 0})), 400);
        return () => clearTimeout(timer);
    }, [typed]);
    const {data, isPending, isError, refetch} = useQuery({
        queryKey: ['safety', 'users', search],
        queryFn: () => safetyService.users(search.query, search.page),
        placeholderData: keepPreviousData,
    });
    const turn = (by) => setSearch((s) => ({...s, page: s.page + by}));
    const cell = 'sm:py-3 sm:pr-3 align-middle';
    return (
        <section aria-labelledby="safety-users" className={card}>
            <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
                <h2 id="safety-users" className="text-xl font-bold text-foreground">{t('users')}</h2>
                <label className="flex min-h-11 w-full items-center gap-2 rounded-xl border border-border bg-background px-3 text-muted-foreground focus-within:ring-2 focus-within:ring-primary sm:w-80">
                    <Search className="h-4 w-4 shrink-0" aria-hidden="true"/>
                    <span className="sr-only">{t('search')}</span>
                    <input type="search" value={typed} onChange={(e) => setTyped(e.target.value)} placeholder={t('search')} autoComplete="off"
                           className="w-full min-w-0 bg-transparent py-2 text-base text-foreground placeholder:text-muted-foreground focus:outline-none sm:text-sm"/>
                </label>
            </div>
            {isPending && <p role="status" className="flex items-center gap-2 text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>{t('loading')}</p>}
            {isError && <LoadError onRetry={refetch}/>}
            {data && !isError && (data.users.length === 0 ? <p role="status" className="text-muted-foreground">{t('nobody')}</p> : (
                <>
                    <table className="block w-full text-sm sm:table">
                        <thead className="sr-only sm:not-sr-only sm:table-header-group">
                            <tr className="text-left text-xs text-muted-foreground">
                                {COLUMNS.map((key) => <th key={key} scope="col" className="pb-2 pr-3 font-semibold">{t(`columns.${key}`)}</th>)}
                                <th scope="col"><span className="sr-only">{t('columns.actions')}</span></th>
                            </tr>
                        </thead>
                        <tbody className="block sm:table-row-group">
                            {data.users.map((u) => (
                                <tr key={u.id} className="block space-y-1 border-t border-border py-4 first:border-t-0 first:pt-0 sm:table-row sm:py-0 sm:first:border-t">
                                    <td className={cn(cell, 'block sm:table-cell')}>
                                        <b className="font-semibold text-foreground">{t('number', {id: u.id})}</b>
                                        <span className="block break-all text-muted-foreground">{u.email}</span>
                                    </td>
                                    <td className={cn(cell, 'block whitespace-nowrap text-foreground sm:table-cell')}><PhoneLabel column="joined"/>{u.joined ? joinedDate(u.joined) : '–'}</td>
                                    <td className={cn(cell, 'block text-foreground sm:table-cell')}><PhoneLabel column="plan"/>{t(`pricing:plans.${u.plan.toLowerCase()}.name`)}</td>
                                    <td className={cn(cell, 'block tabular-nums text-foreground sm:table-cell')}><PhoneLabel column="ai"/>{t(`ai${u.aiPeriod === 'WEEK' ? 'Week' : 'Month'}`, {number: u.aiQuestions})}</td>
                                    <td className={cn(cell, 'block sm:table-cell')}><PhoneLabel column="status"/><Status user={u}/></td>
                                    <td className="block pt-2 sm:table-cell sm:py-3"><Actions user={u} onAsk={setAsked}/></td>
                                </tr>
                            ))}
                        </tbody>
                    </table>
                    <p className="mt-4 text-xs text-muted-foreground">{t('note')}</p>
                    {data.pages > 1 && (
                        <div className="mt-4 flex items-center justify-between gap-3 text-sm text-muted-foreground">
                            <button type="button" onClick={() => turn(-1)} disabled={data.page === 0} className={button}>{t('previous')}</button>
                            <span role="status">{t('page', {page: data.page + 1, pages: data.pages})}</span>
                            <button type="button" onClick={() => turn(1)} disabled={data.page + 1 >= data.pages} className={button}>{t('next')}</button>
                        </div>
                    )}
                </>
            ))}
            <ConfirmDialog asked={asked} onClose={() => setAsked(null)}/>
        </section>
    );
}

export default function SafetyPanel() {
    return <div className="space-y-6"><AiChatCard/><Users/></div>;
}
