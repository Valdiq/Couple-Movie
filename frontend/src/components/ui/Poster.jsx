import React, {useState} from 'react';
import {cn} from '@/lib/utils';
import EmojiIcon from '@/components/ui/EmojiIcon';

/**
 * A film poster that never shows the browser's broken-image box: no poster, "N/A" or a link that no longer loads all
 * give the popcorn placeholder. `className` sizes both the image and the placeholder.
 *
 * @param title    shown under the popcorn on card-sized posters; leave it out on small thumbnails
 * @param imgClass classes for the image only (hover zoom)
 */
export default function Poster({src, alt = '', title, className, imgClass, draggable}) {
    // The link that failed, not a flag: the next film shown in the same place gets its own try.
    const [failed, setFailed] = useState(null);
    if (src && src !== 'N/A' && src !== failed) {
        return <img src={src} alt={alt} loading="lazy" draggable={draggable} onError={() => setFailed(src)}
                    className={cn('object-cover', className, imgClass)}/>;
    }
    return (
        <div data-testid="poster-placeholder"
             className={cn('flex flex-col items-center justify-center gap-2 bg-secondary text-center', title && 'p-4', className)}>
            <EmojiIcon emoji="🍿" className={title ? 'mt-0 text-5xl' : 'mt-0 text-xl'}/>
            {title && <span className="line-clamp-3 text-sm font-medium text-muted-foreground">{title}</span>}
        </div>
    );
}
