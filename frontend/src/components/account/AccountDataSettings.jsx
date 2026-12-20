// IMP-13 (P7.1): the Profile panel "Your data": download a JSON export of the account, or delete it after typing the
// account email again. After deletion the browser is signed out and sent to the start page.
import React, {useState} from 'react';
import {AnimatePresence, motion} from 'framer-motion';
import {Download, Loader2, ShieldCheck, Trash2} from 'lucide-react';
import {useTranslation} from 'react-i18next';
import {useNavigate} from 'react-router-dom';
import {accountService, downloadJson} from '@/services/accountService';
import {useAuth} from '@/lib/AuthContext';
import {useModalA11y} from '@/lib/useModalA11y';
import LegalTrans from '@/legal/LegalTrans';

const secondary = 'inline-flex cursor-pointer items-center gap-2 rounded-xl glass px-4 py-2 text-sm font-medium '
    + 'text-foreground transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 '
    + 'focus-visible:ring-ring disabled:opacity-50';
const danger = 'inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-red-700 px-4 py-2 text-sm '
    + 'font-semibold text-white transition-colors hover:bg-red-800 focus-visible:outline-none focus-visible:ring-2 '
    + 'focus-visible:ring-ring focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50';

export default function AccountDataSettings() {
    const {t} = useTranslation('legal');
    const {user, logout} = useAuth();
    const navigate = useNavigate();
    const [exporting, setExporting] = useState(false);
    const [notice, setNotice] = useState(null);
    const [open, setOpen] = useState(false);
    const [typed, setTyped] = useState('');
    const [deleting, setDeleting] = useState(false);
    const [error, setError] = useState(null);

    const close = () => {
        if (deleting) return;
        setOpen(false);
        setTyped('');
        setError(null);
    };
    const dialogRef = useModalA11y(open, close);
    const email = user?.email || '';
    const matches = typed.trim().toLowerCase() === email.toLowerCase() && email !== '';

    const exportData = async () => {
        setExporting(true);
        setNotice(null);
        try {
            const data = await accountService.exportData();
            downloadJson(data, `couple-movie-data-${new Date().toISOString().slice(0, 10)}.json`);
            setNotice({ok: true, text: t('account.exportDone')});
        } catch {
            setNotice({ok: false, text: t('account.exportFailed')});
        } finally {
            setExporting(false);
        }
    };

    const deleteAccount = async (e) => {
        e.preventDefault();
        if (!matches) {
            setError(t('account.dialog.mismatch'));
            return;
        }
        setDeleting(true);
        setError(null);
        try {
            await accountService.deleteAccount(typed.trim());
        } catch (err) {
            setError(err?.response?.data?.code === 'DELETE_CONFIRMATION_MISMATCH'
                ? t('account.dialog.mismatch') : t('account.dialog.failed'));
            setDeleting(false);
            return;
        }
        await logout();
        navigate('/', {replace: true});
    };

    return (
        <section aria-labelledby="your-data-title" className="rounded-2xl glass p-5">
            <h2 id="your-data-title" className="mb-2 flex items-center gap-2 text-base font-semibold text-foreground">
                <ShieldCheck className="h-5 w-5 text-primary" aria-hidden="true"/>{t('account.title')}
            </h2>
            <p className="text-sm text-muted-foreground">{t('account.intro')}</p>
            <div className="mt-4 flex flex-wrap gap-3">
                <button type="button" onClick={exportData} disabled={exporting} className={secondary}>
                    {exporting ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> :
                        <Download className="h-4 w-4" aria-hidden="true"/>}
                    {exporting ? t('account.exporting') : t('account.export')}
                </button>
                <button type="button" onClick={() => setOpen(true)}
                        className={`${secondary} text-red-300 hover:text-red-200`}>
                    <Trash2 className="h-4 w-4" aria-hidden="true"/>{t('account.delete')}
                </button>
            </div>
            <p role="status" aria-live="polite"
               className={`mt-3 text-sm ${notice?.ok ? 'text-green-400' : 'text-red-400'}`}>{notice?.text}</p>
            <LegalTrans i18nKey="account.learnMore" className="mt-2 text-xs text-muted-foreground"/>

            <AnimatePresence>
                {open && (
                    <motion.div initial={{opacity: 0}} animate={{opacity: 1}} exit={{opacity: 0}}
                                transition={{duration: 0.15, ease: 'easeOut'}}
                                className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm"
                                onClick={close}>
                        <motion.div ref={dialogRef} role="alertdialog" aria-modal="true" tabIndex={-1}
                                    aria-labelledby="delete-account-title" aria-describedby="delete-account-body"
                                    initial={{opacity: 0, scale: 0.96}} animate={{opacity: 1, scale: 1}}
                                    exit={{opacity: 0, scale: 0.96}} transition={{duration: 0.2, ease: 'easeOut'}}
                                    className="w-full max-w-md rounded-2xl glass p-6" onClick={(e) => e.stopPropagation()}>
                            <h2 id="delete-account-title" className="mb-2 text-xl font-bold text-foreground">
                                {t('account.dialog.title')}
                            </h2>
                            <p id="delete-account-body" className="text-sm text-muted-foreground">{t('account.dialog.body')}</p>
                            <form onSubmit={deleteAccount} className="mt-5 space-y-3" noValidate>
                                <label htmlFor="delete-account-email" className="block text-sm text-foreground">
                                    {t('account.dialog.label', {email})}
                                </label>
                                <input id="delete-account-email" type="email" autoComplete="off" value={typed}
                                       onChange={(e) => setTyped(e.target.value)}
                                       aria-invalid={error ? 'true' : undefined}
                                       aria-describedby={error ? 'delete-account-error' : undefined}
                                       className="w-full rounded-xl border border-border bg-background px-4 py-2.5 text-sm text-foreground focus:border-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-ring"/>
                                {error && <p id="delete-account-error" role="alert" className="text-sm text-red-400">{error}</p>}
                                <div className="flex gap-3 pt-2">
                                    <button type="button" onClick={close} disabled={deleting}
                                            className={`${secondary} flex-1 justify-center`}>{t('common:actions.cancel')}</button>
                                    <button type="submit" disabled={!matches || deleting} className={`${danger} flex-1`}>
                                        {deleting ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/> :
                                            <Trash2 className="h-4 w-4" aria-hidden="true"/>}
                                        {deleting ? t('account.dialog.deleting') : t('account.dialog.confirm')}
                                    </button>
                                </div>
                            </form>
                        </motion.div>
                    </motion.div>
                )}
            </AnimatePresence>
        </section>
    );
}
