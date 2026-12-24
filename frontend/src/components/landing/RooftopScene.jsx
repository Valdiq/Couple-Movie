import React from "react";
import {cn} from "@/lib/utils";

// The rooftop cinema: two ticket halves meet on the wire while the couple watches. On the welcome page and on a match
// in live swipe. Everything that matters stands on the right (x 545-1200), so phones and tablets show only that part.
// Motion: the `scene-*` classes in index.css.

const range = (n) => Array.from({length: n}, (_, i) => i);
// Scattered, but the same on every visit.
const scatter = (n) => Math.abs(Math.sin(n) * 43758.5) % 1;
const STARS = range(40).map((i) => ({cx: Math.round(scatter(i * 12.9 + 1) * 1200), cy: Math.round(scatter(i * 78.2 + 2) * 330) + 16, r: 1.6 + (i % 3), opacity: 0.4 + (i % 4) * 0.15}));
const BULBS = range(11).map((i) => {
    const x = 450 + i * 72;
    const u = (x - 420) / 780;
    return {x, y: 40 * (1 - u) ** 2 + 380 * u * (1 - u) + 40 * u * u};
});
// Lamps where the halves join, lit from both ends towards the play button in the middle, which covers the four inner ones.
const SEAM = range(10).map((i) => ({y: 174 + i * 29.5, order: Math.min(i, 9 - i)})).filter(({y}) => Math.abs(y - 306) > 62);

/** A person from behind the screen's light: hair up in a bun, or short. */
export function Person({x, y, scale = 1, tilt, fill, bun}) {
    return (
        <g transform={`translate(${x} ${y}) rotate(${tilt}) scale(${scale})`} fill={fill}>
            <circle r="38"/>
            {bun ? <circle cy="-42" r="17"/> : <path d="M-39-6Q-34-46 4-44 40-42 39-8 18-26-10-24-30-22-39-6Z"/>}
            <path d="M-66 124Q-60 38 0 34 60 38 66 124Z"/>
        </g>
    );
}

export default function RooftopScene({className}) {
    return (
        <svg aria-hidden="true" viewBox="0 0 1200 700" preserveAspectRatio="xMaxYMid slice"
             className={cn("absolute right-0 top-0 h-full w-[184vw] max-w-none md:w-[145vw] lg:w-full", className)}>
            <defs>
                <linearGradient id="rooftop-sky" x2="0" y2="1">
                    <stop stopColor="#0c1433"/><stop offset=".45" stopColor="#231f56"/>
                    <stop offset=".75" stopColor="#6a1a45"/><stop offset="1" stopColor="#b8324f"/>
                </linearGradient>
            </defs>
            <rect width="1200" height="700" fill="url(#rooftop-sky)"/>
            {STARS.map((s, i) => <circle key={i} {...s} fill="#fff3ea"/>)}
            <path d="M0 700V560H70V500H150V590H250V530H330V580H430V540H480V520H560V470H640V520H700V430H770V560H1000V480H1080V540H1200V700Z" fill="#1c1746"/>
            <path d="M606 76V600M1164 60V600" stroke="#0b1130" strokeWidth="14"/>
            <path d="M420 40Q810 230 1200 40" fill="none" stroke="#0b1130" strokeWidth="5"/>
            <g className="scene-left">
                <path d="M700 116V168M850 118V168" stroke="#ffd18a" strokeWidth="3"/>
                <path d="M648 160H885V452H648V346A38 38 0 0 0 648 270Z" fill="#a9e2ff"/>
                <path d="M668 262V180H871V432H668V354" fill="none" stroke="#04283a" strokeWidth="3"/>
                <Person x={772} y={290} tilt={7} fill="#0f1636"/>
                <path d="M652 416H885V452H648V414Z" fill="#a9e2ff"/>
            </g>
            <g className="scene-right">
                <path d="M920 118V168M1070 100V168" stroke="#ffd18a" strokeWidth="3"/>
                <path d="M885 160H1122V270A38 38 0 0 0 1122 346V452H885Z" fill="#ff8fa6"/>
                <path d="M1102 262V180H899V432H1102V354" fill="none" stroke="#3a0412" strokeWidth="3"/>
                <Person x={998} y={290} tilt={-7} fill="#5c0a2a" bun/>
                <path d="M885 416H1118V452H885Z" fill="#ff8fa6"/>
            </g>
            {SEAM.map(({y, order}) => (
                <g key={y} className="scene-seam" style={{"--i": order}}>
                    <circle cx="885" cy={y} r="13" fill="#ffd18a" opacity=".35"/><circle cx="885" cy={y} r="6.5" fill="#fff0cf"/>
                </g>
            ))}
            <g className="scene-halo" fill="#ffd18a">
                <circle cx="885" cy="306" r="75" opacity=".22"/><circle cx="885" cy="306" r="66" opacity=".4"/>
            </g>
            <g className="scene-play">
                <circle cx="885" cy="306" r="57" fill="#ffd18a"/><circle cx="885" cy="306" r="49" fill="#fff3ea"/>
                <path d="M871 282V330L910 306Z" fill="#0f1636" stroke="#0f1636" strokeWidth="12" strokeLinejoin="round"/>
            </g>
            {BULBS.map((b, i) => (
                <g key={b.x} className="scene-bulb" style={{"--i": i}} fill="#ffd18a">
                    <circle cx={b.x} cy={b.y + 17} r="20" opacity=".25"/><circle cx={b.x} cy={b.y + 16} r="11"/>
                </g>
            ))}
            <path d="M0 640H440V612H1200V700H0Z" fill="#0b1130"/>
            <Person x={818} y={548} scale={0.82} tilt={7} fill="#5b83b6"/>
            <Person x={922} y={548} scale={0.82} tilt={-7} fill="#c0637f" bun/>
            <path d="M716 612Q870 588 1034 612V656H716Z" fill="#ff8fa6"/>
            <g fill="#a9e2ff">{range(7).map((i) => <path key={i} d={`M${722 + i * 46} 656v-46h22v46z`}/>)}</g>
        </svg>
    );
}
