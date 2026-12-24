import React from 'react';
import {Person} from '@/components/landing/RooftopScene';
import Poster from '@/components/ui/Poster';

// F-08: every Wrapped story has its own colour, picture and entrance. The pictures use the ticket world of the app and
// draw the story's own numbers where they can (the length of the night on the clock, one lamp per film night, the
// overlap of two tastes). Colours are written out, because the same SVG is painted into the shared image, where the
// page's CSS does not reach. Motion: the `st-*` classes in index.css; it plays once.

const N = '#0b1130', ICE = '#a9e2ff', PINK = '#ff8fa6', LAMP = '#ffd18a', CREAM = '#fff3ea', INK = '#0f1636', CHERRY = '#560f2f';

const LIGHT = {ink: '#0f1636', soft: '#2a2348'}; // text on a bright story
const DARK = {ink: '#fff3ea', soft: '#e6d6e4'};
export const THEMES = {
    INTRO: {...DARK, bg: '#1b2566', accent: LAMP},
    TOP_GENRES: {...LIGHT, bg: '#ffcb7d', accent: '#ff9f6b'},
    MOODS: {...DARK, bg: '#0d4a57', accent: '#1f7685'},
    DECADES: {...DARK, bg: '#93381b', accent: '#c25a2f'},
    BEST_MATCH: {...LIGHT, bg: ICE, accent: PINK},
    DISAGREEMENT: {...DARK, bg: '#155040', accent: LAMP},
    COMPATIBILITY: {...LIGHT, bg: '#ff9fb2', accent: ICE},
    VOTES: {...DARK, bg: '#1d4a9e', accent: LAMP},
    NIGHTS: {...DARK, bg: '#171c4c', accent: LAMP},
    LONGEST_NIGHT: {...DARK, bg: '#0a3358', accent: LAMP},
    CRITIC: {...LIGHT, bg: '#ff9264', accent: CREAM},
    FAVORITE_FILM: {...LIGHT, bg: ICE, accent: PINK},
    PEOPLE: {...LIGHT, bg: '#ff9fb2', accent: ICE},
    BUSIEST_MONTH: {...DARK, bg: '#155040', accent: LAMP},
    OWN_RATING: {...LIGHT, bg: '#ff9264', accent: CREAM},
    LABELS: {...DARK, bg: '#5e1233', accent: LAMP},
    SUMMARY: {...DARK, bg: '#2a1f63', accent: LAMP},
    LOCKED: {...DARK, bg: '#1a2358', accent: LAMP},
};
export const themeOf = (type) => THEMES[type] || THEMES.INTRO;

const range = (n) => Array.from({length: n}, (_, i) => i);
const scatter = (n) => Math.abs(Math.sin(n) * 43758.5) % 1; // scattered, but the same on every visit
const d = (s) => ({'--d': `${s}s`});

const Stars = ({n = 34, h = 260}) => range(n).map((i) => (
    <circle key={i} cx={Math.round(scatter(i * 12.9 + 1) * 560) - 85} cy={Math.round(scatter(i * 78.2 + 2) * h)}
            r={1 + (i % 3) * 0.6} fill={CREAM} opacity={0.35 + (i % 4) * 0.15}/>
));

const Lamp = ({x, y, r = 7, delay = 0}) => (
    <g className="st st-pop" style={d(delay)} fill={LAMP}><circle cx={x} cy={y} r={r * 2} opacity=".25"/><circle cx={x} cy={y} r={r}/></g>
);

const wireY = (x, sag = 46, top = 18) => top + sag * (1 - ((x - 195) / 195) ** 2);
/** A wire with lamps; `on` of them are lit. */
const Wire = ({lamps = 9, on = lamps, sag = 46, top = 18, r}) => (
    <>
        <path d={`M-105 ${wireY(-105, sag, top)}Q195 ${wireY(195, sag, top) + sag * 2.37} 495 ${wireY(495, sag, top)}`} fill="none" stroke={N} strokeWidth="3"/>
        {range(lamps).map((i) => {
            const x = lamps === 1 ? 195 : 14 + (i * 362) / (lamps - 1);
            const y = wireY(x, sag, top) + 10;
            return i < on ? <Lamp key={i} x={x} y={y} r={r} delay={0.1 + i * 0.05}/> : <circle key={i} cx={x} cy={y} r={r || 7} fill={N}/>;
        })}
    </>
);

const Skyline = ({fill = '#101848', y = 420, lit = '#ffd18a'}) => (
    <g>
        <path d={`M-105 ${y}v-70h40v-34h44v52h30v-78h52v40h38v-22h44v58h36v-92h48v60h42v-34h50v58h38v-48h46v36h52v74z`} fill={fill}/>
        {range(16).map((i) => <rect key={i} className="st st-pop" style={d(0.2 + scatter(i + 3) * 0.7)} x={-92 + i * 33} y={y - 24 - scatter(i) * 22} width="7" height="9" fill={lit} opacity=".8"/>)}
    </g>
);

