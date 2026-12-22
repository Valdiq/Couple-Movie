/** The film's genres ("Drama, Romance") in the interface language. */
export function genreNames(t, genre) {
    if (!genre || genre === 'N/A') return [];
    return String(genre).split(',').map((g) => g.trim()).filter(Boolean)
        .map((g) => t(`common:genres.${g}`, {defaultValue: g}));
}

/** The film's length ("101 min") in the interface language; any other format stays as it is. */
export function runtimeText(t, runtime) {
    if (!runtime || runtime === 'N/A') return '';
    const minutes = /^(\d+)(?: min)?$/.exec(String(runtime).trim());
    return minutes ? t('common:minutes', {value: minutes[1]}) : String(runtime);
}
