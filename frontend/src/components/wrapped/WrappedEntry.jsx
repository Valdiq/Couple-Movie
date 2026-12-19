import React from 'react';
import {useTranslation} from 'react-i18next';
import {Link} from 'react-router-dom';
import {Gift} from 'lucide-react';

// F-08: the way into the Wrapped from the Couple and Group pages. From December 1 it offers this year's,
// before that last year's (the Wrapped page explains when nothing happened in that year).

/** The newest year whose Wrapped is open on this date (December 1, UTC). */
export function latestWrappedYear(now = new Date()) {
    return now.getUTCMonth() === 11 ? now.getUTCFullYear() : now.getUTCFullYear() - 1;
}

export default function WrappedEntry({groupId, now}) {
    const {t} = useTranslation('wrapped');
    const year = latestWrappedYear(now);
    const fresh = year === (now || new Date()).getUTCFullYear();
    const query = new URLSearchParams({...(groupId != null ? {group: String(groupId)} : {}), year: String(year)});
    return (
        <Link to={`/Wrapped?${query}`}
              className="group flex cursor-pointer items-center gap-4 rounded-2xl border border-primary/30 bg-gradient-to-r from-primary/10 to-accent/10 p-4 transition-colors hover:border-primary/60">
            <Gift className="h-8 w-8 shrink-0 text-primary" aria-hidden="true"/>
            <span className="flex-1">
                <span className="block font-semibold text-foreground">
                    {t(fresh ? 'entry.ready' : 'entry.past', {year})}
                </span>
                <span className="block text-sm text-muted-foreground">
                    {t(groupId != null ? 'entry.hintGroup' : 'entry.hint')}
                </span>
            </span>
        </Link>
    );
}