/** An empty ticket with a play sign; the film's poster covers it on screen (not on the shared image). */
const Ticket = ({x, y, w = 96, h = 144, fill = ICE, sign = INK}) => (
    <g>
        <path d={`M${x} ${y}h${w}v${h * 0.62}a9 9 0 0 0 0 18v${h * 0.38 - 18}h${-w}v${-(h * 0.38 - 18)}a9 9 0 0 0 0-18z`} fill={fill}/>
        <path d={`M${x + w / 2 - 11} ${y + h * 0.32 - 15}v30l25-15z`} fill={sign} stroke={sign} strokeWidth="5" strokeLinejoin="round"/>
    </g>
);

/** The film's poster over the ticket at the same place: x, y, w, h in the units of the 390 x 420 picture. */
function FilmAt({film, x, y, w = 96, h = 144, className, style, delay = 0, clip}) {
    if (!film) return null;
    return (
        <div className={`absolute ${className || ''}`} aria-hidden="true"
             style={{left: `${x / 3.9}%`, top: `${y / 4.2}%`, width: `${w / 3.9}%`, height: `${h / 4.2}%`, clipPath: clip, ...d(delay), ...style}}>
            <Poster src={film.poster} imdbId={film.imdbId} title={film.title} className="h-full w-full rounded-md"/>
        </div>
    );
}

const Kernel = ({x, y, s = 1, delay}) => (
    <g transform={`translate(${x} ${y}) scale(${s})`}><g className="st st-up" style={d(delay)}>
        <circle cx="-9" cy="2" r="11" fill="#fff8e6"/><circle cx="9" cy="3" r="12" fill="#fffdf5"/><circle cy="-9" r="12" fill="#fff8e6"/>
        <circle cx="1" cy="4" r="6" fill="#f3a63a"/>
    </g></g>
);

const STAR = 'M0-15 4.4-5 15-4 7 3.4 9.4 14 0 8.4-9.4 14-7 3.4-15-4-4.4-5z';
const CROWD = ['#5b83b6', '#c0637f', '#e0a24e', '#4f9a8b', '#9a78c4'];

/** How many to draw for a group: its members, but always more than two and never more than fit. */
const crowdOf = (report) => Math.max(3, Math.min(5, report?.members?.length || 3));

/** Who watches: one person in an armchair, a couple on a sofa, or a group side by side on a long one. */
function Audience({kind, people}) {
    if (kind === 'ME') {
        return <><path d="M128 402v-52q0-22 24-22h86q24 0 24 22v52z" fill="#d8627c"/><Person x={195} y={322} scale={0.66} tilt={0} fill={CROWD[0]}/><path d="M112 402v-36q0-12 14-12t14 12v14h110v-14q0-12 14-12t14 12v36z" fill={PINK}/></>;
    }
    if (kind === 'GROUP') {
        const step = 280 / people;
        return (
            <>
                {range(people).map((i) => <Person key={i} x={195 + (i - (people - 1) / 2) * step} y={i % 2 ? 322 : 330} scale={0.54} tilt={(i % 2 ? -1 : 1) * 4} fill={CROWD[i]} bun={i % 2 === 1}/>)}
                <path d="M28 378q167-14 334 0v24H28z" fill={PINK}/>
            </>
        );
    }
    return <><Person x={168} y={326} scale={0.62} tilt={7} fill="#5b83b6"/><Person x={226} y={326} scale={0.62} tilt={-7} fill="#c0637f" bun/><path d="M104 378q91-14 182 0v24H104z" fill={PINK}/></>;
}

/** A vote paddle with a rating on it. */
const Paddle = ({x, y, r, fill, ink, value, stick = 400}) => (
    <>
        <path d={`M${x} ${y + r}v${stick}`} stroke={INK} strokeWidth={r * 0.2}/>
        <circle cx={x} cy={y} r={r} fill={fill}/><circle cx={x} cy={y} r={r * 0.85} fill="none" stroke={ink} strokeWidth="3" strokeDasharray="7 7"/>
        <text x={x} y={y + r * 0.14} textAnchor="middle" fontSize={r * 0.7} fontWeight="700" fontFamily="'Podkova Variable', Georgia, serif" fill={ink}>{value}</text>
        <path transform={`translate(${x} ${y + r * 0.46}) scale(${r / 88})`} d={STAR} fill={ink}/>
    </>
);

