import React from 'react';
import {useTranslation} from 'react-i18next';
import {Languages} from 'lucide-react';
import {LANGUAGES, currentLanguage} from '@/i18n';
import {cn} from '@/lib/utils';

/** P5.2: a plain select in the existing muted style. The choice is saved by the i18next detector (localStorage). */
export default function LanguageSwitcher({className, id = 'language-switcher'}) {
    const {t, i18n} = useTranslation();
    return (
        <div className={cn('flex items-center gap-1.5 text-muted-foreground', className)}>
            <Languages className="h-4 w-4" aria-hidden="true"/>
            <label htmlFor={id} className="sr-only">{t('language.label')}</label>
            <select
                id={id}
                value={currentLanguage()}
                onChange={(e) => i18n.changeLanguage(e.target.value)}
                className="cursor-pointer rounded-lg border border-border bg-background px-2 py-1 text-xs font-medium text-foreground hover:bg-secondary"
            >
                {LANGUAGES.map((l) => (
                    <option key={l.code} value={l.code} lang={l.code}>{l.name}</option>
                ))}
            </select>
        </div>
    );
}
