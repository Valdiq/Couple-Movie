import React from 'react';
import {RefreshCw, WifiOff} from 'lucide-react';
import {useTranslation} from 'react-i18next';

// Shown when the API cannot be reached (network error or 5xx), so a signed-in user
// is never told to "log in" just because the server is down (IMP-07, T-17).
export default function ServerUnreachable({onRetry, fullScreen = true}) {
    const {t} = useTranslation();
    return (
        <div className={`flex items-center justify-center px-4 ${fullScreen ? 'min-h-screen' : 'py-16'}`}>
            <div role="alert" className="max-w-sm text-center">
                <WifiOff className="mx-auto mb-4 h-14 w-14 text-muted-foreground" aria-hidden="true"/>
                <h2 className="mb-2 text-2xl font-bold text-foreground">{t('server.title')}</h2>
                <p className="mb-6 text-muted-foreground">
                    {t('server.body')}
                </p>
                {onRetry && (
                    <button
                        type="button"
                        onClick={onRetry}
                        className="inline-flex cursor-pointer items-center gap-2 rounded-xl bg-gradient-to-r from-primary to-accent px-6 py-3 font-semibold text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2"
                    >
                        <RefreshCw className="h-4 w-4" aria-hidden="true"/>
                        {t('actions.tryAgain')}
                    </button>
                )}
            </div>
        </div>
    );
}
