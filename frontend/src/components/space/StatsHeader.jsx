import React from 'react';
import {cn} from '@/lib/utils';

// R-19: the header with the numbers, shared by Couple, Group and Favorites. `children` is the left side: a ticket of
// its own (the two of you, the group's name), the numbers stand next to it as small cherry tickets.

export function StatTile({label, value, tone = 'text-foreground'}) {
    return (
        <div className="flex min-w-0 flex-1 flex-col items-center justify-center rounded-xl bg-card px-1.5 py-2 text-center sm:min-w-[92px] sm:px-3">
            <p className="break-words text-xs font-semibold leading-tight text-muted-foreground">{label}</p>
            <p className={cn('text-2xl font-bold tabular-nums', tone)}>{value}</p>
        </div>
    );
}

export default function StatsHeader({stats, children, className}) {
    return (
        <div className={cn('flex flex-col gap-2.5 md:flex-row md:items-stretch', className)}>
            <div className="min-w-0 md:flex-1">{children}</div>
            {stats?.length > 0 && (
                <div className="flex gap-2.5">
                    {stats.map((s) => <StatTile key={s.label} {...s}/>)}
                </div>
            )}
        </div>
    );
}