/** Five stars, filled as far as the rating goes (halves too). */
const RatingRow = ({rating, y, step, size, on, off}) => range(5).map((i) => {
    const lit = Math.max(0, Math.min(1, (rating || 0) - i));
    return (
        <g key={i} className="st st-pop" style={d(0.4 + i * 0.07)}><g transform={`translate(${195 + (i - 2) * step} ${y}) scale(${size})`}>
            <path d={STAR} fill={off}/>
            <clipPath id={`wrapped-star-${i}`}><rect x="-15" y="-16" width={30 * lit} height="32"/></clipPath>
            <g clipPath={`url(#wrapped-star-${i})`}><path d={STAR} fill={on}/></g>
        </g></g>
    );
});

/** Months as a line under the circles of the taste match. */
const Trend = ({months}) => months?.length > 1 && (
    <polyline className="st st-draw" style={d(0.8)} pathLength="1" fill="none" stroke={INK} strokeWidth="6" strokeLinecap="round" strokeLinejoin="round"
              points={months.map((m, i) => `${40 + (i * 310) / (months.length - 1)},${396 - m.score * 0.72}`).join(' ')}/>
);

/** One circle per person around the middle; what they all share is lit, and it grows with the taste match. */
function groupTaste(data, people) {
    const r = 86;
    const out = 22 + (1 - (data.last ?? 50) / 100) * 48;
    const at = range(people).map((i) => {
        const a = (i / people) * 2 * Math.PI - Math.PI / 2;
        return [195 + Math.cos(a) * out, 158 + Math.sin(a) * out];
    });
    const fills = ['#1b2566', '#c22a47', '#1f7685', '#c25a2f', '#5b3a8c'];
    const shared = at.reduce((inner, [x, y], i) => <g clipPath={`url(#wrapped-taste-${i})`}>{inner}</g>, <rect width="390" height="420" fill={LAMP}/>);
    return {
        svg: <>
            {at.map(([x, y], i) => <clipPath key={i} id={`wrapped-taste-${i}`}><circle cx={x} cy={y} r={r}/></clipPath>)}
            {at.map(([x, y], i) => <g key={i} className="st st-pop" style={d(0.1 + i * 0.08)}><circle cx={x} cy={y} r={r} fill={fills[i]} opacity=".88"/></g>)}
            <g className="st st-fade" style={d(0.6)}>{shared}</g>
            <path className="st st-pop" style={d(0.8)} d="M187 144v28l24-14z" fill={INK} stroke={INK} strokeWidth="6" strokeLinejoin="round"/>
            <Trend months={data.months}/>
        </>,
    };
}

