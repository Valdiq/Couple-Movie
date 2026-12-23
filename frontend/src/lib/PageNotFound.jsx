import {Link, useLocation} from 'react-router-dom';
import {useTranslation} from 'react-i18next';
import {Home} from 'lucide-react';
import {Button} from '@/components/ui/button';
import HangingTicket from '@/components/ui/HangingTicket';

export default function PageNotFound() {
    const pageName = useLocation().pathname.substring(1);
    const {t} = useTranslation();
    return (
        <div className="flex min-h-screen items-center justify-center p-6 text-center">
            <div className="w-full max-w-md">
                {/* eslint-disable-next-line i18next/no-literal-string */}
                <HangingTicket><span className="font-display text-xl font-bold">404</span></HangingTicket>
                <h1 className="mb-2 text-3xl font-bold text-foreground">{t('notFound.title')}</h1>
                <p className="mb-6 break-words leading-relaxed text-muted-foreground">{t('notFound.body', {page: pageName})}</p>
                <Button asChild size="lg">
                    <Link to="/"><Home aria-hidden="true"/>{t('notFound.goHome')}</Link>
                </Button>
            </div>
        </div>
    );
}
