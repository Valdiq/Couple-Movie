import React, {useState} from "react";
import {cn} from "@/lib/utils";

/**
 * The film's own image, blurred and darkened, behind a film or match screen (design C, IMP-12 P5.4).
 * Uses a TMDB backdrop when the film data has one, else the poster; with neither (or a broken image) the
 * velvet fallback gradient stays. Decorative only: hidden from assistive tech, never takes clicks.
 */
export function backdropUrl(film) {
    const candidates = [film?.backdrop, film?.backdrop_url, film?.backdropUrl, film?.poster];
    return candidates.find((u) => typeof u === "string" && /^https:\/\//.test(u)) || null;
}

export default function FilmBackdrop({film, src, className, vivid = false}) {
    const url = src === undefined ? backdropUrl(film) : src;
    // Keyed by URL, so a new film starts faded out and a past error does not stick.
    return (
        <div aria-hidden="true" data-testid="film-backdrop"
             className={cn("pointer-events-none absolute inset-0 overflow-hidden", className)}>
            <div className="absolute inset-0 bg-[radial-gradient(ellipse_at_75%_0%,hsl(var(--primary)/0.35),transparent_60%),radial-gradient(ellipse_at_0%_100%,hsl(var(--accent)/0.22),transparent_55%)]"/>
            {url && <BackdropImage key={url} url={url} vivid={vivid}/>}
            {/* Darkening shade, so text above it stays at AA even over a bright image. `vivid` (film details, Round 4
                example A, copy at the bottom): the image stays clearly visible at the top and darkens towards the copy. */}
            <div className={vivid
                ? "absolute inset-0 bg-[linear-gradient(to_bottom,hsl(var(--background)/0.1)_0%,hsl(var(--background)/0.5)_45%,hsl(var(--background)/0.88)_78%,hsl(var(--background))_100%)]"
                : "absolute inset-0 bg-gradient-to-b from-background/65 via-background/80 to-background"}/>
        </div>
    );
}

function BackdropImage({url, vivid}) {
    const [state, setState] = useState("loading");
    if (state === "error") return null;
    return (
        <img src={url} alt="" decoding="async" data-state={state}
             onLoad={() => setState("loaded")} onError={() => setState("error")}
             className={cn("absolute -inset-10 h-[calc(100%+5rem)] w-[calc(100%+5rem)] max-w-none scale-110 object-cover opacity-0 saturate-150 transition-opacity duration-700 ease-out",
                 vivid ? "blur-xl data-[state=loaded]:opacity-100" : "blur-2xl brightness-75 data-[state=loaded]:opacity-80")}/>
    );
}
