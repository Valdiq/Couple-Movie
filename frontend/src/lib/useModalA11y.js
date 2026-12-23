import {useEffect, useRef} from 'react';

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * Keyboard behaviour for hand-built modals (P5.1): moves focus into the dialog when it opens,
 * keeps Tab inside it, closes on Escape and returns focus to the element that opened it.
 * Returns a ref for the dialog container.
 */
export function useModalA11y(isOpen, onClose) {
    const ref = useRef(null);
    const onCloseRef = useRef(onClose);
    onCloseRef.current = onClose;

    useEffect(() => {
        if (!isOpen) return undefined;
        const opener = document.activeElement;
        const focusables = () => [...(ref.current?.querySelectorAll(FOCUSABLE) || [])];
        // Wait one frame so the dialog content is mounted.
        const frame = requestAnimationFrame(() => {
            if (ref.current && !ref.current.contains(document.activeElement)) {
                (focusables()[0] || ref.current).focus();
            }
        });
        const onKeyDown = (e) => {
            // A window opened on top of this one (PlanPrompt) handles its own keys.
            if (document.activeElement?.closest('[data-top-layer]')) return;
            if (e.key === 'Escape') {
                e.stopPropagation();
                onCloseRef.current?.();
                return;
            }
            if (e.key !== 'Tab' || !ref.current) return;
            const items = focusables();
            if (items.length === 0) return;
            const first = items[0];
            const last = items[items.length - 1];
            if (e.shiftKey && document.activeElement === first) {
                e.preventDefault();
                last.focus();
            } else if (!e.shiftKey && document.activeElement === last) {
                e.preventDefault();
                first.focus();
            } else if (!ref.current.contains(document.activeElement)) {
                e.preventDefault();
                first.focus();
            }
        };
        document.addEventListener('keydown', onKeyDown);
        return () => {
            cancelAnimationFrame(frame);
            document.removeEventListener('keydown', onKeyDown);
            if (opener && typeof opener.focus === 'function' && document.contains(opener)) opener.focus();
        };
    }, [isOpen]);

    return ref;
}
