// F-05: two small cards at the bottom of the screen: "a new version is ready" (reload when the user agrees) and
// "install the app" (Android/desktop install prompt, or the iOS Add to Home Screen hint). Dismissing install hides
// it for 30 days.
import React, {useEffect, useState} from 'react';
import {AnimatePresence, motion} from 'framer-motion';
import {Download, RefreshCw, Share, X} from 'lucide-react';
import {useTranslation} from 'react-i18next';
import {applyUpdate, onUpdateWaiting} from '@/pwa/register';
import {dismissedRecently, isIosSafari, isStandalone, rememberDismiss} from '@/pwa/install';

const card = 'pointer-events-auto flex w-full max-w-sm items-start gap-3 rounded-2xl border border-white/10 bg-popover/95 p-4 shadow-ticket';
const primary = 'inline-flex cursor-pointer items-center gap-1.5 rounded-lg bg-primary shadow-ticket px-3 py-1.5 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';
const quiet = 'cursor-pointer rounded-lg px-3 py-1.5 text-sm text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';
const enter = {initial: {opacity: 0, y: 16}, animate: {opacity: 1, y: 0}, exit: {opacity: 0, y: 16}, transition: {duration: 0.2, ease: 'easeOut'}};

/** offerInstall={false} holds the install card back on pages where it would cover the main buttons (landing, sign-up). */
export default function PwaPrompts({offerInstall = true}) {
    const {t} = useTranslation('push');
    const [updateReady, setUpdateReady] = useState(false);
    const [deferred, setDeferred] = useState(null);
    const [ios, setIos] = useState(false);
    const [hidden, setHidden] = useState(() => isStandalone() || dismissedRecently());

    useEffect(() => onUpdateWaiting(setUpdateReady), []);

    useEffect(() => {
        if (hidden) return undefined;
        const onPrompt = (event) => {
            event.preventDefault();
            setDeferred(event);
        };
        const onInstalled = () => setHidden(true);
        window.addEventListener('beforeinstallprompt', onPrompt);
        window.addEventListener('appinstalled', onInstalled);
        setIos(isIosSafari());
        return () => {
            window.removeEventListener('beforeinstallprompt', onPrompt);
            window.removeEventListener('appinstalled', onInstalled);
        };
    }, [hidden]);

    const dismiss = () => {
        rememberDismiss();
        setHidden(true);
    };

    const install = async () => {
        const event = deferred;
        setDeferred(null);
        event.prompt();
        const choice = await event.userChoice.catch(() => null);
        if (choice?.outcome !== 'accepted') dismiss();
    };

    const showInstall = offerInstall && !hidden && !updateReady && (deferred || ios);

    return (
        <div className="pointer-events-none fixed inset-x-0 bottom-[calc(5rem+var(--tab-bar)+env(safe-area-inset-bottom))] z-40 flex justify-center px-4 sm:bottom-[calc(1.5rem+env(safe-area-inset-bottom))] sm:left-6 sm:right-auto sm:justify-start">
            <AnimatePresence>
                {updateReady && (
                    <motion.div key="update" role="status" className={card} {...enter}>
                        <RefreshCw className="mt-0.5 h-5 w-5 shrink-0 text-primary" aria-hidden="true"/>
                        <div className="flex-1">
                            <p className="text-sm text-foreground">{t('update.body')}</p>
                            <div className="mt-3 flex gap-2">
                                <button type="button" className={primary} onClick={applyUpdate}>{t('update.action')}</button>
                                <button type="button" className={quiet} onClick={() => setUpdateReady(false)}>{t('update.dismiss')}</button>
                            </div>
                        </div>
                    </motion.div>
                )}
                {showInstall && (
                    <motion.section key="install" aria-labelledby="install-title" className={card} {...enter}>
                        <img src="/icons/icon-192.png?v=2" alt="" className="h-10 w-10 shrink-0 rounded-xl"/>
                        <div className="flex-1">
                            <p id="install-title" className="text-sm font-semibold text-foreground">{t('install.title')}</p>
                            <p className="mt-0.5 text-sm text-muted-foreground">
                                {deferred ? t('install.body') : (
                                    <>
                                        <Share className="mr-1 inline h-4 w-4 align-text-bottom" aria-hidden="true"/>
                                        {t('install.iosBody')}
                                    </>
                                )}
                            </p>
                            {deferred && (
                                <div className="mt-3 flex gap-2">
                                    <button type="button" className={primary} onClick={install}>
                                        <Download className="h-4 w-4" aria-hidden="true"/>{t('install.action')}
                                    </button>
                                    <button type="button" className={quiet} onClick={dismiss}>{t('install.dismiss')}</button>
                                </div>
                            )}
                        </div>
                        <button type="button" onClick={dismiss} aria-label={t('install.dismiss')}
                                className="cursor-pointer rounded-md p-1 text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
                            <X className="h-4 w-4" aria-hidden="true"/>
                        </button>
                    </motion.section>
                )}
            </AnimatePresence>
        </div>
    );
}
