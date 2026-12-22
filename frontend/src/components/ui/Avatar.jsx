import React from 'react';
import {cn} from '@/lib/utils';

// R-20: an avatar is always a circle. A fixed square box that never shrinks in a flex row, and the photo covers it,
// so wide or tall pictures and long names next to it cannot squeeze it into an oval.
// `className` sets the size (h-* w-*) and the background for the fallback.
export default function Avatar({src, fallback, className, ...rest}) {
    return (
        <span data-avatar=""
              className={cn('relative inline-flex aspect-square shrink-0 items-center justify-center overflow-hidden rounded-full', className)}
              {...rest}>
            {src ? <img src={src} alt="" className="absolute inset-0 h-full w-full rounded-full object-cover"/> : fallback}
        </span>
    );
}
