// F-09: the Profile panel "What you've taught us": how many skips the recommendations learn from, how long a skipped
// film stays hidden, and a reset. Skip history is personal: a partner or group never sees it.
import React, {useEffect, useState} from 'react';
import {Loader2, RotateCcw, Sparkles} from 'lucide-react';
import {useTranslation} from 'react-i18next';
import {skipService} from '@/services/skipService';

export const SOURCES = ['LIVE_SWIPE', 'SURPRISE', 'NOT_FOR_ME', 'IMPORT'];
export const HIDE_DAYS = [0, 7, 30, 90, 365];

const secondary = 'inline-flex cursor-pointer items-center gap-2 rounded-xl border border-border bg-background px-4 py-2 '
    + 'text-sm font-medium text-foreground transition-colors hover:bg-secondary focus-visible:outline-none '
    + 'focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50';
const danger = 'inline-flex cursor-pointer items-center gap-2 rounded-xl bg-red-700 px-4 py-2 text-sm font-semibold '
    + 'text-white transition-colors hover:bg-red-800 focus-visible:outline-none focus-visible:ring-2 '
    + 'focus-visible:ring-ring focus-visible:ring-offset-2 disabled:opacity-50';

export default function SkipSettings() {
    const {t} = useTranslation('skips');
    const [summary, setSummary] = useState(null);
    const [confirming, setConfirming] = useState(false);
    const [busy, setBusy] = useState(false);
    const [notice, setNotice] = useState(null);

    useEffect(() => {
        let alive = true;
        skipService.summary().then((s) => alive && setSummary(s)).catch(() => alive && setNotice('loadFailed'));
        return () => {
            alive = false;
        };
    }, []);

    const changeDays = async (value) => {
        const previous = summary;
        setSummary({...summary, hideDays: Number(value)});
        setNotice(null);
        try {
            setSummary(await skipService.setHideDays(Number(value)));
        } catch {
            setSummary(previous);
            setNotice('failed');
        }
    };

    const reset = async () => {
        setBusy(true);
        setNotice(null);
        try {
            setSummary(await skipService.reset());
            setConfirming(false);
            setNotice('resetDone');
        } catch {
            setNotice('failed');
        } finally {
            setBusy(false);
        }
    };

    return (
        <section aria-labelledby="taught-title" className="rounded-2xl border border-border bg-card p-5">
            <h2 id="taught-title" className="mb-1 flex items-center gap-2 text-base font-semibold text-foreground">
                <Sparkles className="h-5 w-5 text-primary" aria-hidden="true"/>{t('settings.title')}
            </h2>
            <p className="mb-4 text-sm text-muted-foreground">{t('settings.intro')}</p>

            {!summary && !notice && (
                <div className="flex justify-center py-2"><Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden="true"/></div>
            )}
            {notice && (
                <p role={notice === 'resetDone' ? 'status' : 'alert'}
                   className={notice === 'resetDone' ? 'mb-3 text-sm text-foreground' : 'mb-3 text-sm text-red-400'}>
                    {t(`settings.${notice}`)}
                </p>
            )}

            {summary && (
                <>
                    <p className="text-sm font-medium text-foreground">{t('settings.total', {count: summary.total})}</p>
                    {summary.total > 0 && (
                        <ul className="mt-2 space-y-1 text-sm text-muted-foreground">
                            {SOURCES.filter((s) => summary.bySource?.[s] > 0).map((s) => (
                                <li key={s}>{t(`settings.sources.${s}`, {count: summary.bySource[s]})}</li>
                            ))}
                        </ul>
                    )}

                    <label htmlFor="skip-hide-days" className="mt-4 block text-sm font-medium text-foreground">
                        {t('settings.hideDays')}
                    </label>
                    <select id="skip-hide-days" value={summary.hideDays} onChange={(e) => changeDays(e.target.value)}
                            className="mt-1 w-full cursor-pointer rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
                        {[...new Set([...HIDE_DAYS, summary.hideDays])].sort((a, b) => a - b).map((d) => (
                            <option key={d} value={d}>{d === 0 ? t('settings.hideNever') : t('settings.hideFor', {count: d})}</option>
                        ))}
                    </select>

                    <div className="mt-4">
                        {!confirming ? (
                            <button type="button" className={secondary} onClick={() => setConfirming(true)}
                                    disabled={summary.total === 0}>
                                <RotateCcw className="h-4 w-4" aria-hidden="true"/>{t('settings.reset')}
                            </button>
                        ) : (
                            <div role="group" aria-labelledby="taught-confirm" className="rounded-xl border border-border bg-background p-3">
                                <p id="taught-confirm" className="mb-3 text-sm text-foreground">{t('settings.confirm')}</p>
                                <div className="flex flex-wrap gap-2">
                                    <button type="button" className={danger} onClick={reset} disabled={busy}>
                                        {busy && <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>}
                                        {t('settings.confirmReset')}
                                    </button>
                                    <button type="button" className={secondary} onClick={() => setConfirming(false)} disabled={busy}>
                                        {t('common:actions.cancel')}
                                    </button>
                                </div>
                            </div>
                        )}
                    </div>
                </>
            )}
        </section>
    );
}
