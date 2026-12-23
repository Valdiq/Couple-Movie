import {useEffect} from 'react';

// R-03: one shared page scroll lock for hand-built modals and the phone chat sheet. iOS Safari ignores
// `overflow: hidden` on the body for touch scrolling, so the body is pinned with `position: fixed` at the current
// offset and put back where it was on unlock. A counter lets nested locks (chat -> film preview) share one lock.
//
// With the on-screen keyboard open iOS still pans the whole page when a drag starts on something that cannot scroll
// itself (a header, an input row, a list at its end), pinned body or not. So while locked, a drag only goes through
// when an element under the finger can scroll that way.
let locks = 0;
let saved = null;

let touch = null;

function canScroll(target, dx, dy) {
    const vertical = Math.abs(dy) >= Math.abs(dx);
    for (let el = target instanceof Element ? target : target?.parentElement; el && el !== document.body; el = el.parentElement) {
        if (el.matches('input[type="range"]')) return true;
        const style = getComputedStyle(el);
        if (!/auto|scroll/.test(vertical ? style.overflowY : style.overflowX)) continue;
        const max = vertical ? el.scrollHeight - el.clientHeight : el.scrollWidth - el.clientWidth;
        if (max <= 0) continue;
        // Finger down or right (positive) scrolls back; fractions of a pixel count as the end.
        const [move, at] = vertical ? [dy, el.scrollTop] : [dx, el.scrollLeft];
        if (move > 0 ? at > 0 : at < max - 1) return true;
    }
    return false;
}

const onTouchStart = (e) => {
    touch = e.touches.length === 1 ? {x: e.touches[0].clientX, y: e.touches[0].clientY} : null;
};

const onTouchMove = (e) => {
    // Two fingers: pinch zoom stays available.
    if (!touch || e.touches.length !== 1 || !e.cancelable) return;
    if (!canScroll(e.target, e.touches[0].clientX - touch.x, e.touches[0].clientY - touch.y)) e.preventDefault();
};

function lock() {
    locks += 1;
    if (locks > 1) return;
    const {body, documentElement: html} = document;
    const scrollY = window.scrollY;
    document.addEventListener('touchstart', onTouchStart, {passive: true});
    document.addEventListener('touchmove', onTouchMove, {passive: false});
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
    document.removeEventListener('touchstart', onTouchStart);
    document.removeEventListener('touchmove', onTouchMove);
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