const SCENES = {
    INTRO: ({data, kind, people}) => ({
        svg: <>
            <Stars/>
            <circle className="st st-up" style={d(0.1)} cx="195" cy="182" r="50" fill={LAMP}/><circle cx="182" cy="168" r="8" fill="#f2bd6d"/><circle cx="210" cy="194" r="12" fill="#f2bd6d"/>
            <Skyline fill="#121a4d" y={408}/>
            <Wire/>
            {data.first && <g className="st st-swing" style={d(0.3)}><path d="M62 52v26M106 58v20" stroke={LAMP} strokeWidth="2.5"/><Ticket x={36} y={76}/></g>}
            {data.last && <g className="st st-swing" style={d(0.45)}><path d="M284 58v20M328 52v26" stroke={LAMP} strokeWidth="2.5"/><Ticket x={258} y={76} fill={PINK}/></g>}
            <path d="M-105 392h600v90h-600z" fill={N}/>
            <Audience kind={kind} people={people}/>
        </>,
        films: <><FilmAt film={data.first} x={36} y={76} className="st st-swing" delay={0.3}/><FilmAt film={data.last} x={258} y={76} className="st st-swing" delay={0.45}/></>,
    }),
    TOP_GENRES: () => ({
        svg: <>
            {[[60, 70, 1], [120, 30, 0.8], [196, 62, 1.25], [282, 34, 0.9], [338, 92, 1.1], [44, 170, 0.8], [350, 190, 0.8], [250, 118, 0.9], [134, 122, 1]]
                .map(([x, y, s], i) => <Kernel key={i} x={x} y={y} s={s} delay={0.3 + i * 0.07}/>)}
            {[[132, 206], [164, 192], [198, 184], [232, 194], [260, 208], [148, 222], [182, 210], [216, 212], [246, 224]]
                .map(([x, y], i) => <Kernel key={i} x={x} y={y} s={1.35} delay={0.1}/>)}
            <path d="M106 222h178l-24 200H130z" fill="#fff8e6"/>
            <path d="M106 222h36l12 200h-24zM177 222h36l-5 200h-26zM248 222h36l-24 200h-24z" fill="#d8344f"/>
            <path d="M98 214h194v18H98z" fill={INK}/>
            <circle cx="195" cy="318" r="40" fill={INK}/><path d="M184 299v38l32-19z" fill={LAMP} stroke={LAMP} strokeWidth="6" strokeLinejoin="round"/>
        </>,
    }),
    MOODS: () => ({
        svg: <>
            <g opacity=".45"><path className="st st-fade" style={d(0.35)} d="M160 300 206 70 330 176z" fill={LAMP}/></g>
            <g className="st st-pop" style={d(0.6)}>
                <circle cx="272" cy="118" r="82" fill={LAMP}/>
                <circle cx="244" cy="98" r="10" fill={INK}/><circle cx="300" cy="98" r="10" fill={INK}/>
                <path d="M228 128q44 54 88 0" fill="none" stroke={INK} strokeWidth="10" strokeLinecap="round"/>
            </g>
            <g className="st st-pop" style={d(0.85)} fill="none" stroke={CREAM} strokeWidth="7" strokeLinecap="round">
                <circle cx="66" cy="92" r="36" fill={ICE} stroke="none"/><path d="M52 86v4M80 86v4M50 112q16-16 32 0" stroke={INK}/>
            </g>
            <g className="st st-pop" style={d(1)}><circle cx="334" cy="268" r="40" fill={PINK}/><circle cx="320" cy="260" r="6" fill={INK}/><circle cx="348" cy="260" r="6" fill={INK}/><circle cx="334" cy="284" r="9" fill={INK}/></g>
            <g className="st st-left"><rect x="22" y="300" width="120" height="78" rx="8" fill={INK}/><path d="M142 312l34-18v62l-34-18z" transform="rotate(-38 142 334)" fill={ICE}/>
                <circle cx="52" cy="290" r="28" fill={PINK}/><circle cx="52" cy="290" r="8" fill={INK}/><circle cx="110" cy="284" r="34" fill={CREAM}/><circle cx="110" cy="284" r="9" fill={INK}/>
                <path d="M54 378 30 440M110 378l24 62" stroke={INK} strokeWidth="9"/></g>
        </>,
    }),
    DECADES: () => ({
        svg: <>
            <path className="st st-draw" pathLength="1" d="M195 366C330 366 380 352 520 372" fill="none" stroke={INK} strokeWidth="66"/>
            {range(9).map((i) => <g key={i} className="st st-fade" style={d(0.5 + i * 0.05)} fill={CREAM}><rect x={214 + i * 24} y={338 + i * 0.6} width="11" height="8" rx="2"/><rect x={214 + i * 24} y={386 + i * 0.6} width="11" height="8" rx="2"/></g>)}
            <g className="st st-spin">
                <circle cx="185" cy="204" r="176" fill={LAMP}/><circle cx="185" cy="204" r="160" fill={INK}/>
                {range(5).map((i) => {
                    const a = (i * 72 - 90) * Math.PI / 180;
                    return <circle key={i} cx={185 + Math.cos(a) * 98} cy={204 + Math.sin(a) * 98} r="42" fill={i % 2 ? PINK : ICE}/>;
                })}
                <circle cx="185" cy="204" r="30" fill={CREAM}/><circle cx="185" cy="204" r="10" fill={INK}/>
            </g>
        </>,
    }),
    BEST_MATCH: ({data, kind, people}) => ({
        svg: <>
            {kind === 'GROUP' ? range(people).map((i) => {
                // One ticket per person, fanned out behind the film they agreed on.
                const angle = (i - (people - 1) / 2) * (104 / people);
                return (
                    <g key={i} transform={`rotate(${angle} 195 430)`}><g className="st st-up" style={d(0.1 + i * 0.07)}>
                        <path d="M133 44h124v150a16 16 0 0 0 0 32v150H133V226a16 16 0 0 0 0-32z" fill={['#1b2566', '#d8344f', '#1f7685', '#c25a2f', '#5b3a8c'][i]}/>
                        <path d="M146 60h98" stroke={CREAM} strokeWidth="3" strokeDasharray="8 8"/>
                    </g></g>
                );
            }) : <><g className="st st-left" style={d(0.15)}><path d="M20 78h175v276H20V246a28 28 0 0 0 0-56z" fill="#1b2566"/><path d="M38 96h157M38 336h157" stroke={ICE} strokeWidth="3" strokeDasharray="8 8"/></g>
            <g className="st st-right" style={d(0.15)}><path d="M195 78h175v112a28 28 0 0 0 0 56v108H195z" fill="#d8344f"/><path d="M195 96h157M195 336h157" stroke={CREAM} strokeWidth="3" strokeDasharray="8 8"/></g></>}
            <Ticket x={117} y={96} w={156} h={240} fill={CREAM}/>
            {[[24, 40], [92, 22], [298, 26], [362, 48], [40, 392], [348, 388], [195, 34]].map(([x, y], i) => (
                <path key={i} className="st st-pop" style={d(0.8 + i * 0.06)} transform={`translate(${x} ${y})`} d="M0-15 4-4 15 0 4 4 0 15-4 4-15 0-4-4z" fill={i % 2 ? INK : '#d8344f'}/>
            ))}
        </>,
        films: <FilmAt film={data.film} x={117} y={96} w={156} h={240} className="st st-pop" delay={0.6}/>,
    }),
    DISAGREEMENT: ({data}) => ({
        svg: <>
            <circle cx="195" cy="206" r="176" fill="#1d6652"/>
            <g className="st st-tearl" style={d(0.35)}><path d="M88 72h112l-16 48 18 44-22 50 20 46-16 58H88z" fill={ICE}/></g>
            <g className="st st-tearr" style={d(0.35)}><path d="M206 72h96v246H190l16-58-20-46 22-50-18-44z" fill={PINK}/></g>
            <path className="st st-pop" style={d(0.6)} d="M214 92 150 222h42l-24 116 86-146h-44l34-100z" fill={LAMP} stroke={N} strokeWidth="6" strokeLinejoin="round"/>
        </>,
        films: <>
            <FilmAt film={data.film} x={88} y={72} w={164} h={246} className="st st-tearl" delay={0.35} clip="polygon(0 0, 66% 0, 57% 20%, 68% 38%, 55% 58%, 66% 76%, 56% 100%, 0 100%)"/>
            <FilmAt film={data.film} x={138} y={72} w={164} h={246} className="st st-tearr" delay={0.35} clip="polygon(42% 0, 100% 0, 100% 100%, 32% 100%, 42% 76%, 31% 58%, 44% 38%, 33% 20%)"/>
            <svg aria-hidden="true" viewBox="0 0 390 420" className="pointer-events-none absolute inset-0 h-full w-full">
                <path className="st st-pop" style={d(0.6)} d="M214 92 150 222h42l-24 116 86-146h-44l34-100z" fill={LAMP} stroke={N} strokeWidth="6" strokeLinejoin="round"/>
            </svg>
        </>,
    }),
    COMPATIBILITY: ({data, kind, people}) => {
        if (kind === 'GROUP') return groupTaste(data, people);
        // The circles overlap more the closer the tastes are: 0% side by side, 100% almost one.
        const r = 104;
        const gap = 24 + (1 - (data.last ?? 50) / 100) * 78;
        const [a, b] = [195 - gap, 195 + gap];
        return {
            svg: <>
                <clipPath id="wrapped-overlap"><circle cx={a} cy="180" r={r}/></clipPath>
                <g className="st st-left"><circle cx={a} cy="180" r={r} fill="#1b2566"/></g>
                <g className="st st-right"><circle cx={b} cy="180" r={r} fill="#c22a47"/></g>
                <g className="st st-fade" style={d(0.55)}><circle cx={b} cy="180" r={r} fill={LAMP} clipPath="url(#wrapped-overlap)"/></g>
                <path className="st st-pop" style={d(0.8)} d="M180 150v60l50-30z" fill={INK} stroke={INK} strokeWidth="9" strokeLinejoin="round"/>
                <Trend months={data.months}/>
            </>,
        };
    },
    VOTES: ({data}) => {
        const last = data.winners?.[data.winners.length - 1];
        return {
            svg: <>
                {range(26).map((i) => <rect key={i} className="st st-down" style={d(0.4 + scatter(i) * 0.6)} x={scatter(i * 3.7) * 400 - 8} y={scatter(i * 9.1) * 230} width="9" height="15" rx="2" fill={[LAMP, PINK, ICE, CREAM][i % 4]} transform={`rotate(${(i * 47) % 180} ${scatter(i * 3.7) * 400} ${scatter(i * 9.1) * 230})`}/>)}
                <g className="st st-grow"><path d="M20 338h118v90H20z" fill="#3f74d6"/><path d="M252 358h118v70H252z" fill="#3f74d6"/></g>
                <g className="st st-grow" style={d(0.15)}><path d="M132 288h126v140H132z" fill={LAMP}/><path d="M188 322l16-8v66" fill="none" stroke={INK} strokeWidth="13" strokeLinejoin="round" strokeLinecap="round"/></g>
                <g className="st st-down" style={d(0.35)}><Ticket x={135} y={106} w={120} h={180} fill={CREAM}/></g>
                <path className="st st-pop" style={d(0.75)} d="M158 92 148 46l28 22 19-34 19 34 28-22-10 46z" fill={LAMP}/>
            </>,
            films: <FilmAt film={last} x={135} y={106} w={120} h={180} className="st st-down" delay={0.35}/>,
        };
    },
    NIGHTS: ({data, kind, people}) => {
        const n = Math.max(1, Math.min(24, data.held || 1));
        const top = Math.min(12, n);
        return {
            svg: <>
                <Stars n={40} h={300}/>
                <path className="st st-up" d="M316 178a48 48 0 1 0 34 74 38 38 0 1 1-34-74z" fill={CREAM}/>
                <Wire lamps={top} r={8} sag={54}/>
                {n > 12 && <Wire lamps={n - 12} r={8} sag={54} top={78}/>}
                <Skyline fill="#232a68" y={420}/>
                <path d="M-105 384h600v90h-600z" fill={N}/>
                {kind === 'GROUP' ? range(people).map((i) => {
                    // A row of cinema seats, one for everybody.
                    const w = 300 / people;
                    return (
                        <g key={i} transform={`translate(${45 + i * w} 0)`}><g className="st st-up" style={d(0.15 + i * 0.07)}>
                            <path d={`M4 398v-84q0-18 18-18h${w - 44}q18 0 18 18v84z`} fill={[ICE, PINK, LAMP][i % 3]}/>
                            <path d={`M0 398v-34q0-7 7-7h${w - 18}q7 0 7 7v34z`} fill={['#6fa9c9', '#d8627c', '#dba65c'][i % 3]}/>
                        </g></g>
                    );
                }) : <>
                <g className="st st-left" style={d(0.2)}><path d="M58 398l24-92M92 398l-14-56h62M82 306l52 4M150 398l-10-56" fill="none" stroke={ICE} strokeWidth="9" strokeLinecap="round" strokeLinejoin="round"/></g>
                <g className="st st-right" style={d(0.2)}><path d="M296 398l-24-92M262 398l14-56h-62M272 306l-52 4M204 398l10-56" fill="none" stroke={PINK} strokeWidth="9" strokeLinecap="round" strokeLinejoin="round"/></g>
                </>}
            </>,
        };
    },
    LONGEST_NIGHT: ({data}) => {
        // The lit slice of the clock is as long as the evening (a full turn is 12 hours).
        const turn = Math.min(0.999, (data.minutes || 0) / 720) * 2 * Math.PI;
        const [cx, cy, r] = [195, 158, 126];
        const at = (a, k) => `${(cx + Math.sin(a) * k).toFixed(1)} ${(cy - Math.cos(a) * k).toFixed(1)}`;
        const films = (data.films || []).slice(0, 4);
        const w = 74;
        const x0 = 195 - (films.length * w + (films.length - 1) * 12) / 2;
        return {
            svg: <>
                <Stars h={400} n={44}/>
                <circle cx={cx} cy={cy} r={r + 14} fill={LAMP}/><circle cx={cx} cy={cy} r={r} fill={INK}/>
                <path className="st st-pop" style={d(0.35)} d={`M${cx} ${cy}L${at(0, r - 12)}A${r - 12} ${r - 12} 0 ${turn > Math.PI ? 1 : 0} 1 ${at(turn, r - 12)}z`} fill="#d8344f"/>
                {range(12).map((i) => <path key={i} d={`M${at(i * Math.PI / 6, r - 8)}L${at(i * Math.PI / 6, r - 22)}`} stroke={CREAM} strokeWidth={i % 3 ? 4 : 8} strokeLinecap="round"/>)}
                <path d={`M${cx} ${cy}L${at(0, r - 34)}`} stroke={CREAM} strokeWidth="9" strokeLinecap="round"/>
                <g className="st st-hand" style={{...d(0.2), transformBox: 'view-box', transformOrigin: `${cx}px ${cy}px`}}><path d={`M${cx} ${cy}L${at(turn, r - 34)}`} stroke={LAMP} strokeWidth="9" strokeLinecap="round"/></g>
                <circle cx={cx} cy={cy} r="11" fill={CREAM}/>
                {films.map((f, i) => <g key={f.imdbId} className="st st-up" style={d(0.5 + i * 0.1)}><Ticket x={x0 + i * (w + 12)} y={306} w={w} h={110} fill={i % 2 ? PINK : ICE}/></g>)}
            </>,
            films: films.map((f, i) => <FilmAt key={f.imdbId} film={f} x={x0 + i * (w + 12)} y={306} w={w} h={110} className="st st-up" delay={0.5 + i * 0.1}/>),
        };
    },
    CRITIC: ({data, kind}) => {
        const list = data.averages || [];
        if (kind === 'GROUP' && list.length > 2) {
            // From the strictest to the kindest; a big group shows five of them.
            const n = Math.min(5, list.length);
            const shown = range(n).map((i) => list[Math.round((i * (list.length - 1)) / (n - 1))]);
            const r = n === 3 ? 62 : n === 4 ? 50 : 42;
            return {
                svg: shown.map((a, i) => (
                    <g key={a.member} className="st st-up" style={d(0.1 + i * 0.1)}>
                        <Paddle x={r + 6 + (i * (378 - 2 * r)) / (n - 1)} y={260 - (i * 180) / (n - 1)} r={r} value={a.average}
                                fill={[INK, CHERRY, '#1b2566', '#0d4a57', CREAM][i === n - 1 ? 4 : i]} ink={i === n - 1 ? CHERRY : LAMP}/>
                    </g>
                )),
            };
        }
        return {
            svg: <>
                <g className="st st-up" style={d(0.1)}><Paddle x={108} y={214} r={88} fill={INK} ink={LAMP} value={list[0]?.average}/></g>
                <g className="st st-up" style={d(0.4)}><Paddle x={284} y={112} r={88} fill={CREAM} ink={CHERRY} value={list[list.length - 1]?.average}/></g>
            </>,
        };
    },
    FAVORITE_FILM: ({data}) => ({
        svg: <>
            <g className="st st-spin">{range(16).map((i) => <path key={i} transform={`rotate(${i * 22.5} 195 206)`} d="M195 206 168-60h54z" fill="#fff3ea" opacity=".45"/>)}</g>
            <g className="st st-pop" style={d(0.15)}><path transform="translate(195 212) scale(13.4)" d={STAR} fill={LAMP} stroke={LAMP} strokeWidth="1.8" strokeLinejoin="round"/></g>
            <Ticket x={122} y={96} w={146} h={222} fill="#d8344f" sign={CREAM}/>
            <RatingRow rating={data.rating} y={366} step={48} size={1.4} on={INK} off="#c98f3f"/>
        </>,
        films: <FilmAt film={data.film} x={122} y={96} w={146} h={222} className="st st-pop" delay={0.3}/>,
    }),
    PEOPLE: () => ({
        svg: <>
            <path className="st st-fade" style={d(0.4)} d="M330-20 60 384h270z" fill={CREAM} opacity=".45"/>
            <ellipse cx="195" cy="388" rx="160" ry="20" fill="#d8627c"/>
            <g className="st st-up" style={d(0.1)} strokeLinecap="round">
                <path d="M112 384 262 262M262 384 112 262" stroke={INK} strokeWidth="13"/>
                <path d="M104 262V120M270 262V120" stroke={INK} strokeWidth="13"/>
                <path d="M92 214h38M244 214h38" stroke={INK} strokeWidth="13"/>
                <path d="M96 250h182v26H96z" fill="#c22a47"/><path d="M96 124h182v62H96z" fill="#c22a47"/>
                <path transform="translate(187 156) scale(1.5)" d={STAR} fill={LAMP}/>
            </g>
            <g className="st st-right" style={d(0.4)}>
                <path d="M282 300h98v70h-98z" fill={INK}/><path d="M280 282l96-26 5 18-96 26z" fill={CREAM}/>
                <path d="M296 278l16 14 16-4-16-14zM330 268l16 14 16-4-16-14z" fill={INK}/><path d="M294 326h74M294 346h48" stroke={ICE} strokeWidth="5"/>
            </g>
            <g className="st st-left" style={d(0.5)}><path d="M20 72l70-30v78l-70-22z" fill={LAMP}/><path d="M2 74h22v24H2z" fill={INK}/><path d="M104 60l20-10M108 82h24M104 104l20 10" stroke={INK} strokeWidth="6" strokeLinecap="round"/></g>
        </>,
    }),
    BUSIEST_MONTH: ({data}) => {
        // A bar for every month of the year, as tall as its films; the busiest one is lit.
        const [year] = String(data.month || '').split('-');
        const count = Object.fromEntries((data.months || []).map((m) => [m.month, m.films]));
        const most = Math.max(1, data.films || 1);
        return {
            svg: <>
                <rect x="24" y="52" width="342" height="342" rx="18" fill={CREAM}/>
                <path d="M24 70a18 18 0 0 1 18-18h306a18 18 0 0 1 18 18v50H24z" fill="#c22a47"/>
                {[92, 195, 298].map((x) => <path key={x} d={`M${x} 34v40`} stroke={INK} strokeWidth="12" strokeLinecap="round"/>)}
                {range(12).map((i) => {
                    const month = `${year}-${String(i + 1).padStart(2, '0')}`;
                    const h = 10 + ((count[month] || 0) / most) * 196;
                    return <g key={i} className="st st-grow" style={d(0.15 + i * 0.03)}><rect x={44 + i * 25.8} y={370 - h} width="18" height={h} rx="5" fill={month === data.month ? '#ff9f3f' : count[month] ? '#1d6652' : '#d9cfc8'}/></g>;
                })}
            </>,
        };
    },
    OWN_RATING: ({data}) => ({
        svg: <>
            <g className="st st-up" style={d(0.1)}><Paddle x={195} y={128} r={116} stick={66} fill={INK} ink={LAMP} value={data.average}/></g>
            <RatingRow rating={data.average} y={352} step={66} size={2} on={CREAM} off="#c9592b"/>
        </>,
    }),
    LABELS: () => ({
        svg: <>
            <path className="st st-fade" style={d(0.5)} d="M195-20 74 372h242z" fill={LAMP} opacity=".3"/>
            <ellipse cx="195" cy="374" rx="136" ry="24" fill={LAMP} opacity=".85"/>
            <g className="st st-pop" style={d(0.6)}><path transform="translate(195 214) scale(8.6)" d="M0-15 4.4-5 15-4 7 3.4 9.4 14 0 8.4-9.4 14-7 3.4-15-4-4.4-5z" fill={LAMP} stroke={LAMP} strokeWidth="1.6" strokeLinejoin="round"/>
                <circle cx="172" cy="200" r="8" fill={INK}/><circle cx="218" cy="200" r="8" fill={INK}/><path d="M166 226q29 36 58 0" fill="none" stroke={INK} strokeWidth="8" strokeLinecap="round"/></g>
            <g className="st st-curl" style={d(0.1)}><path d="M-130-20H92q-4 210-92 400H-130z" fill="#c22a47"/><path d="M50-20q-2 200-80 400M10-20q-4 180-70 360" fill="none" stroke="#8c1c38" strokeWidth="7"/></g>
            <g className="st st-curr" style={d(0.1)}><path d="M520-20H298q4 210 92 400h130z" fill="#c22a47"/><path d="M340-20q2 200 80 400M380-20q4 180 70 360" fill="none" stroke="#8c1c38" strokeWidth="7"/></g>
            <path d="M-130-30h650v52q-27 26-54 0t-54 0-54 0-54 0-54 0-54 0-54 0-54 0-54 0-54 0-54 0-54 0z" fill="#e8576f"/>
        </>,
    }),
    SUMMARY: ({data}) => ({
        svg: <>
            <Stars n={46} h={360}/>
            <Wire/>
            <Skyline fill="#1b1647" y={430}/>
            <g className="st st-swing" style={d(0.2)}>
                <path d="M118 60v34M272 60v34" stroke={LAMP} strokeWidth="3"/>
                <path d="M72 90h246v148a22 22 0 0 0 0 44v72H72v-72a22 22 0 0 0 0-44z" fill={ICE}/>
                <path d="M96 260h198" stroke={INK} strokeWidth="3" strokeDasharray="7 8"/>
                <circle cx="195" cy="172" r="52" fill={INK}/><path d="M181 148v48l42-24z" fill={LAMP} stroke={LAMP} strokeWidth="8" strokeLinejoin="round"/>
                {range(5).map((i) => <path key={i} transform={`translate(${111 + i * 42} 318)`} d="M0-15 4.4-5 15-4 7 3.4 9.4 14 0 8.4-9.4 14-7 3.4-15-4-4.4-5z" fill="#c22a47"/>)}
            </g>
        </>,
        films: <FilmAt film={data.bestMatch} x={141} y={100} w={108} h={150} className="st st-swing" delay={0.2}/>,
    }),
    LOCKED: () => ({
        svg: <>
            <Stars h={200}/>
            <Wire/>
            <path d="M60 128h270v310H60z" fill="#2b357c"/><path d="M40 96h310l16 50H24z" fill="#c22a47"/>
            {range(4).map((i) => <path key={i} d={`M${62 + i * 78} 96h38l4 50h-46z`} fill={CREAM}/>)}
            <path d="M96 176h198v152H96z" fill={N}/>
            {range(6).map((i) => <path key={i} className="st st-down" style={d(0.1 + i * 0.05)} d={`M100 ${182 + i * 24}h190v18H100z`} fill="#4a57a8"/>)}
            <path d="M80 328h230v18H80z" fill={LAMP}/>
            <g className="st st-pop" style={d(0.5)}><path d="M168 250v-22a27 27 0 0 1 54 0v22" fill="none" stroke={CREAM} strokeWidth="12"/><rect x="150" y="246" width="90" height="70" rx="10" fill={LAMP}/><circle cx="195" cy="274" r="9" fill={INK}/><path d="M195 276v20" stroke={INK} strokeWidth="7" strokeLinecap="round"/></g>
        </>,
    }),
};

/** The picture of one story, as large as its box allows. `svgRef` gives the drawing for the shared image. */
export default function Scene({type, data, report, svgRef}) {
    const scene = (SCENES[type] || SCENES.INTRO)({data: data || {}, kind: report?.kind, people: crowdOf(report)});
    return (
        <div className="flex h-full w-full items-center justify-center [container-type:size]">
            <div className="relative aspect-[390/420] w-[min(100cqw,calc(100cqh*0.9286))]">
                <svg ref={svgRef} aria-hidden="true" viewBox="0 0 390 420" className="absolute inset-0 h-full w-full overflow-visible">{scene.svg}</svg>
                {scene.films}
            </div>
        </div>
    );
}
