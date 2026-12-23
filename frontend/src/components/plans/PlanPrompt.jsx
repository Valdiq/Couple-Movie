import React, {useEffect, useState} from 'react';
import {Link, useNavigate} from 'react-router-dom';
import {useQueryClient} from '@tanstack/react-query';
import {useTranslation} from 'react-i18next';
import {Check, Gift, Loader2, Mail} from 'lucide-react';
import {Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle} from '@/components/ui/dialog';
import {Textarea} from '@/components/ui/textarea';
import {useAuth} from '@/lib/AuthContext';
import {currentLanguage} from '@/i18n';
import {formatPrice, PRICES} from '@/lib/pricing';
import {onPlanPrompt, pricingUrl} from '@/lib/planPrompt';
import {planInterestService} from '@/services/planInterestService';

const button = 'flex w-full cursor-pointer items-center justify-center gap-2 rounded-xl px-4 py-3 text-sm font-semibold transition-opacity focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background disabled:cursor-not-allowed disabled:opacity-50';
const filled = `${button} bg-neon text-primary-foreground shadow-neon hover:opacity-90`;
const outline = `${button} border border-border text-foreground hover:bg-secondary`;
const quiet = 'cursor-pointer rounded text-sm font-medium text-primary underline-offset-4 hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:opacity-50';
const box = 'rounded-xl border border-border bg-secondary/30 p-4';

/** The free allowance behind a limit, from the user's entitlements. */
const ALLOWANCE = {
    FAVORITES: (e) => e?.me?.favorites,
    SHARED_LIST: (e) => e?.us?.sharedList,
    AI_SEARCH: (e) => e?.me?.aiSearchPerDay,
    SURPRISE: (e) => e?.me?.surpriseMePerDay,
    AI_CHAT: (e) => e?.me?.aiChat?.limit,
    LIVE_SWIPE: (e) => e?.me?.liveSwipeSessionsPerWeek,
};

const dateText = (date) => new Date(date).toLocaleDateString(currentLanguage(), {day: 'numeric', month: 'long', year: 'numeric'});
/** Server times are UTC without a zone. */
const utc = (value) => `${value}${/Z|[+-]\d\d:\d\d$/.test(value) ? '' : 'Z'}`;

function Offer({limit, plans, onWant, onClose}) {
    const {t} = useTranslation('interest');
    const {user} = useAuth();
    const n = ALLOWANCE[limit]?.(user?.entitlements);
    useEffect(() => {
        planInterestService.view(limit);
    }, [limit]);

    return (
        <>
            <DialogHeader>
                <DialogTitle className="pr-6 text-xl leading-snug">{t(`limit.${limit}.title`)}</DialogTitle>
                <DialogDescription>{t(n == null && limit !== 'CREATE_GROUP' ? 'limit.unknown' : `limit.${limit}.body`, {n})}</DialogDescription>
            </DialogHeader>
            <ul className="space-y-3">
                {plans.map((plan, i) => {
                    const key = plan.toLowerCase();
                    return (
                        <li key={plan} className={box}>
                            <p className="font-semibold text-foreground">{t(`pricing:plans.${key}.name`)}</p>
                            <p className="mb-3 mt-1 text-sm text-muted-foreground">{t(`pricing:plans.${key}.tagline`)}</p>
                            <button type="button" className={i === plans.length - 1 ? filled : outline} onClick={() => onWant(plan)}>
                                {t('want.MONTH', {plan: t(`pricing:plans.${key}.name`), price: formatPrice(PRICES[key].month, currentLanguage())})}
                            </button>
                        </li>
                    );
                })}
            </ul>
            <div className="flex flex-wrap items-center justify-between gap-3">
                <Link to={pricingUrl(limit)} onClick={onClose} className={quiet}>{t('compare')}</Link>
                <button type="button" onClick={onClose} className={`${quiet} text-muted-foreground`}>{t('notNow')}</button>
            </div>
        </>
    );
}

