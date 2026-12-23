// F-09: "Not for me" under a recommendation card. One tap hides the film and teaches the recommendations to show
// fewer like it; the card's place then offers Undo until the list is loaded again.
import React, {useEffect, useRef, useState} from 'react';
import {EyeOff, Undo2} from 'lucide-react';
import {useTranslation} from 'react-i18next';
import {skipService} from '@/services/skipService';

const linkButton = 'inline-flex cursor-pointer items-center gap-1.5 rounded-lg px-2 py-1 text-xs font-medium '
    + 'text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground focus-visible:outline-none '
    + 'focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50';

/** Renders {@code children} (the card) with "Not for me" below it, or the undo slot once the film was hidden. */
export default function NotForMe({movieId, title, children}) {
    const {t} = useTranslation('skips');
    const [hidden, setHidden] = useState(false);
    const [busy, setBusy] = useState(false);
    const [failed, setFailed] = useState(false);
    const undoRef = useRef(null);
    const hideRef = useRef(null);
    const moved = useRef(false);

    // Keep keyboard focus on the control that replaced the one just pressed.
    useEffect(() => {
        if (!moved.current) return;
        (hidden ? undoRef : hideRef).current?.focus();
    }, [hidden]);

    const change = async (next) => {
        setBusy(true);
        setFailed(false);
        try {
            if (next) await skipService.notForMe(movieId);
            else await skipService.undoNotForMe(movieId);
            moved.current = true;
            setHidden(next);
        } catch {
            setFailed(true);
        } finally {
            setBusy(false);
        }
    };

    if (hidden) {
        return (
            <div className="flex aspect-[2/3] flex-col items-center justify-center gap-3 rounded-xl border border-dashed border-border bg-card/40 p-4 text-center">
                <p role="status" className="text-sm text-muted-foreground">{t('notForMe.done', {title})}</p>
                <button ref={undoRef} type="button" className={linkButton} onClick={() => change(false)} disabled={busy}
                        aria-label={t('notForMe.undoLabel', {title})}>
                    <Undo2 className="h-3.5 w-3.5" aria-hidden="true"/>{t('notForMe.undo')}
                </button>
                {failed && <p role="alert" className="text-xs text-red-400">{t('notForMe.failed')}</p>}
            </div>
        );
    }
    return (
        <div className="flex h-full flex-col">
            <div className="flex-1">{children}</div>
            <div className="mt-2 flex justify-center">
                <button ref={hideRef} type="button" className={linkButton} onClick={() => change(true)} disabled={busy}
                        aria-label={t('notForMe.label', {title})}>
                    <EyeOff className="h-3.5 w-3.5" aria-hidden="true"/>{t('notForMe.action')}
                </button>
            </div>
            {failed && <p role="alert" className="mt-1 text-center text-xs text-red-400">{t('notForMe.failed')}</p>}
        </div>
    );
}
