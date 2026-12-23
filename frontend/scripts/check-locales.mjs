// P5.2: every language has the same translation keys as English (src/locales/en), the plural forms its
// grammar needs (Intl.PluralRules), and the same {{placeholders}} and <tags> in every text.
// Run: node scripts/check-locales.mjs  (npm run i18n:check). Exits 1 and lists the problems if any.
import {readdirSync, readFileSync} from 'node:fs';
import {join, dirname} from 'node:path';
import {fileURLToPath} from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'locales');
const PLURAL = /_(zero|one|two|few|many|other)$/;

function flatten(obj, prefix = '', out = {}) {
    for (const [k, v] of Object.entries(obj)) {
        const key = prefix ? `${prefix}.${k}` : k;
        if (v && typeof v === 'object') flatten(v, key, out);
        else out[key] = v;
    }
    return out;
}

const tokens = (text) => [...String(text).matchAll(/\{\{\s*([\w.]+)[^}]*\}\}|<\/?(\w+)\s*\/?>/g)]
    .map((m) => (m[1] ? `{{${m[1]}}}` : `<${m[2]}>`)).sort().join(' ');

/** Groups plural variants (key_one, key_other ...) under their base key. */
function group(flat) {
    const bases = {};
    for (const [key, value] of Object.entries(flat)) {
        const m = key.match(PLURAL);
        const base = m && Object.keys(flat).some((k) => k !== key && k.replace(PLURAL, '') === key.replace(PLURAL, ''))
            ? key.replace(PLURAL, '') : key;
        (bases[base] ||= {})[m && base !== key ? m[1] : ''] = value;
    }
    return bases;
}

const load = (lng, ns) => JSON.parse(readFileSync(join(root, lng, `${ns}.json`), 'utf8'));
const languages = readdirSync(root, {withFileTypes: true}).filter((d) => d.isDirectory()).map((d) => d.name);
const namespaces = readdirSync(join(root, 'en')).filter((f) => f.endsWith('.json')).map((f) => f.slice(0, -5));
const errors = [];

for (const lng of languages.filter((l) => l !== 'en')) {
    const categories = new Intl.PluralRules(lng).resolvedOptions().pluralCategories;
    const files = readdirSync(join(root, lng)).filter((f) => f.endsWith('.json')).map((f) => f.slice(0, -5));
    for (const extra of files.filter((ns) => !namespaces.includes(ns))) errors.push(`${lng}/${extra}.json: not in en`);
    for (const ns of namespaces) {
        if (!files.includes(ns)) {
            errors.push(`${lng}/${ns}.json: missing`);
            continue;
        }
        const en = group(flatten(load('en', ns)));
        const other = group(flatten(load(lng, ns)));
        for (const base of Object.keys(en)) {
            if (!other[base]) {
                errors.push(`${lng}/${ns}: missing key ${base}`);
                continue;
            }
            const isPlural = !('' in en[base]);
            const want = isPlural ? categories : [''];
            for (const form of want) {
                const text = other[base][form];
                const label = form ? `${base}_${form}` : base;
                if (typeof text !== 'string' || !text.trim()) {
                    errors.push(`${lng}/${ns}: missing or empty ${label}`);
                } else if (tokens(text) !== tokens(isPlural ? en[base].other : en[base][''])) {
                    errors.push(`${lng}/${ns}: ${label} placeholders/tags differ from English`);
                }
            }
            for (const form of Object.keys(other[base]).filter((f) => !want.includes(f))) {
                errors.push(`${lng}/${ns}: unexpected form ${base}${form ? `_${form}` : ''}`);
            }
        }
        for (const base of Object.keys(other).filter((b) => !en[b])) errors.push(`${lng}/${ns}: extra key ${base}`);
    }
}

// Ukrainian wording rules (see "Ukrainian" in src/locales/README.md): polite «ви», one word per idea.
const w = (words) => new RegExp(`(?<![\\p{L}'])(?:${words})(?![\\p{L}'])`, 'iu');
const WORDING = {
    uk: [
        [w('ти|тебе|тобі|тобою|твій|твоя|твоє|твої|твого|твоєї|твоїх|твоїм|твоїми|твою'), 'use «ви», not «ти»'],
        [w('AI|Wrapped|Surprise Me|Pro'), 'use «ШІ», «кінопідсумки», «Здивуй мене», a real plan name'],
        [w("Group|Простір \\p{L}+|простір \\p{L}+"), 'use «Група», «Наша пара», «Наша група»'],
        [w('Мій список'), 'use «Обране»'],
        [w('запечат\\p{L}*|колод\\p{L}*|сесі\\p{L}*'), 'word-for-word translation, see README'],
        [/"/, 'use «» quotes'],
    ],
    pl: [
        [w('Wrapped|Surprise Me|Pro|Group'), 'use «podsumowanie», «Zaskocz mnie», a real plan name'],
        [w('przestrze\\p{L}*|zapieczęt\\p{L}*|tali\\p{L}|sesj\\p{L}*'), 'word-for-word translation, see README'],
        [/\(a\)/, 'write it without gender brackets'],
        [/"/, 'use „” quotes'],
    ],
    es: [
        [w('Wrapped|Surprise Me|Pro|Group'), 'use «resumen de cine», «Sorpréndeme», a real plan name'],
        [w('espacio de \\p{L}+|sellad\\p{L}+|baraja|sesi[oó]n(es)? en (vivo|directo)'), 'word-for-word translation, see README'],
        [/"/, 'use «» quotes'],
    ],
    fr: [
        [w('Wrapped|Surprise Me|Pro|Group'), 'use «rétro ciné», «Surprends-moi», a real plan name'],
        [w('tu|ton|tes|toi'), 'use «vous», not «tu»'],
        [w('espace (couple|groupe)|scell\\p{L}+|paquet|sessions?'), 'word-for-word translation, see README'],
        [/"/, 'use «» quotes'],
    ],
};
for (const [language, rules] of Object.entries(WORDING)) {
    for (const ns of namespaces) {
        for (const [key, text] of Object.entries(flatten(load(language, ns)))) {
            for (const [rule, why] of rules) if (rule.test(text.replace(/\{\{.*?\}\}/g, ''))) errors.push(`${language}/${ns}: ${key}: ${why}`);
        }
    }
}

if (errors.length) {
    console.error(`Locale check failed (${errors.length}):\n  ${errors.join('\n  ')}`);
    process.exit(1);
}
console.log(`Locale check passed: ${languages.length} languages x ${namespaces.length} namespaces.`);
