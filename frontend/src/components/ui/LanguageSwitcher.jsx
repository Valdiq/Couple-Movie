import React from 'react';
import {useTranslation} from 'react-i18next';
import {Languages} from 'lucide-react';
import {LANGUAGES, currentLanguage} from '@/i18n';
import {cn} from '@/lib/utils';
import {Select, SelectContent, SelectItem, SelectTrigger, SelectValue} from '@/components/ui/select';

/**
 * P5.2, R-06: the language picker uses the app's styled Select (Radix: keyboard and screen-reader support), not the
 * native dropdown whose open list looks like the operating system. The choice is saved by the i18next detector.
 */
export default function LanguageSwitcher({className, id = 'language-switcher'}) {
    const {t, i18n} = useTranslation();
    return (
        <div className={cn('flex items-center gap-1.5 text-muted-foreground', className)}>
            <Languages className="h-4 w-4" aria-hidden="true"/>
            <label htmlFor={id} className="sr-only">{t('language.label')}</label>
            <Select value={currentLanguage()} onValueChange={(code) => i18n.changeLanguage(code)}>
                <SelectTrigger id={id} className="h-8 w-auto min-w-[7.5rem] cursor-pointer gap-2 rounded-lg px-2.5 text-xs font-medium text-foreground">
                    <SelectValue/>
                </SelectTrigger>
                <SelectContent>
                    {LANGUAGES.map((l) => (
                        <SelectItem key={l.code} value={l.code} lang={l.code} className="cursor-pointer text-sm">{l.name}</SelectItem>
                    ))}
                </SelectContent>
            </Select>
        </div>
    );
}
