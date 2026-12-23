// F-03: where to watch a film in the person's country: stream, free, rent and buy offers from TMDB (data by
// JustWatch, credited right below as TMDB's terms require). Known services link to their own search for the title
// (R-10, lib/providerLinks); the others to TMDB's watch page for the film.
// Shows nothing when there is no provider data at all (no TMDB key, as on staging).
import React, {useEffect, useState} from 'react';
import {CheckCircle2, MonitorPlay} from 'lucide-react';
import {Trans, useTranslation} from 'react-i18next';
import {watchService} from '@/services/watchService';
import {browserCountry, countryName} from '@/lib/region';
import {providerLink} from '@/lib/providerLinks';

export const GROUPS = ['stream', 'free', 'rent', 'buy'];
const JUSTWATCH_URL = 'https://www.justwatch.com/';

function ProviderLogo({provider}) {
    const [broken, setBroken] = useState(false);
    if (!provider.logoUrl || broken) {
        return (
            <span aria-hidden="true"
                  className="flex h-11 w-11 items-center justify-center rounded-xl bg-white/[0.08] text-sm font-semibold text-foreground ring-1 ring-white/10">
                {provider.name.charAt(0)}
            </span>
        );
    }
    return <img src={provider.logoUrl} alt="" width={44} height={44} loading="lazy" onError={() => setBroken(true)}
                className="h-11 w-11 rounded-xl object-cover ring-1 ring-white/10"/>;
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
    const groups = data ? GROUPS.filter((g) => data[g]?.length) : [];

    return (
        <section aria-labelledby="where-to-watch-title" aria-busy={status === 'loading'}
                 className="rounded-2xl glass p-5 shadow-glass">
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
                    {[0, 1, 2].map((i) => <span key={i} className="h-11 w-11 rounded-xl bg-secondary motion-safe:animate-pulse" aria-hidden="true"/>)}
                </div>
            )}
            {status === 'error' && <p className="text-sm text-muted-foreground">{t('failed')}</p>}
            {status === 'done' && groups.length === 0 && (
                <p className="text-sm text-muted-foreground">{t('none', {country})}</p>
            )}

            {groups.map((group) => (
                <div key={group} className="mb-3">
                    {/* Equal columns, so the logos line up from row to row and from group to group. */}
                    <h4 id={`wtw-${group}`} className="mb-2 text-xs font-semibold uppercase tracking-wide text-muted-foreground">
                        {t(`groups.${group}`)}
                    </h4>
                    <ul aria-labelledby={`wtw-${group}`} className="grid grid-cols-[repeat(auto-fill,minmax(5.25rem,1fr))] sm:grid-cols-[repeat(auto-fill,minmax(6.5rem,1fr))] gap-x-2 gap-y-3">
                        {data[group].map((p) => {
                            const body = (
                                <>
                                    <ProviderLogo provider={p}/>
                                    <span className="line-clamp-2 w-full break-words text-center text-xs text-muted-foreground group-hover:text-foreground">{p.name}</span>
                                    {p.mine && (
                                        <span className="rounded-full bg-primary/15 px-1.5 text-[10px] font-medium text-foreground">{t('yours')}</span>
                                    )}
                                </>
                            );
                            const link = providerLink(p, title, data.link);
                            return (
                                <li key={p.id}>
                                    {link.href ? (
                                        <a href={link.href} target="_blank" rel="noopener noreferrer"
                                           aria-label={t(link.search ? 'providerSearch' : 'providerLink', {name: p.name}) + (p.mine ? `, ${t('yours')}` : '')}
                                           className="group flex cursor-pointer flex-col items-center gap-1 rounded-xl p-1 transition-transform duration-150 ease-out hover:-translate-y-0.5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring motion-reduce:transition-none motion-reduce:hover:translate-y-0">
                                            {body}
                                        </a>
                                    ) : (
                                        <span className="flex flex-col items-center gap-1 p-1">{body}</span>
                                    )}
                                </li>
                            );
                        })}
                    </ul>
                </div>
            ))}

            {status === 'done' && <JustWatchCredit/>}
        </section>
    );
}
