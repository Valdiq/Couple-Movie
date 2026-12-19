import React, {useCallback, useEffect, useRef, useState} from 'react';
import {AnimatePresence, motion, useReducedMotion} from 'framer-motion';
import {Link} from 'react-router-dom';
import {ChevronLeft, ChevronRight, Lock, Share2} from 'lucide-react';
import {createPageUrl} from '@/utils';
import {cardModel} from './cardModel';
import {renderCardImage, shareOrDownload} from './shareImage';

// F-08: the Wrapped as swipeable story cards. Arrow keys, the Previous and Next buttons or a swipe change the card;
// the card's position is announced to screen readers. Reduced motion switches the slide to an instant change.

const SWIPE_PX = 50;
const iconButton = "inline-flex h-11 w-11 cursor-pointer items-center justify-center rounded-full border border-border bg-card/80 text-foreground transition-colors hover:bg-secondary disabled:cursor-not-allowed disabled:opacity-40";
const shareButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl border border-border bg-card/80 px-4 py-2 text-sm font-medium text-foreground transition-colors hover:bg-secondary disabled:cursor-not-allowed disabled:opacity-50";
const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-primary to-accent px-4 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90";

function Trend({months, label}) {
    if (!months || months.length < 2) return null;
    const w = 220;
    const h = 56;
    const points = months.map((p, i) => `${(i / (months.length - 1)) * w},${h - (p.score / 100) * h}`).join(' ');
    return (
        <svg viewBox={`0 0 ${w} ${h}`} className="mt-4 h-14 w-56" role="img" aria-label={label}>
            <polyline points={points} fill="none" strokeWidth="3" strokeLinecap="round" className="stroke-primary"/>
        </svg>
    );
}

