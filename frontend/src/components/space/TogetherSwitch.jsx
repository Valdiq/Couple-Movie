import React, {useEffect, useState} from 'react';
import {Link} from 'react-router-dom';
import {useTranslation} from 'react-i18next';
import {Heart, Users} from 'lucide-react';
import {createPageUrl} from '@/utils';
import {cn} from '@/lib/utils';

// On phones the tab bar has one tab for the two shared spaces. It opens the one used last on this device, and this
// switch on top of both pages leads to the other. Larger screens have both in the header.

const KEY = 'cm_together';
const PAGES = [{page: 'Couple', key: 'together.couple', icon: Heart}, {page: 'Group', key: 'together.group', icon: Users}];

export const isTogether = (page) => PAGES.some((p) => p.page === page);

function readLast() {
    try {
        const page = localStorage.getItem(KEY);
        return isTogether(page) ? page : 'Couple';
    } catch {
        return 'Couple';
    }
}

/** The page behind the Together tab: the current one, else the one opened last. */
export function useTogetherPage(current) {
    const [last, setLast] = useState(readLast);
    useEffect(() => {
        if (!isTogether(current)) return;
        setLast(current);
        try {
            localStorage.setItem(KEY, current);
        } catch {
            // Private mode or full storage: the choice lasts until the page reloads.
        }
    }, [current]);
    return isTogether(current) ? current : last;
}

export default function TogetherSwitch({current}) {
    const {t} = useTranslation();
    return (
        <nav aria-label={t('together.label')} className="px-4 pt-4 md:hidden">
            <ul className="flex gap-1 rounded-md bg-night/60 p-1.5">
                {PAGES.map(({page, key, icon: Icon}) => (
                    <li key={page} className="min-w-0 flex-1">
                        <Link to={createPageUrl(page)} aria-current={current === page ? 'page' : undefined}
                              className={cn('flex min-h-11 items-center justify-center gap-2 rounded-lg px-3 text-sm font-semibold transition-colors',
                                  current === page ? 'bg-primary text-primary-foreground' : 'text-muted-foreground hover:text-foreground')}>
                            <Icon className="h-4 w-4 shrink-0" aria-hidden="true"/>
                            <span className="truncate">{t(key)}</span>
                        </Link>
                    </li>
                ))}
            </ul>
        </nav>
    );
}
