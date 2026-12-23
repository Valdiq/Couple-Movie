// R-27: a small card on the Couple and Group pages for someone whose device does not get push yet: what they will be
// told (movie nights planned, changed, cancelled, and reminders) and a button to turn notifications on. On iPhone
// Safari outside the installed app, push cannot work, so it says to add the app to the Home Screen first. Dismissing
// hides it for 30 days on this device. Permission is asked only from the button's click.
import React, {useEffect, useState} from 'react';
import {AnimatePresence, motion, useReducedMotion} from 'framer-motion';
import {Bell, Loader2, Share, X} from 'lucide-react';
import {useTranslation} from 'react-i18next';
import api from '@/api/axios';
import {currentSubscription, enablePush, pushSupported} from '@/pwa/push';
import {isIosSafari, isStandalone} from '@/pwa/install';

export const PROMPT_DISMISS_KEY = 'cm_night_notify_dismissed';
const DISMISS_MS = 30 * 24 * 60 * 60 * 1000;

function dismissed() {
    try {
        const at = Number(localStorage.getItem(PROMPT_DISMISS_KEY));
        return Number.isFinite(at) && at > 0 && Date.now() - at < DISMISS_MS;
    } catch {
        return false;
    }
}

/** 'ios' (install first), 'enable' (show the button), or null (nothing to show). */
async function whatToShow() {
    if (isIosSafari() && !isStandalone()) return 'ios';
    if (!pushSupported() || Notification.permission === 'denied') return null;
    const {data: config} = await api.get('/push/config');
    if (!config?.enabled) return null;
    const subscription = await currentSubscription().catch(() => null);
    return subscription && Notification.permission === 'granted' ? null : 'enable';
}

export default function NightNotifyPrompt() {
    const {t} = useTranslation('push');
    const reduceMotion = useReducedMotion();
    const [mode, setMode] = useState(null);
    const [busy, setBusy] = useState(false);
    const [notice, setNotice] = useState(null);

    useEffect(() => {
        if (dismissed()) return undefined;
        let alive = true;
        whatToShow().then((m) => alive && setMode(m)).catch(() => {});
        return () => {
            alive = false;
        };
    }, []);

    const dismiss = () => {
        try {
            localStorage.setItem(PROMPT_DISMISS_KEY, String(Date.now()));
        } catch {
            // Private mode: it just shows again next time.
        }
        setMode(null);
    };

    const turnOn = async () => {
        setBusy(true);
        setNotice(null);
        try {
            const result = await enablePush();
            if (result === 'enabled') setMode('done');
            else setNotice(result);
        } catch {
            setNotice('failed');
        } finally {
            setBusy(false);
        }
    };

    const motionProps = reduceMotion ? {} : {
        initial: {opacity: 0, y: 8}, animate: {opacity: 1, y: 0}, exit: {opacity: 0, y: 8},
        transition: {duration: 0.2, ease: 'easeOut'},
    };

    return (
        <AnimatePresence>
            {mode && (
                <motion.section key="night-notify" aria-labelledby="night-notify-title" {...motionProps}
                                className="flex items-start gap-3 rounded-2xl panel p-4">
                    <Bell className="mt-0.5 h-5 w-5 shrink-0 text-primary" aria-hidden="true"/>
                    <div className="min-w-0 flex-1">
                        {mode === 'done' ? (
                            <p role="status" className="text-sm text-foreground">{t('nightPrompt.done')}</p>
                        ) : (
                            <>
                                <h2 id="night-notify-title" className="text-sm font-semibold text-foreground">{t('nightPrompt.title')}</h2>
                                <p className="mt-1 text-sm text-muted-foreground">{t('nightPrompt.body')}</p>
                                {mode === 'ios' ? (
                                    <p className="mt-2 text-sm text-foreground">
                                        <Share className="mr-1 inline h-4 w-4 align-text-bottom" aria-hidden="true"/>
                                        {t('nightPrompt.ios')}
                                    </p>
                                ) : (
                                    <button type="button" onClick={turnOn} disabled={busy}
                                            className="mt-3 inline-flex min-h-11 cursor-pointer items-center gap-2 rounded-xl bg-primary shadow-ticket px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:opacity-50">
                                        {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <Bell className="h-4 w-4" aria-hidden="true"/>}
                                        {busy ? t('settings.enabling') : t('nightPrompt.enable')}
                                    </button>
                                )}
                                {notice && <p role="alert" className="mt-2 text-sm text-red-400">{t(`settings.${notice}`)}</p>}
                                <p className="mt-2 text-xs text-muted-foreground">{t('nightPrompt.email')}</p>
                            </>
                        )}
                    </div>
                    <button type="button" onClick={dismiss} aria-label={t('nightPrompt.dismiss')}
                            className="-m-1 inline-flex h-11 w-11 shrink-0 cursor-pointer items-center justify-center rounded-lg text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
                        <X className="h-4 w-4" aria-hidden="true"/>
                    </button>
                </motion.section>
            )}
        </AnimatePresence>
    );
}
