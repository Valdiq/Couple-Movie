// F-03: the Profile panel "My streaming services": the country for "where to watch" (automatic = the browser's) and
// the services the person has. Films on them are marked on the film page, and Surprise Me can keep to them.
import React, {useEffect, useMemo, useState} from 'react';
import {Loader2, MonitorPlay} from 'lucide-react';
import {useTranslation} from 'react-i18next';
import {watchService} from '@/services/watchService';
import {browserCountry, countryName} from '@/lib/region';
import {JustWatchCredit} from './WhereToWatch';

export const MAX_SERVICES = 30;
const field = 'w-full rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground '
    + 'focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';

export default function WatchSettings() {
    const {t, i18n} = useTranslation('watch');
    const language = i18n.resolvedLanguage || i18n.language;
    const [settings, setSettings] = useState(null);
    const [catalog, setCatalog] = useState(null);
    const [filter, setFilter] = useState('');
    const [notice, setNotice] = useState(null);
    const auto = browserCountry() || 'US';
    const country = settings?.country || auto;

    useEffect(() => {
        let alive = true;
        watchService.settings().then((s) => alive && setSettings(s)).catch(() => alive && setNotice('loadFailed'));
        return () => {
            alive = false;
        };
    }, []);

    useEffect(() => {
        if (!settings?.available) return undefined;
        let alive = true;
        setCatalog(null);
        watchService.catalog(country).then((c) => alive && setCatalog(c)).catch(() => alive && setCatalog({available: false}));
        return () => {
            alive = false;
        };
    }, [settings?.available, country]);

    const save = async (nextCountry, services) => {
        const previous = settings;
        setSettings({...settings, country: nextCountry, services});
        setNotice(null);
        try {
            setSettings(await watchService.saveSettings(nextCountry, services));
        } catch {
            setSettings(previous);
            setNotice('failed');
        }
    };

    const chosen = useMemo(() => new Set((settings?.services || []).map((s) => s.id)), [settings?.services]);
    const toggle = (provider) => {
        const services = settings.services || [];
        if (chosen.has(provider.id)) {
            save(settings.country, services.filter((s) => s.id !== provider.id));
        } else if (services.length >= MAX_SERVICES) {
            setNotice('max');
        } else {
            save(settings.country, [...services, provider]);
        }
    };

    // Picked services first (also those not offered in this country), then the country's list in TMDB's order.
    const list = useMemo(() => {
        const picked = settings?.services || [];
        const rest = (catalog?.providers || []).filter((p) => !chosen.has(p.id));
        const q = filter.trim().toLowerCase();
        return [...picked, ...rest].filter((p) => !q || p.name.toLowerCase().includes(q));
    }, [settings?.services, catalog?.providers, chosen, filter]);

    const countries = useMemo(() => (catalog?.countries || [])
        .map((code) => ({code, name: countryName(code, language)}))
        .sort((a, b) => a.name.localeCompare(b.name, language)), [catalog?.countries, language]);

    return (
        <section aria-labelledby="watch-settings-title" className="rounded-2xl border border-border bg-card p-5">
            <h2 id="watch-settings-title" className="mb-1 flex items-center gap-2 text-base font-semibold text-foreground">
                <MonitorPlay className="h-5 w-5 text-primary" aria-hidden="true"/>{t('settings.title')}
            </h2>
            <p className="mb-4 text-sm text-muted-foreground">{t('settings.intro')}</p>

            {!settings && !notice && (
                <div className="flex justify-center py-2"><Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden="true"/></div>
            )}
            {notice && (
                <p role="alert" className="mb-3 text-sm text-red-400">{t(`settings.${notice}`, {max: MAX_SERVICES})}</p>
            )}
            {settings && !settings.available && (
                <p className="text-sm text-muted-foreground">{t('settings.unavailable')}</p>
            )}

            {settings?.available && (
                <>
                    <label htmlFor="watch-country" className="block text-sm font-medium text-foreground">{t('settings.country')}</label>
                    <select id="watch-country" value={settings.country || ''} className={`mt-1 cursor-pointer ${field}`}
                            onChange={(e) => save(e.target.value || null, settings.services || [])}>
                        <option value="">{t('settings.countryAuto', {country: countryName(auto, language)})}</option>
                        {settings.country && !countries.some((c) => c.code === settings.country) && (
                            <option value={settings.country}>{countryName(settings.country, language)}</option>
                        )}
                        {countries.map((c) => <option key={c.code} value={c.code}>{c.name}</option>)}
                    </select>

                    <fieldset className="mt-4">
                        <legend className="text-sm font-medium text-foreground">
                            {t('settings.services', {country: countryName(country, language)})}
                        </legend>
                        <p className="mt-0.5 text-xs text-muted-foreground" aria-live="polite">
                            {t('settings.selected', {count: chosen.size})}
                        </p>
                        <label htmlFor="watch-filter" className="sr-only">{t('settings.filter')}</label>
                        <input id="watch-filter" type="search" value={filter} onChange={(e) => setFilter(e.target.value)}
                               placeholder={t('settings.filter')} className={`mt-2 ${field}`}/>
                        {!catalog && (
                            <div className="flex justify-center py-3"><Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden="true"/></div>
                        )}
                        {catalog && list.length === 0 && (
                            <p className="mt-2 text-sm text-muted-foreground">{t('settings.noMatch')}</p>
                        )}
                        <ul className="mt-2 max-h-72 space-y-1 overflow-y-auto pr-1">
                            {list.map((p) => (
                                <li key={p.id}>
                                    <label className="flex cursor-pointer items-center gap-3 rounded-xl px-2 py-1.5 hover:bg-secondary">
                                        <input type="checkbox" checked={chosen.has(p.id)} onChange={() => toggle(p)}
                                               className="h-4 w-4 cursor-pointer accent-primary focus-visible:ring-2 focus-visible:ring-ring"/>
                                        {p.logoUrl
                                            ? <img src={p.logoUrl} alt="" width={28} height={28} loading="lazy" className="h-7 w-7 rounded-lg"/>
                                            : <span aria-hidden="true" className="h-7 w-7 rounded-lg bg-secondary"/>}
                                        <span className="text-sm text-foreground">{p.name}</span>
                                    </label>
                                </li>
                            ))}
                        </ul>
                    </fieldset>
                    <div className="mt-3"><JustWatchCredit/></div>
                </>
            )}
        </section>
    );
}