export default function WrappedStory({report, hideNames, t}) {
    const cards = report.cards || [];
    const [index, setIndex] = useState(0);
    const [direction, setDirection] = useState(1);
    const [sharing, setSharing] = useState(false);
    const [shareNote, setShareNote] = useState('');
    const reduce = useReducedMotion();
    const start = useRef(null);
    const count = cards.length;

    useEffect(() => {
        setIndex(0);
    }, [report]);

    const go = useCallback((step) => {
        setShareNote('');
        setDirection(step);
        setIndex((i) => Math.min(count - 1, Math.max(0, i + step)));
    }, [count]);

    const onKeyDown = (e) => {
        if (e.key === 'ArrowRight') {
            e.preventDefault();
            go(1);
        } else if (e.key === 'ArrowLeft') {
            e.preventDefault();
            go(-1);
        }
    };

    const onPointerDown = (e) => {
        start.current = e.clientX;
    };
    const onPointerUp = (e) => {
        if (start.current == null) return;
        const dx = e.clientX - start.current;
        start.current = null;
        if (Math.abs(dx) >= SWIPE_PX) go(dx < 0 ? 1 : -1);
    };

    if (count === 0) return null;
    const card = cards[Math.min(index, count - 1)];
    const model = cardModel(card, report, t);
    const position = t('position', {n: index + 1, total: count});

    const share = async () => {
        setSharing(true);
        setShareNote('');
        try {
            const imageModel = cardModel(card, report, t, {hideNames, forImage: true});
            const blob = await renderCardImage(imageModel, {footer: t('imageFooter')});
            const result = await shareOrDownload(blob, `wrapped-${report.period?.year || 'period'}-${index + 1}.png`);
            if (result === 'downloaded') setShareNote(t('share.downloaded'));
        } catch {
            setShareNote(t('share.failed'));
        }
        setSharing(false);
    };

    const motionProps = reduce
        ? {initial: false, animate: {opacity: 1}, exit: {opacity: 0}, transition: {duration: 0}}
        : {
            initial: {opacity: 0, x: direction * 40},
            animate: {opacity: 1, x: 0},
            exit: {opacity: 0, x: direction * -40},
            transition: {duration: 0.22, ease: 'easeOut'},
        };

    return (
        <div className="flex flex-col gap-4">
            <div role="region" aria-roledescription={t('carousel')} aria-label={t('storyLabel')} tabIndex={0}
                 onKeyDown={onKeyDown} onPointerDown={onPointerDown} onPointerUp={onPointerUp}
                 className="relative flex min-h-[min(78dvh,720px)] touch-pan-y select-none flex-col overflow-hidden rounded-3xl border border-border bg-gradient-to-b from-card to-background p-6 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary sm:p-10">
                <ol className="mb-6 flex gap-1.5" aria-hidden="true">
                    {cards.map((c, i) => (
                        <li key={`${c.type}-${i}`}
                            className={`h-1 flex-1 rounded-full ${i <= index ? 'bg-primary' : 'bg-secondary'}`}/>
                    ))}
                </ol>
                <p className="sr-only" aria-live="polite">{`${position}: ${model.title}`}</p>
                <AnimatePresence mode="wait" initial={false}>
                    <motion.section key={index} {...motionProps} role="group" aria-roledescription={t('slide')}
                                    aria-label={position} className="flex flex-1 flex-col justify-center">
                        <h2 className="text-lg font-semibold text-primary">{model.title}</h2>
                        {card.locked ? (
                            <div className="mt-6 space-y-4">
                                <div className="pointer-events-none select-none space-y-3 blur-[4px]" aria-hidden="true">
                                    <div className="h-14 w-2/3 rounded-xl bg-secondary"/>
                                    <div className="h-4 w-1/2 rounded-full bg-secondary"/>
                                    <div className="h-4 w-1/3 rounded-full bg-secondary"/>
                                </div>
                                <p className="flex items-center gap-2 font-semibold text-foreground">
                                    <Lock className="h-4 w-4 text-primary" aria-hidden="true"/>{model.caption}
                                </p>
                                <p className="text-sm text-muted-foreground">
                                    {t(report.unlockPlan === 'GROUP' ? 'locked.bodyGroup' : 'locked.body')}
                                </p>
                                <Link to={createPageUrl('Pricing')} className={primaryButton}>
                                    {t(report.unlockPlan === 'GROUP' ? 'locked.group' : 'locked.solo')}
                                </Link>
                            </div>
                        ) : (
                            <>
                                {model.big && (
                                    <p className={`mt-4 break-words font-extrabold leading-none text-foreground ${model.big.length <= 6 ? 'text-7xl sm:text-8xl' : 'text-4xl sm:text-5xl'}`}>
                                        {model.big}
                                    </p>
                                )}
                                {model.caption && <p className="mt-3 text-base text-muted-foreground">{model.caption}</p>}
                                {model.lines.length > 0 && (
                                    <ul className="mt-6 space-y-2">
                                        {model.lines.map((line, i) => (
                                            <li key={i} className="text-lg text-foreground">{line}</li>
                                        ))}
                                    </ul>
                                )}
                                {card.type === 'COMPATIBILITY' && (
                                    <Trend months={card.data?.months} label={t('cards.COMPATIBILITY.trend', {
                                        first: card.data?.first, last: card.data?.last,
                                    })}/>
                                )}
                            </>
                        )}
                    </motion.section>
                </AnimatePresence>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-2">
                    <button type="button" className={iconButton} onClick={() => go(-1)} disabled={index === 0}
                            aria-label={t('previous')}>
                        <ChevronLeft className="h-5 w-5" aria-hidden="true"/>
                    </button>
                    <span className="min-w-[4rem] text-center text-sm text-muted-foreground" aria-hidden="true">
                        {index + 1} / {count}
                    </span>
                    <button type="button" className={iconButton} onClick={() => go(1)} disabled={index === count - 1}
                            aria-label={t('next')}>
                        <ChevronRight className="h-5 w-5" aria-hidden="true"/>
                    </button>
                </div>
                {!card.locked && (
                    <button type="button" className={shareButton} onClick={share} disabled={sharing}>
                        <Share2 className="h-4 w-4" aria-hidden="true"/>{t('share.card')}
                    </button>
                )}
            </div>
            {shareNote && <p role="status" className="text-sm text-muted-foreground">{shareNote}</p>}
        </div>
    );
}
