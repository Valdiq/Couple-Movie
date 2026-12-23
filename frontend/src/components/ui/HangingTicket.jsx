import React from 'react';
import {cn} from '@/lib/utils';

/** The picture of an empty list, an error or a missing page: one blank ticket on the wire with an icon on it. */
export default function HangingTicket({icon: Icon, children, className}) {
    return (
        <div aria-hidden="true" className={cn('relative mx-auto mb-5 h-36 w-56', className)}>
            <svg viewBox="0 0 224 144" className="absolute inset-0 h-full w-full">
                <path d="M14 14Q112 52 210 14" fill="none" stroke="#ffd18a" strokeWidth="2.5"/>
                {[14, 63, 161, 210].map((x) => {
                    const y = x === 14 || x === 210 ? 15 : 29;
                    return <g key={x} fill="#ffd18a"><circle cx={x} cy={y} r="13" opacity=".24"/><circle cx={x} cy={y} r="5"/></g>;
                })}
                <g transform="rotate(-3 112 33)">
                    <path d="M70 40H154V74A9 9 0 0 0 154 92V136H70V92A9 9 0 0 0 70 74Z" fill="#6d1a3f"/>
                    <path d="M84 83H140" stroke="#a9e2ff" strokeWidth="2" strokeDasharray="6 6"/>
                    <rect x="108" y="24" width="8" height="26" rx="3" fill="#ff8fa6"/>
                </g>
            </svg>
            {/* On the stub, under the tear line. */}
            <span className="absolute left-1/2 top-[93px] flex h-8 w-8 -translate-x-1/2 -rotate-3 items-center justify-center text-2xl text-foreground">
                {Icon ? <Icon className="h-7 w-7"/> : children}
            </span>
        </div>
    );
}
