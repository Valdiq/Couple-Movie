import React, {useEffect, useState} from 'react';
import {movieService} from '@/services/movieService';
import {cn} from '@/lib/utils';
import EmojiIcon from '@/components/ui/EmojiIcon';

// Answers of the server for this visit, shared by every card and the preview of a film.
const replacements = new Map();

function findReplacement(imdbId) {
    if (!replacements.has(imdbId)) {
        replacements.set(imdbId, movieService.getPoster(imdbId).catch(() => {
            replacements.delete(imdbId); // offline or busy: the next card may ask again
            return null;
        }));
    }
    return replacements.get(imdbId);
}

/** Old catalogue links are http, which the page may not load; the same pictures are there over https. */
const secure = (src) => (src && src !== 'N/A' ? src.replace(/^http:/, 'https:') : '');

/**
 * A film poster that never shows the browser's broken-image box. No poster, "N/A" or a link that does not load: with
 * an `imdbId` it asks the server for a working one, and shows the popcorn placeholder until then or if there is none.
 * `className` sizes both the image and the placeholder.
 *
 * @param title    shown under the popcorn on card-sized posters; leave it out on small thumbnails
 * @param imgClass classes for the image only (hover zoom)
 */
export default function Poster({src, imdbId, alt = '', title, className, imgClass, draggable}) {
    // Links that failed, not a flag: the next film shown in the same place gets its own try.
    const [failed, setFailed] = useState([]);
    const [found, setFound] = useState(null);
    const own = secure(src);
    const needsOther = !own || failed.includes(own);

    useEffect(() => {
        if (!needsOther || !imdbId) return undefined;
        let current = true;
        findReplacement(imdbId).then((url) => {
            if (current) setFound({imdbId, url});
        });
        return () => {
            current = false;
        };
    }, [needsOther, imdbId]);

    const other = found?.imdbId === imdbId ? found?.url : null;
    const shown = needsOther ? other : own;
    if (shown && !failed.includes(shown)) {
        return <img key={shown} src={shown} alt={alt} loading="lazy" draggable={draggable}
                    onError={() => setFailed((links) => [...links, shown])}
                    className={cn('object-cover', className, imgClass)}/>;
    }
    return (
        <div data-testid="poster-placeholder"
             className={cn('flex flex-col items-center justify-center gap-2 bg-secondary text-center', title && 'p-4', className)}>
            <EmojiIcon emoji="🍿" className={title ? 'mt-0 text-5xl' : 'mt-0 text-xl'}/>
            {title && <span className="line-clamp-3 text-sm [overflow-wrap:anywhere] font-medium text-muted-foreground">{title}</span>}
        </div>
    );
}
