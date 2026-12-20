import React, {useEffect, useState} from "react";
import {cn} from "@/lib/utils";

/**
 * The landing page's ambient loop slot (design C, IMP-12 P5.4). Today: an original SVG scene, two people on a
 * sofa in the glow of a screen, animated in CSS (opacity and fill only) and still under reduced motion.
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
             className={cn("pointer-events-none absolute inset-0 overflow-hidden bg-[#0c0717]", className)}>
            <AmbientScene/>
            {play && (
                <video className="absolute inset-0 h-full w-full object-cover" src={videoSrc}
                       autoPlay muted loop playsInline preload="none"/>
            )}
            {/* Dark vignette at the edges only: the screen and the two silhouettes stay clearly visible. */}
            <div className="absolute inset-0 bg-[radial-gradient(ellipse_75%_70%_at_50%_40%,transparent_55%,rgba(7,4,14,0.85)_100%)]"/>
        </div>
    );
}

function AmbientScene() {
    return (
        <svg className="absolute inset-0 h-full w-full" viewBox="0 0 1200 560" preserveAspectRatio="xMidYMid slice">
            <defs>
                <radialGradient id="ambient-glow" cx="50%" cy="38%" r="60%">
                    <stop offset="0" stopColor="#a78bfa" stopOpacity=".9"/>
                    <stop offset=".45" stopColor="#7c3aed" stopOpacity=".38"/>
                    <stop offset="1" stopColor="#0c0717" stopOpacity="0"/>
                </radialGradient>
                <filter id="ambient-bloom" x="-50%" y="-50%" width="200%" height="200%">
                    <feGaussianBlur stdDeviation="40"/>
                </filter>
                <linearGradient id="ambient-room" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0" stopColor="#1a0d33"/>
                    <stop offset="1" stopColor="#07040e"/>
                </linearGradient>
            </defs>
            <rect width="1200" height="560" fill="url(#ambient-room)"/>
            {/* The screen: a soft bloom behind a crisp panel, both shifting violet, pink and blue. */}
            <rect className="ambient-screen" x="380" y="40" width="440" height="250" rx="16" fill="#7c3aed" opacity=".9" filter="url(#ambient-bloom)"/>
            <rect className="ambient-screen" x="420" y="70" width="360" height="200" rx="8" fill="#7c3aed" opacity=".95"/>
            <ellipse className="ambient-glow" cx="600" cy="230" rx="620" ry="330" fill="url(#ambient-glow)"/>
            <rect x="0" y="470" width="1200" height="90" fill="#06030c"/>
            <path d="M300 470 Q300 380 360 372 L840 372 Q900 380 900 470 Z" fill="#0a0614"/>
            <rect x="270" y="420" width="660" height="70" rx="24" fill="#0d0819"/>
            <circle cx="530" cy="318" r="38" fill="#05030a"/>
            <path d="M470 420 Q478 352 530 350 Q584 352 592 420 Z" fill="#05030a"/>
            <circle cx="660" cy="312" r="36" fill="#05030a"/>
            <path d="M604 420 Q612 346 660 344 Q712 346 720 420 Z" fill="#05030a"/>
            {/* Rim light from the screen on both heads. */}
            <path className="ambient-glow" d="M494 302 Q522 274 560 292" stroke="#e9d5ff" strokeWidth="4" strokeLinecap="round" fill="none" opacity=".85"/>
            <path className="ambient-glow" d="M626 294 Q660 266 698 288" stroke="#f9a8d4" strokeWidth="4" strokeLinecap="round" fill="none" opacity=".9"/>
        </svg>
    );
}
