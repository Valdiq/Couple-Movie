// F-05: the profile card for push notifications: turn them on for this device (asks the browser's permission only
// on that click) and choose which events notify you. The choices are per account, the on/off per device.
import React, {useEffect, useState} from 'react';
import {Bell, BellOff, Loader2} from 'lucide-react';
import {useTranslation} from 'react-i18next';
import api from '@/api/axios';
import {currentSubscription, disablePush, enablePush, pushSupported} from '@/pwa/push';

export const CATEGORIES = ['liveMatch', 'sessionJoined', 'inviteAccepted', 'partnerLinked', 'sealedRatings', 'groupVotes', 'movieNights', 'wrapped'];

export default function NotificationSettings() {
    const {t} = useTranslation('push');
    const supported = pushSupported();
    const [serverEnabled, setServerEnabled] = useState(null);
    const [subscribed, setSubscribed] = useState(false);
    const [prefs, setPrefs] = useState(null);
    const [busy, setBusy] = useState(false);
    const [notice, setNotice] = useState(null);

    useEffect(() => {
        let alive = true;
        Promise.all([api.get('/push/config'), api.get('/push/preferences'), currentSubscription().catch(() => null)])
            .then(([config, preferences, subscription]) => {
                if (!alive) return;
                setServerEnabled(Boolean(config.data?.enabled));
                setPrefs(preferences.data);
                setSubscribed(Boolean(subscription) && Notification.permission === 'granted');
            })
            .catch(() => alive && setNotice('loadFailed'));
        return () => {
            alive = false;
        };
    }, []);

    const turnOn = async () => {
        setBusy(true);
        setNotice(null);
        try {
            const result = await enablePush();
            if (result === 'enabled') setSubscribed(true);
            else setNotice(result);
        } catch {
            setNotice('failed');
        } finally {
            setBusy(false);
        }
    };

    const turnOff = async () => {
        setBusy(true);
        setNotice(null);
        try {
            await disablePush();
            setSubscribed(false);
        } catch {
            setNotice('failed');
        } finally {
            setBusy(false);
        }
    };

    const toggle = async (key) => {
        const previous = prefs;
        const next = {...prefs, [key]: !prefs[key]};
        setPrefs(next);
        try {
            const {data} = await api.put('/push/preferences', {[key]: next[key]});
            setPrefs(data);
        } catch {
            setPrefs(previous);
            setNotice('failed');
        }
    };

    const denied = supported && typeof Notification !== 'undefined' && Notification.permission === 'denied';
    const status = !supported ? 'unsupported' : denied ? 'denied' : serverEnabled === false ? 'unavailable' : null;

    return (
        <section aria-labelledby="notifications-title" className="rounded-2xl panel p-5">
            <h2 id="notifications-title" className="mb-1 flex items-center gap-2 text-base font-semibold text-foreground">
                <Bell className="h-5 w-5 text-primary" aria-hidden="true"/>{t('settings.title')}
            </h2>
            <p className="mb-4 text-sm text-muted-foreground">{t('settings.intro')}</p>

            {serverEnabled === null && !notice && (
                <div className="flex justify-center py-2"><Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden="true"/></div>
            )}

            {status && <p className="mb-3 text-sm text-muted-foreground">{t(`settings.${status}`)}</p>}
            {notice && notice !== status && (
                <p role="alert" className="mb-3 text-sm text-red-400">{t(`settings.${notice}`)}</p>
            )}

            {!status && serverEnabled && (
                subscribed ? (
                    <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
                        <p className="text-sm text-foreground">{t('settings.enabledHere')}</p>
                        <button type="button" onClick={turnOff} disabled={busy}
                                className="inline-flex cursor-pointer items-center gap-2 rounded-xl border border-border bg-background px-4 py-2 text-sm font-medium text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50">
                            <BellOff className="h-4 w-4" aria-hidden="true"/>{t('settings.disable')}
                        </button>
                    </div>
                ) : (
                    <button type="button" onClick={turnOn} disabled={busy}
                            className="mb-4 inline-flex cursor-pointer items-center gap-2 rounded-xl bg-primary shadow-ticket px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:opacity-50">
                        {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> : <Bell className="h-4 w-4" aria-hidden="true"/>}
                        {busy ? t('settings.enabling') : t('settings.enable')}
                    </button>
                )
            )}

            {prefs && serverEnabled && (
                <fieldset className="space-y-2">
                    <legend className="mb-2 text-sm font-medium text-foreground">{t('settings.categories')}</legend>
                    {CATEGORIES.map((key) => (
                        <label key={key} className="flex cursor-pointer items-center gap-3 text-sm text-muted-foreground">
                            <input type="checkbox" checked={Boolean(prefs[key])} onChange={() => toggle(key)}
                                   className="h-4 w-4 cursor-pointer rounded border-border accent-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"/>
                            {t(`settings.${key}`)}
                        </label>
                    ))}
                </fieldset>
            )}

            {prefs && (
                <label className="mt-4 flex cursor-pointer items-start gap-3 border-t border-border pt-4 text-sm text-foreground">
                    <input type="checkbox" checked={Boolean(prefs.emailMovieNights)} onChange={() => toggle('emailMovieNights')}
                           className="mt-0.5 h-4 w-4 shrink-0 cursor-pointer rounded border-border accent-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"/>
                    <span>
                        {t('settings.emailMovieNights')}
                        <span className="mt-0.5 block text-xs text-muted-foreground">{t('settings.emailMovieNightsHint')}</span>
                    </span>
                </label>
            )}
        </section>
    );
}
