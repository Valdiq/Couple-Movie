import React from 'react';
import {Heart} from 'lucide-react';
import {cn} from '@/lib/utils';
import Avatar from '@/components/ui/Avatar';

/** One half of the ticket: a person's photo or first letter, name, and a line under it. */
function Half({name, title, avatar, note, mine}) {
    return (
        <div className={cn('flex min-w-0 flex-1 items-center gap-2.5 py-4 sm:gap-3',
            mine ? 'bg-primary pl-5 pr-7 text-primary-foreground sm:pl-6' : 'border-l-[3px] border-dotted border-background bg-accent pl-7 pr-5 text-accent-foreground')}>
            <Avatar src={avatar} className="h-11 w-11 bg-background text-lg font-bold text-foreground sm:h-12 sm:w-12"
                    fallback={(name || '?')[0].toUpperCase()}/>
            <div className="min-w-0">
                <p className="truncate font-bold leading-tight sm:text-lg" title={title}>{name}</p>
                <p className="truncate text-xs font-semibold">{note}</p>
            </div>
        </div>
    );
}

/** The couple as one ticket of two halves, joined by a heart. */
export default function PairTicket({you, partner}) {
    return (
        <div className="ticket-hole relative flex min-h-[5.25rem] items-stretch overflow-hidden rounded-2xl [--r:12px] [--y:50%] md:h-full">
            <Half {...you} mine/>
            <Half {...partner}/>
            <span className="absolute left-1/2 top-1/2 flex h-10 w-10 -translate-x-1/2 -translate-y-1/2 items-center justify-center rounded-full bg-background">
                <Heart className="h-5 w-5 fill-accent text-accent" aria-hidden="true"/>
            </span>
        </div>
    );
}
