import React from 'react';
import {cn} from '@/lib/utils';

// R-19: the stats header of the Group page, shared by Couple and Favorites: a soft gradient card with the
// numbers in rounded squares. `children` is the left side (names, avatars, badge).

export function StatTile({label, value, tone = 'text-foreground'}) {
    return (
        <div className="min-w-0 flex-1 rounded-xl glass px-1.5 py-1.5 text-center shadow-sm sm:min-w-[95px] sm:flex-none sm:px-4 sm:py-2">
            <p className="break-words text-[11px] font-bold leading-tight text-muted-foreground sm:text-[10px] sm:uppercase sm:tracking-wider">{label}</p>
            <p className={cn('text-xl font-bold tabular-nums sm:text-2xl', tone)}>{value}</p>
        </div>
    );
}

export default function StatsHeader({stats, children, className}) {
    return (
        <div className={cn('relative flex flex-col justify-between gap-3 overflow-hidden rounded-2xl border border-border bg-gradient-to-r from-primary/10 via-card to-accent/10 p-4 shadow-md md:flex-row md:items-center md:p-5', className)}>
            <div className="relative z-10 min-w-0">{children}</div>
            {stats?.length > 0 && (
                <div className="relative z-10 flex gap-2 sm:gap-3">
                    {stats.map((s) => <StatTile key={s.label} {...s}/>)}
                </div>
            )}
        </div>
    );
}
