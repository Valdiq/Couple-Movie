// P5.2: interface translation with react-i18next. English is bundled; the other languages load on demand.
// Language choice: saved choice (localStorage "lang"), then the browser languages, then English.
import i18n from 'i18next';
import {initReactI18next} from 'react-i18next';
import LanguageDetector from 'i18next-browser-languagedetector';

export const LANGUAGES = [
    {code: 'en', name: 'English'},
    {code: 'pl', name: 'Polski'},
    {code: 'uk', name: 'Українська'},
    {code: 'de', name: 'Deutsch'},
    {code: 'es', name: 'Español'},
    {code: 'fr', name: 'Français'},
    {code: 'pt-BR', name: 'Português (Brasil)'},
    {code: 'it', name: 'Italiano'},
];
export const SUPPORTED = LANGUAGES.map((l) => l.code);
export const NAMESPACES = ['common', 'auth', 'home', 'search', 'favorites', 'couple', 'group', 'profile',
    'pricing', 'welcome', 'movie', 'chat', 'errors', 'import', 'swipe', 'push', 'taste', 'sealed', 'vote', 'surprise', 'skips', 'nights', 'wrapped', 'watch', 'legal'];
export const STORAGE_KEY = 'lang';

/** Maps any browser tag (pt-PT, de-AT, uk-UA, en-GB) to a supported language, or undefined. */
export function toSupported(tag) {
    if (!tag) return undefined;
    const lower = String(tag).toLowerCase();
    const exact = SUPPORTED.find((c) => c.toLowerCase() === lower);
    if (exact) return exact;
    const base = lower.split('-')[0];
    return SUPPORTED.find((c) => c.toLowerCase().split('-')[0] === base);
}

const english = import.meta.glob('./locales/en/*.json', {eager: true, import: 'default'});
const lazy = import.meta.glob(['./locales/*/*.json', '!./locales/en/*.json'], {import: 'default'});

const resources = {en: {}};
for (const [path, data] of Object.entries(english)) {
    resources.en[path.match(/\/([^/]+)\.json$/)[1]] = data;
}

const lazyBackend = {
    type: 'backend',
    init() {
    },
    read(lng, ns, callback) {
        const load = lazy[`./locales/${lng}/${ns}.json`];
        if (!load) {
            callback(null, {});
            return;
        }
        load().then((data) => callback(null, data), (err) => callback(err, null));
    },
};

i18n
    .use(lazyBackend)
    .use(LanguageDetector)
    .use(initReactI18next)
    .init({
        resources,
        partialBundledLanguages: true,
        supportedLngs: SUPPORTED,
        fallbackLng: 'en',
        load: 'currentOnly',
        ns: NAMESPACES,
        defaultNS: 'common',
        detection: {
            order: ['localStorage', 'navigator'],
            lookupLocalStorage: STORAGE_KEY,
            caches: ['localStorage'],
            convertDetectedLanguage: (lng) => toSupported(lng) || 'en',
        },
        interpolation: {escapeValue: false},
        react: {useSuspense: false},
        returnNull: false,
    });

function syncDocumentLanguage(lng) {
    if (typeof document !== 'undefined') document.documentElement.lang = lng || 'en';
}

syncDocumentLanguage(i18n.resolvedLanguage || i18n.language);
i18n.on('languageChanged', syncDocumentLanguage);

/** The current language as a BCP 47 tag for Accept-Language. */
export function currentLanguage() {
    return toSupported(i18n.resolvedLanguage || i18n.language) || 'en';
}

export default i18n;
