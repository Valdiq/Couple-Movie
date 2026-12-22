import {useEffect} from 'react';

// R-03: one shared page scroll lock for hand-built modals and the phone chat sheet. iOS Safari ignores
// `overflow: hidden` on the body for touch scrolling, so the body is pinned with `position: fixed` at the current
// offset and put back where it was on unlock. A counter lets nested locks (chat -> film preview) share one lock.
let locks = 0;
let saved = null;

function lock() {
    locks += 1;
    if (locks > 1) return;
    const {body, documentElement: html} = document;
    const scrollY = window.scrollY;
    saved = {
        scrollY,
        body: {position: body.style.position, top: body.style.top, left: body.style.left, right: body.style.right,
            width: body.style.width, paddingRight: body.style.paddingRight},
        html: {overflow: html.style.overflow, overscrollBehavior: html.style.overscrollBehavior},
    };
    // Keep the layout width when the desktop scrollbar disappears.
    const scrollbar = window.innerWidth - html.clientWidth;
    Object.assign(body.style, {position: 'fixed', top: `-${scrollY}px`, left: '0', right: '0', width: '100%',
        paddingRight: scrollbar > 0 ? `${scrollbar}px` : body.style.paddingRight});
    Object.assign(html.style, {overflow: 'hidden', overscrollBehavior: 'none'});
}

function unlock() {
    locks = Math.max(0, locks - 1);
    if (locks > 0 || !saved) return;
    Object.assign(document.body.style, saved.body);
    Object.assign(document.documentElement.style, saved.html);
    // 'instant' skips the html { scroll-behavior: smooth } animation, so the page is simply back where it was.
    window.scrollTo({top: saved.scrollY, left: 0, behavior: 'instant'});
    saved = null;
}

/** Locks page scrolling while `active` is true. */
export function useScrollLock(active) {
    useEffect(() => {
        if (!active) return undefined;
        lock();
        return unlock;
    }, [active]);
}
