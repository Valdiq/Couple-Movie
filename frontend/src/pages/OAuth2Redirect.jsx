import React, {useEffect, useRef} from 'react';
import {authService} from '@/services/authService';
import {useTranslation} from 'react-i18next';

// Google sign-in lands here with a one-time code (never a token); swap it for a JWT (IMP-04).
const OAuth2Redirect = () => {
    const {t} = useTranslation('auth');
    const started = useRef(false);

    useEffect(() => {
        if (started.current) return; // the code works once; React StrictMode runs effects twice
        started.current = true;
        const code = new URLSearchParams(window.location.search).get('code');
        if (!code) {
            window.location.replace('/login?error=oauth_failed');
            return;
        }
        authService.exchangeOAuthCode(code)
            .then((data) => {
                localStorage.setItem('jwt', data.token);
                window.location.replace('/');
            })
            .catch((error) => {
                const {code: problem, until} = error.response?.data || {};
                const blocked = {ACCOUNT_PAUSED: 'account_paused', ACCOUNT_BANNED: 'account_banned'}[problem];
                window.location.replace(`/login?${new URLSearchParams({error: blocked || 'oauth_failed', ...(blocked && until && {until})})}`);
            });
    }, []);

    return (
        <div className="min-h-screen flex items-center justify-center">
            <div className="text-muted-foreground text-lg" role="status">{t("oauth.signingIn")}</div>
        </div>
    );
};

export default OAuth2Redirect;
