import React from 'react';
import {useTranslation} from 'react-i18next';
import {Link} from 'react-router-dom';
import {Gift} from 'lucide-react';
import {wordsFor} from './cardModel';

// F-08: the way into the Wrapped from the Favorites (the person's own), Couple and Group pages. From December 1 it offers this year's,
// before that last year's (the Wrapped page explains when nothing happened in that year).

/** The newest year whose Wrapped is open on this date (December 1, UTC). */
export function latestWrappedYear(now = new Date()) {
    return now.getUTCMonth() === 11 ? now.getUTCFullYear() : now.getUTCFullYear() - 1;
}

export default function WrappedEntry({groupId, mine = false, now}) {
    const {t} = useTranslation('wrapped');
    const say = wordsFor(t, mine ? 'ME' : groupId != null ? 'GROUP' : 'COUPLE');
    const year = latestWrappedYear(now);
    const fresh = year === (now || new Date()).getUTCFullYear();
    const query = new URLSearchParams({...(mine ? {mine: '1'} : {}), ...(groupId != null ? {group: String(groupId)} : {}), year: String(year)});
    return (
        <Link to={`/Wrapped?${query}`} state={{play: true}}
              className="group flex cursor-pointer items-center gap-3 rounded-2xl panel px-4 py-3 transition-colors hover:border-primary/60 sm:gap-4 sm:p-4">
            <Gift className="h-6 w-6 shrink-0 text-primary sm:h-8 sm:w-8" aria-hidden="true"/>
            <span className="min-w-0 flex-1">
                <span className="block font-semibold text-foreground">
                    {say(fresh ? 'entry.ready' : 'entry.past', {year})}
                </span>
                <span className="hidden text-sm text-muted-foreground sm:block">
                    {say('entry.hint')}
                </span>
            </span>
        </Link>
    );
}
