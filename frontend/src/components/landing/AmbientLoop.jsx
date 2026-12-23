import React, {useEffect, useState} from "react";
import {cn} from "@/lib/utils";
import RooftopScene from "./RooftopScene";

/**
 * The landing page's ambient loop slot. Today: the rooftop scene, drawn by us and animated in CSS.
 * Phase 9 drops a short muted video into AMBIENT_VIDEO (original or licensed footage, never film clips,
 * about 1-2 MB, served from our own origin); the scene stays as its poster and fallback.
 */
export const AMBIENT_VIDEO = null; // shortcut: no footage yet; set in Phase 9 (Marketer) to e.g. "/media/ambient.mp4".

export function shouldPlayVideo(src, win = typeof window === "undefined" ? undefined : window) {
    if (!src || !win) return false;
    if (win.matchMedia?.("(prefers-reduced-motion: reduce)").matches) return false;
    return !win.navigator?.connection?.saveData;
}

export default function AmbientLoop({videoSrc = AMBIENT_VIDEO, className}) {
    const [play, setPlay] = useState(false);
    useEffect(() => setPlay(shouldPlayVideo(videoSrc)), [videoSrc]);
    return (
        <div aria-hidden="true" data-testid="ambient-loop"
             className={cn("pointer-events-none absolute inset-0 overflow-hidden bg-night", className)}>
            <RooftopScene/>
            {play && (
                <video className="absolute inset-0 h-full w-full object-cover" src={videoSrc}
                       autoPlay muted loop playsInline preload="none"/>
            )}
        </div>
    );
}
