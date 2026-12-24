import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import * as DialogPrimitive from '@radix-ui/react-dialog';
import {Link} from 'react-router-dom';
import {ChevronLeft, ChevronRight, Lock, Share2, X} from 'lucide-react';
import {cn} from '@/lib/utils';
import {cardModel, storiesOf, wordsFor} from './cardModel';
import Scene, {themeOf} from './scenes';
import {renderCardImage, shareOrDownload} from './shareImage';
import {pricingUrl} from '@/lib/planPrompt';

// F-08: the Wrapped as full-screen stories. A tap on the right side (or a swipe left, or the right arrow key) goes on,
// the left side goes back; nothing moves on by itself, so everyone reads at their own pace. The story's position is
// announced to screen readers. With reduced motion the finished picture is there at once.

const SWIPE_PX = 50;

function Ranked({lines, items, theme}) {
    const most = Math.max(1, ...items.map((i) => i.percent));
    return (
        <ul className="mt-4 space-y-2">
            {lines.map((line, i) => (
                <li key={line} className="st st-left relative overflow-hidden rounded-md px-3 py-1.5 text-base font-semibold" style={{'--d': `${0.35 + i * 0.08}s`}}>
                    <span aria-hidden="true" className="absolute inset-y-0 left-0 rounded-md" style={{width: `${(items[i].percent / most) * 100}%`, background: theme.accent}}/>
                    <span className="relative">{line}</span>
                </li>
            ))}
        </ul>
    );
}

