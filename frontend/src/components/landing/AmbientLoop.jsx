import React, {useEffect, useState} from "react";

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

export default function AmbientLoop({videoSrc = AMBIENT_VIDEO}) {
    const [play, setPlay] = useState(false);
    useEffect(() => setPlay(shouldPlayVideo(videoSrc)), [videoSrc]);
    return (
        <div aria-hidden="true" data-testid="ambient-loop"
             className="pointer-events-none absolute inset-0 overflow-hidden [mask-image:linear-gradient(to_bottom,black_75%,transparent)]">
            <AmbientScene/>
            {play && (
                <video className="absolute inset-0 h-full w-full object-cover" src={videoSrc}
                       autoPlay muted loop playsInline preload="none"/>
            )}
            <div className="absolute inset-0 bg-gradient-to-b from-background/40 via-background/65 to-background"/>
            {/* A soft dark pool behind the headline, so the copy never sits on the bright glow or the silhouettes. */}
            <div className="absolute inset-0 bg-[radial-gradient(ellipse_55%_45%_at_50%_50%,hsl(var(--background)/0.75),transparent_75%)]"/>
        </div>
    );
}

function AmbientScene() {
    return (
        <svg className="absolute inset-0 h-full w-full" viewBox="0 0 1200 560" preserveAspectRatio="xMidYMax slice">
            <defs>
                <radialGradient id="ambient-glow" cx="50%" cy="38%" r="60%">
                    <stop offset="0" stopColor="#a78bfa" stopOpacity=".9"/>
                    <stop offset=".45" stopColor="#7c3aed" stopOpacity=".35"/>
                    <stop offset="1" stopColor="#0c0717" stopOpacity="0"/>
                </radialGradient>
                <filter id="ambient-soft" x="-30%" y="-30%" width="160%" height="160%">
                    <feGaussianBlur stdDeviation="22"/>
                </filter>
                <linearGradient id="ambient-room" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0" stopColor="#140a26"/>
                    <stop offset="1" stopColor="#07040e"/>
                </linearGradient>
            </defs>
            <rect width="1200" height="560" fill="url(#ambient-room)"/>
            <rect className="ambient-screen" x="420" y="70" width="360" height="200" rx="8" fill="#7c3aed" opacity=".75" filter="url(#ambient-soft)"/>
            <ellipse className="ambient-glow" cx="600" cy="230" rx="620" ry="330" fill="url(#ambient-glow)"/>
            <rect x="0" y="470" width="1200" height="90" fill="#06030c"/>
            <path d="M300 470 Q300 380 360 372 L840 372 Q900 380 900 470 Z" fill="#0a0614"/>
            <rect x="270" y="420" width="660" height="70" rx="24" fill="#0d0819"/>
            <circle cx="530" cy="318" r="38" fill="#05030a"/>
            <path d="M470 420 Q478 352 530 350 Q584 352 592 420 Z" fill="#05030a"/>
            <circle cx="660" cy="312" r="36" fill="#05030a"/>
            <path d="M604 420 Q612 346 660 344 Q712 346 720 420 Z" fill="#05030a"/>
            <path className="ambient-glow" d="M492 300 Q520 276 556 292" stroke="#c4b5fd" strokeWidth="3" fill="none" opacity=".7"/>
            <path className="ambient-glow" d="M630 292 Q660 270 694 288" stroke="#f0abfc" strokeWidth="3" fill="none" opacity=".7"/>
        </svg>
    );
}