function Thanks({plan, period, source, onClose}) {
    const {t} = useTranslation('interest');
    const {user, refreshUser} = useAuth();
    const [state, setState] = useState(null);
    const [busy, setBusy] = useState(null);
    const [failed, setFailed] = useState(null);
    const [answer, setAnswer] = useState('');
    const [answered, setAnswered] = useState(false);
    const [unlockedUntil, setUnlockedUntil] = useState(null);
    const name = t(`pricing:plans.${plan.toLowerCase()}.name`);

    const run = async (what, action) => {
        setBusy(what);
        setFailed(null);
        try {
            await action();
        } catch {
            setFailed(what);
        } finally {
            setBusy(null);
        }
    };

    useEffect(() => {
        let alive = true;
        planInterestService.press(plan, period, source).then((s) => {
            if (!alive) return;
            setState(s);
            setAnswer(s.answer || '');
        }).catch(() => alive && setState({emailMe: false, unlockAvailable: false}));
        return () => {
            alive = false;
        };
    }, [plan, period, source]);

    const notify = (on) => run('notify', async () => {
        const s = await planInterestService.setNotify(plan, on);
        setState((old) => ({...old, emailMe: s.emailMe}));
    });
    const unlock = () => run('unlock', async () => {
        const e = await planInterestService.unlock(plan);
        setUnlockedUntil(utc(e.unlockEndsAt));
        refreshUser?.();
    });
    const send = (event) => {
        event.preventDefault();
        run('answer', async () => {
            await planInterestService.setAnswer(plan, answer);
            setAnswered(true);
        });
    };
    const spinner = <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>;
    const error = <p role="alert" className="mt-2 text-sm text-red-400">{t('error')}</p>;

    return (
        <>
            <DialogHeader>
                <DialogTitle className="pr-6 text-xl">{t('thanks.title')}</DialogTitle>
                <DialogDescription>{t('thanks.body', {plan: name})}</DialogDescription>
            </DialogHeader>
            {!state ? (
                <p role="status" className="flex justify-center py-10">
                    <Loader2 className="h-6 w-6 animate-spin text-primary" aria-hidden="true"/><span className="sr-only">{t('loading')}</span>
                </p>
            ) : (
                <>
                    <section className={box} aria-live="polite">
                        {state.emailMe ? (
                            <>
                                <p className="flex items-start gap-2 text-sm text-foreground">
                                    <Check className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>
                                    <span className="min-w-0 break-words">{t('notify.done', {email: user?.email})}</span>
                                </p>
                                <button type="button" className={`${quiet} ml-6 mt-2`} disabled={busy !== null} onClick={() => notify(false)}>{t('notify.undo')}</button>
                            </>
                        ) : (
                            <>
                                <p className="mb-3 text-sm text-foreground">{t('notify.ask')}</p>
                                <button type="button" className={filled} disabled={busy !== null} onClick={() => notify(true)}>
                                    {busy === 'notify' ? spinner : <Mail className="h-4 w-4" aria-hidden="true"/>}{t('notify.button')}
                                </button>
                            </>
                        )}
                        {failed === 'notify' && error}
                    </section>

                    {(state.unlockAvailable || unlockedUntil) && (
                        <section className={box} aria-live="polite">
                            {unlockedUntil ? (
                                <p className="flex items-start gap-2 text-sm text-foreground">
                                    <Check className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>
                                    {t('unlock.done', {plan: name, date: dateText(unlockedUntil)})}
                                </p>
                            ) : (
                                <>
                                    <p className="font-semibold text-foreground">{t('unlock.title', {plan: name})}</p>
                                    <p className="mb-3 mt-1 text-sm text-muted-foreground">
                                        {t('unlock.body', {date: dateText(Date.now() + state.unlockDays * 86400000)})}
                                    </p>
                                    <button type="button" className={outline} disabled={busy !== null} onClick={unlock}>
                                        {busy === 'unlock' ? spinner : <Gift className="h-4 w-4" aria-hidden="true"/>}{t('unlock.button', {plan: name})}
                                    </button>
                                </>
                            )}
                            {failed === 'unlock' && error}
                        </section>
                    )}

                    <form className={box} onSubmit={send}>
                        {answered ? (
                            <p role="status" className="flex items-start gap-2 text-sm text-foreground">
                                <Check className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>{t('question.sent')}
                            </p>
                        ) : (
                            <>
                                <label htmlFor="plan-wish" className="mb-2 block font-semibold text-foreground">{t('question.label', {plan: name})}</label>
                                {/* 16px on phones, or iOS zooms in on focus. */}
                                <Textarea id="plan-wish" rows={3} maxLength={500} value={answer} onChange={(e) => setAnswer(e.target.value)}
                                          placeholder={t('question.placeholder')} className="resize-none text-base sm:text-sm"/>
                                <button type="submit" className={`${outline} mt-3`} disabled={busy !== null || !answer.trim()}>
                                    {busy === 'answer' && spinner}{t('question.send')}
                                </button>
                            </>
                        )}
                        {failed === 'answer' && error}
                    </form>
                    <button type="button" onClick={onClose} className={`${quiet} mx-auto text-muted-foreground`}>{t('close')}</button>
                </>
            )}
        </>
    );
}

/** Mounted once for the whole app; opened with `openPlanPrompt`. */
export default function PlanPrompt() {
    const {user} = useAuth();
    const navigate = useNavigate();
    const queryClient = useQueryClient();
    const [open, setOpen] = useState(false);
    const [prompt, setPrompt] = useState(null);

    useEffect(() => onPlanPrompt((detail) => {
        setPrompt({...detail, id: Date.now()});
        setOpen(true);
    }), []);

    if (!user || !prompt) return null;
    const close = () => setOpen(false);
    const want = (plan) => {
        // Once Stripe is on, the pricing page sells the plan and there is nothing to wait for.
        if (queryClient.getQueryData(['plans'])?.paymentsOpen) {
            close();
            navigate(pricingUrl(prompt.limit));
            return;
        }
        setPrompt({plan, period: 'MONTH', source: prompt.limit, id: Date.now()});
    };

    return (
        <Dialog open={open} onOpenChange={setOpen}>
            {/* Above the film preview (z-60), which it can open from; data-top-layer keeps that one's focus trap quiet. */}
            <DialogContent key={prompt.id} data-top-layer="" overlayClassName="z-[74]"
                           className="z-[75] max-h-[calc(100dvh-2rem-env(safe-area-inset-top)-env(safe-area-inset-bottom))] w-[calc(100%-2rem)] overflow-y-auto overscroll-contain rounded-2xl focus-visible:outline-none sm:max-w-md">
                {prompt.plan ? <Thanks plan={prompt.plan} period={prompt.period} source={prompt.source} onClose={close}/>
                    : <Offer limit={prompt.limit} plans={prompt.plans} onWant={want} onClose={close}/>}
            </DialogContent>
        </Dialog>
    );
}
