import React from 'react';
import {cn} from '@/lib/utils';

// R-14, R-15: one tab bar for the Couple, Group and Favorites lists. Every tab has the same height and stays on one
// line; when the tabs do not fit (small phones, long translations) the bar scrolls sideways instead of wrapping.
// `cardMotion` is the list entrance, so a tab switch looks the same
// on all three pages.

/** Motion props for the film ticket at `index` of a list: it swings in on its clothespin (transform and opacity only). */
export const cardMotion = (index = 0) => {
    const delay = Math.min(index, 10) * 0.04;
    return {
        initial: {opacity: 0, rotate: -7},
        animate: {opacity: 1, rotate: [-7, 3, 0]},
        transition: {delay, duration: 0.5, ease: 'easeOut', opacity: {delay, duration: 0.2}},
    };
};

/**
 * @param tabs     [{key, label, icon (component or element), count?}]
 * @param active   the active tab key
 * @param onChange called with the tab key
 * @param label    accessible name of the tab bar
 */
export default function SpaceTabs({tabs, active, onChange, label, className}) {
    const onKeyDown = (e) => {
        const i = tabs.findIndex((tab) => tab.key === active);
        const next = e.key === 'ArrowRight' ? i + 1 : e.key === 'ArrowLeft' ? i - 1 : null;
        if (next == null || next < 0 || next >= tabs.length) return;
        e.preventDefault();
        onChange(tabs[next].key);
        e.currentTarget.querySelectorAll('[role=tab]')[next]?.focus();
    };
    return (
        <div role="tablist" aria-label={label} onKeyDown={onKeyDown}
             className={cn('flex items-stretch gap-1 overflow-x-auto overscroll-x-contain rounded-md bg-night/60 p-1.5 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden', className)}>
            {tabs.map((tab) => {
                const selected = tab.key === active;
                const Icon = tab.icon;
                return (
                    <button key={tab.key} type="button" role="tab" aria-selected={selected}
                            tabIndex={selected ? 0 : -1} onClick={() => onChange(tab.key)}
                            className={cn('flex min-h-11 min-w-max flex-1 cursor-pointer items-center justify-center gap-1.5 whitespace-nowrap rounded-lg px-2.5 py-2.5 sm:gap-2 sm:px-4 text-sm font-medium transition-all focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
                                selected ? 'bg-primary text-primary-foreground'
                                    : 'text-muted-foreground hover:bg-white/[0.05] hover:text-foreground')}>
                        {React.isValidElement(Icon) ? Icon : Icon ? <Icon className="h-4 w-4 shrink-0" aria-hidden="true"/> : null}
                        <span>{tab.label}</span>
                        {tab.count != null && <span className="text-xs tabular-nums opacity-80">({tab.count})</span>}
                    </button>
                );
            })}
        </div>
    );
}
