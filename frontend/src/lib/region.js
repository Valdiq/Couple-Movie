// F-03: the country for "where to watch" when the person saved none: the region of the first browser language that
// has one (en-GB -> GB), else the usual country of the interface languages (pl -> PL), else nothing (the server uses US).
const LANGUAGE_COUNTRY = {pl: 'PL', uk: 'UA', de: 'DE', es: 'ES', fr: 'FR', it: 'IT', pt: 'BR'};

export function browserCountry(languages = typeof navigator === 'undefined' ? []
    : (navigator.languages?.length ? navigator.languages : [navigator.language])) {
    const tags = (languages || []).filter(Boolean).map(String);
    for (const tag of tags) {
        const region = tag.split(/[-_]/).slice(1).find((part) => /^[A-Za-z]{2}$/.test(part));
        if (region) return region.toUpperCase();
    }
    for (const tag of tags) {
        const country = LANGUAGE_COUNTRY[tag.toLowerCase().split(/[-_]/)[0]];
        if (country) return country;
    }
    return undefined;
}

/** The country's name in the interface language, or the code when the browser cannot name it. */
export function countryName(code, language) {
    if (!code) return '';
    try {
        return new Intl.DisplayNames([language || 'en'], {type: 'region'}).of(code) || code;
    } catch {
        return code;
    }
}