export default function WrappedStory({report, hideNames, open, onOpenChange, t}) {
    const stories = useMemo(() => storiesOf(report), [report]);
    const [index, setIndex] = useState(0);
    const [sharing, setSharing] = useState(false);
    const [shareNote, setShareNote] = useState('');
    const start = useRef(null);
    const swiped = useRef(false);
    const picture = useRef(null);
    const content = useRef(null);
    const count = stories.length;
    const say = wordsFor(t, report.kind);

    useEffect(() => {
        if (open) setIndex(0);
    }, [open, report]);

    const go = useCallback((step) => {
        setShareNote('');
        setIndex((i) => Math.min(count - 1, Math.max(0, i + step)));
    }, [count]);

    if (count === 0) return null;
    const card = stories[Math.min(index, count - 1)];
    const model = cardModel(card, report, t);
    const theme = themeOf(card.type);
    const position = t('position', {n: index + 1, total: count});

    const onKeyDown = (e) => {
        if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
        e.preventDefault();
        go(e.key === 'ArrowRight' ? 1 : -1);
    };
    const onPointerDown = (e) => {
        start.current = e.clientX;
        swiped.current = false;
    };
    const onPointerUp = (e) => {
        if (start.current == null) return;
        const dx = e.clientX - start.current;
        start.current = null;
        if (Math.abs(dx) < SWIPE_PX) return;
        swiped.current = true; // the click that follows is part of the swipe
        go(dx < 0 ? 1 : -1);
    };
    const tap = (step) => () => {
        if (!swiped.current) go(step);
        swiped.current = false;
    };

    const share = async () => {
        setSharing(true);
        setShareNote('');
        try {
            const imageModel = cardModel(card, report, t, {hideNames, forImage: true});
            const blob = await renderCardImage(imageModel, {footer: t('imageFooter'), theme, picture: picture.current});
            const result = await shareOrDownload(blob, `wrapped-${report.period?.year || 'period'}-${index + 1}.png`);
            if (result === 'downloaded') setShareNote(t('share.downloaded'));
        } catch {
            setShareNote(t('share.failed'));
        }
        setSharing(false);
    };

    const zone = 'group absolute bottom-0 top-0 z-10 flex cursor-pointer items-center px-3 focus-visible:outline-offset-[-6px] disabled:cursor-default';
    const arrow = 'hidden h-11 w-11 items-center justify-center rounded-full bg-black/45 text-white transition-opacity md:[@media(min-height:561px)]:flex group-disabled:opacity-0';
    const pill = 'relative z-20 inline-flex min-h-11 cursor-pointer items-center justify-center gap-2 rounded-md px-5 py-2.5 text-sm font-bold transition-opacity hover:opacity-90 disabled:opacity-60';

    return (
        <DialogPrimitive.Root open={open} onOpenChange={onOpenChange}>
            <DialogPrimitive.Portal>
                <DialogPrimitive.Content ref={content} aria-describedby={undefined} onKeyDown={onKeyDown}
                                         onOpenAutoFocus={(e) => {
                                             e.preventDefault();
                                             content.current?.focus({preventScroll: true});
                                         }}
                                         className="fixed inset-0 z-[60] flex items-center justify-center bg-night outline-none">
                    <DialogPrimitive.Title className="sr-only">{say('title')}</DialogPrimitive.Title>
                    <p className="sr-only" aria-live="polite">{`${position}: ${model.title}`}</p>
                    <div role="region" aria-roledescription={t('carousel')} aria-label={say('storyLabel')}
                         onPointerDown={onPointerDown} onPointerUp={onPointerUp}
                         className="relative flex h-full w-full touch-pan-y select-none flex-col overflow-hidden md:[@media(min-height:561px)]:h-[min(94dvh,860px)] md:[@media(min-height:561px)]:w-[min(56dvh,30rem)] md:[@media(min-height:561px)]:rounded-2xl"
                         style={{background: theme.bg, color: theme.ink, '--ring': '228.8 54.4% 15.5%'}}>
                        <div className="relative z-20 flex items-center gap-3 px-4 pb-2 pt-[calc(0.75rem+env(safe-area-inset-top))]" style={{background: theme.bg}}>
                            <ol className="flex flex-1 gap-1" aria-hidden="true">
                                {stories.map((c, i) => (
                                    <li key={c.type} className="h-1 flex-1 rounded-full" style={{background: theme.ink, opacity: i <= index ? 1 : 0.3}}/>
                                ))}
                            </ol>
                            <DialogPrimitive.Close aria-label={t('close')} className="-mr-2 flex h-11 w-11 shrink-0 cursor-pointer items-center justify-center rounded-md" style={{color: theme.ink}}>
                                <X className="h-6 w-6" aria-hidden="true"/>
                            </DialogPrimitive.Close>
                        </div>
                        <section key={index} role="group" aria-roledescription={t('slide')} aria-label={position}
                                 className="flex min-h-0 flex-1 flex-col [@media(max-height:560px)]:flex-row">
                            <div className="min-h-[9rem] flex-1 overflow-visible px-2">
                                <Scene type={card.type} data={card.data} report={report} svgRef={picture}/>
                            </div>
                            <div className="relative px-6 pb-[calc(1.5rem+env(safe-area-inset-bottom))] pt-4 [@media(max-height:560px)]:w-1/2 [@media(max-height:560px)]:overflow-y-auto [@media(max-height:560px)]:pt-0" style={{background: theme.bg}}>
                                <h2 className="st st-up text-xl font-bold leading-snug" style={{'--d': '0.1s'}}>{model.title}</h2>
                                {model.big && (
                                    <p className={cn('st st-up mt-1 break-words font-display font-extrabold leading-none',
                                        model.big.length <= 6 ? 'text-7xl' : model.big.length <= 16 ? 'text-5xl' : 'text-3xl')} style={{'--d': '0.2s'}}>
                                        {model.big}
                                    </p>
                                )}
                                {card.locked ? (
                                    <>
                                        <ul className="mt-3 space-y-1.5">
                                            {model.lines.map((line) => (
                                                <li key={line} className="flex items-start gap-2 text-base font-semibold">
                                                    <Lock className="mt-1 h-4 w-4 shrink-0" style={{color: theme.accent}} aria-hidden="true"/>{line}
                                                </li>
                                            ))}
                                        </ul>
                                        <p className="mb-4 mt-3 text-sm" style={{color: theme.soft}}>
                                            {say('locked.body')}
                                        </p>
                                        <Link to={pricingUrl('WRAPPED')} className={pill} style={{background: theme.accent, color: theme.bg}}>
                                            {t(report.unlockPlan === 'GROUP' ? 'locked.group' : 'locked.solo')}
                                        </Link>
                                    </>
                                ) : (
                                    <>
                                        {model.caption && <p className="st st-up mt-2 text-base font-semibold" style={{'--d': '0.3s', color: theme.soft}}>{model.caption}</p>}
                                        {card.data?.items ? <Ranked lines={model.lines} items={card.data.items} theme={theme}/> : model.lines.length > 0 && (
                                            <ul className={cn('mt-3', model.lines.length > 4 ? 'columns-2 gap-x-4 [&>li]:mb-1 [&>li]:break-inside-avoid' : 'space-y-1')}>
                                                {model.lines.map((line, i) => (
                                                    <li key={i} className={cn('st st-up', model.lines.length > 4 ? 'text-sm' : 'text-base')} style={{'--d': `${0.4 + i * 0.08}s`}}>{line}</li>
                                                ))}
                                            </ul>
                                        )}
                                        <div className="mt-4 flex min-h-11 flex-wrap items-center gap-x-3 gap-y-1">
                                            <button type="button" className={pill} style={{background: theme.ink, color: theme.bg}} onClick={share} disabled={sharing}>
                                                <Share2 className="h-4 w-4" aria-hidden="true"/>{t('share.card')}
                                            </button>
                                            {shareNote && <p role="status" className="text-sm font-semibold">{shareNote}</p>}
                                        </div>
                                    </>
                                )}
                            </div>
                        </section>
                        <button type="button" onClick={tap(-1)} disabled={index === 0} aria-label={t('previous')} className={cn(zone, 'left-0 w-1/3 justify-start')}>
                            <span className={arrow}><ChevronLeft className="h-5 w-5" aria-hidden="true"/></span>
                        </button>
                        <button type="button" onClick={tap(1)} disabled={index === count - 1} aria-label={t('next')} className={cn(zone, 'right-0 w-2/3 justify-end')}>
                            <span className={arrow}><ChevronRight className="h-5 w-5" aria-hidden="true"/></span>
                        </button>
                    </div>
                </DialogPrimitive.Content>
            </DialogPrimitive.Portal>
        </DialogPrimitive.Root>
    );
}
