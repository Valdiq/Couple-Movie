import React, {useId} from 'react';
import {useTranslation} from 'react-i18next';
import ModalOverlay from '@/components/ui/ModalOverlay';

/**
 * "Are you sure?" before a step that takes something away, often from other people too.
 *
 * @param action    the words on the button that does it, e.g. "Remove"
 * @param onConfirm called once; the dialog closes by itself
 */
export default function ConfirmDialog({open, onClose, title, body, action, onConfirm}) {
    const {t} = useTranslation('common');
    const id = useId();
    const button = 'min-h-11 flex-1 cursor-pointer rounded-xl px-4 py-2.5 text-sm font-semibold transition-opacity '
        + 'hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2';
    return (
        <ModalOverlay open={open} onClose={onClose} labelledBy={`${id}-title`} describedBy={`${id}-body`} className="max-w-sm">
            {/* Cards that open it are clickable themselves; React passes clicks in the portal up to them. */}
            <div onClick={(e) => e.stopPropagation()}>
                <h2 id={`${id}-title`} className="text-lg font-bold text-foreground">{title}</h2>
                <p id={`${id}-body`} className="mt-2 break-words text-sm text-muted-foreground">{body}</p>
                <div className="mt-6 flex gap-3">
                    <button type="button" onClick={onClose} className={`${button} border border-border text-foreground`}>
                        {t('actions.back')}
                    </button>
                    <button type="button" onClick={() => {
                        onClose();
                        onConfirm();
                    }} className={`${button} bg-destructive text-destructive-foreground`}>
                        {action}
                    </button>
                </div>
            </div>
        </ModalOverlay>
    );
}
