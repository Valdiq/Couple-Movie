import React, {useEffect, useState} from 'react';
import {useSearchParams, Link} from 'react-router-dom';
import {motion} from 'framer-motion';
import {CheckCircle2, XCircle, Loader2} from 'lucide-react';
import {authService} from '@/services/authService';
import {useTranslation} from 'react-i18next';

export default function VerifyEmail() {
    const {t} = useTranslation('auth');
    const [searchParams] = useSearchParams();
    const token = searchParams.get('token');
    const [status, setStatus] = useState('loading');
    const [errorMsg, setErrorMsg] = useState('');

    useEffect(() => {
        if (!token) {
            setStatus('error');
            setErrorMsg(t('verify.noToken'));
            return;
        }

        const verify = async () => {
            try {
                await authService.verifyEmail(token);
                setStatus('success');
            } catch (err) {
                setStatus('error');
                setErrorMsg(err.response?.data?.message || err.response?.data?.error || t('verify.failed'));
            }
        };
        verify();
    }, [token]);

    return (
        <div className="flex min-h-screen items-center justify-center p-4">
            <motion.div initial={{opacity: 0, scale: 0.95}} animate={{opacity: 1, scale: 1}}
                        className="w-full max-w-md rounded-3xl border border-border bg-card p-8 text-center shadow-2xl">

                {status === 'loading' && (
                    <div className="py-8">
                        <Loader2 className="mx-auto h-12 w-12 animate-spin text-primary"/>
                        <h1 className="mt-4 text-xl font-bold text-foreground">{t('verify.loadingTitle')}</h1>
                        <p className="mt-2 text-sm text-muted-foreground">{t('verify.loadingBody')}</p>
                    </div>
                )}

                {status === 'success' && (
                    <div className="py-4">
                        <div
                            className="mx-auto mb-6 flex h-20 w-20 items-center justify-center rounded-full bg-green-900/30">
                            <CheckCircle2 className="h-10 w-10 text-green-500"/>
                        </div>
                        <h1 className="mb-2 text-2xl font-bold text-foreground">{t('verify.successTitle')}</h1>
                        <p className="mb-8 text-muted-foreground">{t('verify.successBody')}</p>
                        <Link to="/"
                              className="inline-block w-full rounded-xl bg-gradient-to-r from-primary to-accent py-3.5 font-bold text-primary-foreground transition-all hover:opacity-90">
                            {t('verify.goHome')}
                        </Link>
                    </div>
                )}

                {status === 'error' && (
                    <div className="py-4">
                        <div
                            className="mx-auto mb-6 flex h-20 w-20 items-center justify-center rounded-full bg-red-900/30">
                            <XCircle className="h-10 w-10 text-red-500"/>
                        </div>
                        <h1 className="mb-2 text-2xl font-bold text-foreground">{t('verify.failedTitle')}</h1>
                        <p className="mb-8 text-muted-foreground">{errorMsg}</p>
                        <Link to="/profile"
                              className="inline-block w-full rounded-xl border border-border bg-secondary py-3.5 font-bold text-foreground transition-all hover:bg-secondary/80">
                            {t('verify.goProfile')}
                        </Link>
                    </div>
                )}
            </motion.div>
        </div>
    );
}
