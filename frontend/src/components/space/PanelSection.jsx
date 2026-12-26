import React, {useCallback, useRef, useState} from 'react';
import {motion} from 'framer-motion';
import {ChevronDown} from 'lucide-react';
import {useAuthUser} from '@/lib/AuthContext';
import {cn} from '@/lib/utils';

// R-18: the feature panels on the Couple and Group pages (taste match, movie nights, voting, members...) open and
// close. On phones they start closed, so the film list is on the first screen; the choice is remembered per user
// on this device. A panel that needs the user (an open vote, a planned night) starts open unless they closed it.
// Inside a PanelGroup, closed panels sit side by side as compact chips and an open panel takes the full width. From
// tablets up the chips come first and the open panels below them, so a closed panel is never left alone between or
// under the open ones.

const PHONE = '(max-width: 639px)';
const storageKey = (userId) => `cm_panels_${userId ?? 'anon'}`;

function readAll(userId) {
    try {
        return JSON.parse(localStorage.getItem(storageKey(userId))) || {};
    } catch {
        return {};
    }
}

export const isPhone = () => typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia(PHONE).matches;

/** [open, setOpen] for panel `id`: the remembered choice, else open when it needs attention or off phones. */
export function usePanelOpen(id, attention = false) {
    const user = useAuthUser();
    const [choice, setChoice] = useState(() => readAll(user?.id)[id]);
    // Once it needed attention it stays open on this visit: a vote that just closed still shows its result.
    const needed = useRef(false);
    if (attention) needed.current = true;
    const open = typeof choice === 'boolean' ? choice : needed.current || !isPhone();
    const setOpen = useCallback((value) => {
        setChoice(value);
        try {
            localStorage.setItem(storageKey(user?.id), JSON.stringify({...readAll(user?.id), [id]: value}));
        } catch {
            // Private mode or full storage: the choice lasts until the page reloads.
        }
    }, [id, user?.id]);
    return [open, setOpen];
}

export function PanelGroup({children, className}) {
    return <div className={cn('flex flex-wrap items-start gap-2 sm:gap-3', className)}>{children}</div>;
}

/**
 * @param id       stable panel name, the remembered open state is stored under it
 * @param titleId  id of the heading (the section is labelled by it)
 * @param summary  short text shown next to the title (also when closed), e.g. "78%" or "5 / 6"
 * @param actions  buttons on the right of the header, shown while open
 * @param state    optional [open, setOpen] from usePanelOpen, when the panel itself needs to open (deep links)
 */
export default function PanelSection({id, titleId, title, icon: Icon, summary, actions, attention, state, className, openClassName, children}) {
    const own = usePanelOpen(id, attention);
    const [open, setOpen] = state || own;
    const bodyId = `${id}-body`;
    return (
        <section aria-labelledby={titleId} data-panel={open ? 'open' : 'closed'}
                 className={cn('min-w-0 rounded-2xl panel', open ? cn('grow basis-full p-4 sm:order-2 sm:p-5', openClassName) : 'grow basis-auto sm:order-1 sm:grow-0', className)}>
            <div className={cn('flex flex-wrap items-center justify-between gap-3', open && 'mb-3')}>
                <h2 id={titleId} className={cn('flex min-w-0 font-semibold text-foreground', open ? 'text-lg' : 'grow text-sm sm:text-base')}>
                    <button type="button" aria-expanded={open} aria-controls={open ? bodyId : undefined} onClick={() => setOpen(!open)}
                            className={cn('flex min-h-11 min-w-0 grow cursor-pointer items-center rounded-xl text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
                                open ? '-my-1 gap-2' : 'gap-1.5 px-2.5 py-2 sm:gap-2 sm:px-4')}>
                        {Icon && <Icon className={cn('shrink-0 text-primary', open ? 'h-5 w-5' : 'h-4 w-4 sm:h-5 sm:w-5')} aria-hidden="true"/>}
                        {/* A narrow phone shortens the title, never the number. */}
                        <span className="flex min-w-0 items-center">
                            <span className="min-w-0 truncate">{title}</span>
                            {summary != null && summary !== '' && (
                                <span className="ml-1.5 inline-block shrink-0 rounded-full bg-primary/15 px-2 py-0.5 align-middle text-xs font-semibold tabular-nums text-primary">{summary}</span>
                            )}
                        </span>
                        <ChevronDown aria-hidden="true"
                                     className={cn('ml-auto h-4 w-4 shrink-0 text-muted-foreground transition-transform duration-200', open && 'rotate-180')}/>
                    </button>
                </h2>
                {open && actions}
            </div>
            {open && (
                <motion.div id={bodyId} initial={{opacity: 0, y: -4}} animate={{opacity: 1, y: 0}}
                            transition={{duration: 0.2, ease: 'easeOut'}}>
                    {children}
                </motion.div>
            )}
        </section>
    );
}
