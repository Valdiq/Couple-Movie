// F-03: where to watch a film in the person's country: stream, free, rent and buy offers from TMDB (data by
// JustWatch, credited right below as TMDB's terms require). Known services link to their own search for the title
// (R-10, lib/providerLinks); the others to TMDB's watch page for the film.
// Shows nothing when there is no provider data at all (no TMDB key, as on staging).
import React, {useEffect, useState} from 'react';
import {Check, CheckCircle2, MonitorPlay} from 'lucide-react';
import {Trans, useTranslation} from 'react-i18next';
import {watchService} from '@/services/watchService';
import {browserCountry, countryName} from '@/lib/region';
import {providerLink} from '@/lib/providerLinks';

export const GROUPS = ['stream', 'free', 'rent', 'buy'];
const JUSTWATCH_URL = 'https://www.justwatch.com/';

const VISIBLE = 6;

/** The service's logo without a frame; a service without one is a small ticket with its name. */
function ProviderLogo({provider}) {
    const [broken, setBroken] = useState(false);
    const missing = !provider.logoUrl || broken;
    return (
        <span className="relative block">
            {missing ? (
                <span className="flex h-10 items-center rounded-md bg-secondary px-2.5 text-xs font-semibold text-secondary-foreground">
                    {provider.name}
                </span>
            ) : (
                <img src={provider.logoUrl} alt="" width={40} height={40} loading="lazy" onError={() => setBroken(true)}
                     className="h-10 w-10 rounded-md object-cover"/>
            )}
            {provider.mine && (
                <span className="absolute -right-1 -top-1 flex h-4 w-4 items-center justify-center rounded-full bg-primary text-primary-foreground" aria-hidden="true">
                    <Check className="h-3 w-3" strokeWidth={3}/>
                </span>
            )}
        </span>
    );
}

function Offers({group, label, providers, title, link}) {
    const {t} = useTranslation('watch');
    const [all, setAll] = useState(false);
    const shown = all ? providers : providers.slice(0, VISIBLE);
    return (
        <div className="flex items-start gap-3">
            <h4 id={`wtw-${group}`} className="w-20 shrink-0 break-words pt-2.5 text-xs font-semibold text-muted-foreground">{label}</h4>
            <ul aria-labelledby={`wtw-${group}`} className="flex min-w-0 flex-1 flex-wrap gap-2">
                {shown.map((p) => {
                    const offer = providerLink(p, title, link);
                    const yours = p.mine ? `, ${t('yours')}` : '';
                    return (
                        <li key={p.id}>
                            {offer.href ? (
                                <a href={offer.href} target="_blank" rel="noopener noreferrer" title={p.name + yours}
                                   aria-label={t(offer.search ? 'providerSearch' : 'providerLink', {name: p.name}) + yours}
                                   className="block cursor-pointer rounded-md transition-transform duration-150 ease-out hover:-translate-y-0.5 motion-reduce:transition-none motion-reduce:hover:translate-y-0">
                                    <ProviderLogo provider={p}/>
                                </a>
                            ) : (
                                <span title={p.name + yours}>
                                    <ProviderLogo provider={p}/><span className="sr-only">{p.name + yours}</span>
                                </span>
                            )}
                        </li>
                    );
                })}
                {shown.length < providers.length && (
                    <li>
                        <button type="button" onClick={() => setAll(true)}
                                className="flex h-10 min-w-10 cursor-pointer items-center justify-center rounded-md glass px-2 text-xs font-semibold text-foreground transition-colors hover:bg-white/10">
                            +{providers.length - shown.length}<span className="sr-only"> {t('more')}</span>
                        </button>
                    </li>
                )}
            </ul>
        </div>
    );
}

export function JustWatchCredit() {
    return (
        <p className="text-xs text-muted-foreground">
            <Trans ns="watch" i18nKey="attribution"
                   components={{a: <a href={JUSTWATCH_URL} target="_blank" rel="noopener noreferrer"
                                      className="cursor-pointer underline underline-offset-2 hover:text-foreground"/>}}/>
        </p>
    );
}

/** title: the film's title in the user's language (or the original title), used to search known services. */
export default function WhereToWatch({imdbId, title}) {
    const {t, i18n} = useTranslation('watch');
    const [data, setData] = useState(null);
    const [status, setStatus] = useState('loading'); // loading | done | error

    useEffect(() => {
        if (!imdbId) return undefined;
        let alive = true;
        setStatus('loading');
        setData(null);
        watchService.forFilm(imdbId, browserCountry())
            .then((d) => alive && (setData(d), setStatus('done')))
            .catch(() => alive && setStatus('error'));
        return () => {
            alive = false;
        };
    }, [imdbId]);

    if (status === 'done' && !data?.available) return null;

    const country = countryName(data?.country, i18n.resolvedLanguage || i18n.language);
    const ids = (list) => (list || []).map((p) => p.id).sort().join();
    // Most shops rent and sell the same films: one row instead of two with the same logos.
    const sameToRentAndBuy = Boolean(data?.rent?.length) && ids(data.rent) === ids(data.buy);
    const groups = data ? GROUPS.filter((g) => data[g]?.length && !(g === 'buy' && sameToRentAndBuy)) : [];

    return (
        <section aria-labelledby="where-to-watch-title" aria-busy={status === 'loading'}
                 className="rounded-2xl panel p-4 shadow-ticket">
            <div className="mb-3 flex flex-wrap items-center gap-x-3 gap-y-1">
                <h3 id="where-to-watch-title" className="flex items-center gap-2 font-semibold text-foreground">
                    <MonitorPlay className="h-5 w-5 text-primary" aria-hidden="true"/>{t('title')}
                </h3>
                {data && <span className="text-sm text-muted-foreground">{t('inCountry', {country})}</span>}
                {data?.onMyServices && (
                    <span className="inline-flex items-center gap-1 rounded-full bg-primary/15 px-2.5 py-0.5 text-xs font-medium text-foreground">
                        <CheckCircle2 className="h-3.5 w-3.5 text-primary" aria-hidden="true"/>{t('onMyServices')}
                    </span>
                )}
            </div>

            {status === 'loading' && (
                <div className="flex gap-2" role="status">
                    <span className="sr-only">{t('loading')}</span>
                    {[0, 1, 2].map((i) => <span key={i} className="h-10 w-10 rounded-md bg-secondary motion-safe:animate-pulse" aria-hidden="true"/>)}
                </div>
            )}
            {status === 'error' && <p className="text-sm text-muted-foreground">{t('failed')}</p>}
            {status === 'done' && groups.length === 0 && (
                <p className="text-sm text-muted-foreground">{t('none', {country})}</p>
            )}

            {groups.length > 0 && (
                <div className="mb-3 space-y-2.5">
                    {groups.map((group) => (
                        <Offers key={group} group={group} providers={data[group]} title={title} link={data.link}
                                label={t(sameToRentAndBuy && group === 'rent' ? 'groups.rentOrBuy' : `groups.${group}`)}/>
                    ))}
                </div>
            )}

            {status === 'done' && <JustWatchCredit/>}
        </section>
    );
}
