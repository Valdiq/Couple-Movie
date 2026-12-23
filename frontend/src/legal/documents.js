// Legal texts (P7.1): one Markdown file per language in ./texts, rendered by LegalPage. English is the source: change it
// first, then every other language, and update LAST_UPDATED (docs/legal/README.md). Prices come from lib/pricing.js and
// limits from GET /api/v1/plans, so the terms never disagree with the pricing page.
import {PRICES, formatPrice} from '@/lib/pricing';
import en from './texts/en';

export const LAST_UPDATED = '2026-12-23';
export const CONTACT = 'couplemovie.info@gmail.com';

const lazy = import.meta.glob(['./texts/*.js', '!./texts/en.js'], {import: 'default'});

/** The three texts in one language; English when the language has no text or its file does not load. */
export async function loadTexts(language) {
    const load = lazy[`./texts/${language}.js`];
    if (!load) return {language: 'en', texts: en};
    try {
        return {language, texts: await load()};
    } catch {
        return {language: 'en', texts: en};
    }
}

/** Default limits, used while GET /api/v1/plans is loading or unreachable. */
const DEFAULT_LIMITS = {trialDays: 7, unlockDays: 21, maxSlots: 10};

/** Contact, prices and limits the texts mention, formatted for the language. */
export function legalValues(language, limits) {
    const usd = (n) => formatPrice(n, language);
    return {
        contact: `[${CONTACT}](mailto:${CONTACT})`,
        price: {
            soloMonth: usd(PRICES.solo.month), soloYear: usd(PRICES.solo.year),
            duoMonth: usd(PRICES.duo.month), duoYear: usd(PRICES.duo.year),
            group: usd(PRICES.group.month), extraSlot: usd(PRICES.group.extraSlot),
        },
        includedSlots: PRICES.group.includedSlots,
        trialDays: limits?.trialDays ?? DEFAULT_LIMITS.trialDays,
        unlockDays: limits?.unlockDays ?? DEFAULT_LIMITS.unlockDays,
        maxSlots: limits?.group?.maxSlots ?? DEFAULT_LIMITS.maxSlots,
    };
}
