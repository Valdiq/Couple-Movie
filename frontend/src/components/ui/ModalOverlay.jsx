import React from 'react';
import {createPortal} from 'react-dom';
import {AnimatePresence, motion} from 'framer-motion';
import {useModalA11y} from '@/lib/useModalA11y';
import {useScrollLock} from '@/lib/useScrollLock';
import {cn} from '@/lib/utils';

/**
 * A confirmation window over the whole page. It is mounted on the body: inside a `glass` card, `position: fixed` is
 * measured from the card and later sections are painted on top. Escape, a click outside and `onClose` close it.
 */
export default function ModalOverlay({open, onClose, labelledBy, describedBy, className, children}) {
    const ref = useModalA11y(open, onClose);
    useScrollLock(open);
    return createPortal(
        <AnimatePresence>
            {open && (
                <motion.div initial={{opacity: 0}} animate={{opacity: 1}} exit={{opacity: 0}}
                            transition={{duration: 0.15, ease: 'easeOut'}}
                            className="fixed inset-0 z-[60] overflow-y-auto overscroll-contain bg-black/75 backdrop-blur-sm">
                    <div data-testid="modal-outside" onClick={onClose}
                         className="flex min-h-full items-center justify-center px-4 pt-[calc(1rem+env(safe-area-inset-top))] pb-[calc(1rem+env(safe-area-inset-bottom))]">
                        <motion.div ref={ref} role="alertdialog" aria-modal="true" tabIndex={-1}
                                    aria-labelledby={labelledBy} aria-describedby={describedBy}
                                    initial={{opacity: 0, scale: 0.96}} animate={{opacity: 1, scale: 1}}
                                    exit={{opacity: 0, scale: 0.96}} transition={{duration: 0.2, ease: 'easeOut'}}
                                    className={cn('w-full max-w-md rounded-2xl border border-white/10 bg-popover p-6 shadow-2xl', className)}
                                    onClick={(e) => e.stopPropagation()}>
                            {children}
                        </motion.div>
                    </div>
                </motion.div>
            )}
        </AnimatePresence>, document.body);
}
