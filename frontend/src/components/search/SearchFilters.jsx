// R-13 (C4): the Search filters, grouped into collapsible sections of large chips. Phones get a bottom sheet with
// "Show N results"; wider screens a compact inline panel. Every control is at least 44 px tall and keyboard usable.
import React, {useId, useRef, useState, useSyncExternalStore} from "react";
import * as DialogPrimitive from "@radix-ui/react-dialog";
import {Check, ChevronDown, Loader2, Trophy, X} from "lucide-react";
import {useTranslation} from "react-i18next";
import {cn} from "@/lib/utils";

export const availableGenres = ["Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary", "Drama", "Family",
    "Fantasy", "Horror", "Music", "Mystery", "Romance", "Sci-Fi", "Thriller", "War", "Western"];

export const availableEmotions = [
    "romantic", "exciting", "happy", "emotional", "uplifting", "mysterious", "cozy", "passionate",
    "inspiring", "thrilling", "nostalgic", "melancholic", "euphoric", "adventurous", "terrifying",
    "haunting", "playful", "whimsical", "intense", "peaceful", "empowering", "heartwarming",
    "cathartic", "surreal", "contemplative", "rebellious", "energetic", "dramatic",
    "comforting", "bittersweet", "sophisticated", "liberating"
];

// F-10: films, series or both.
export const contentTypes = ["all", "movie", "series"];

const DESKTOP = "(min-width: 768px)";

/** True on screens of 768 px and wider. Without matchMedia (tests, old browsers) it assumes a wide screen. */
export function useIsDesktop() {
    return useSyncExternalStore(
        (cb) => {
            const mq = window.matchMedia?.(DESKTOP);
            mq?.addEventListener?.("change", cb);
            return () => mq?.removeEventListener?.("change", cb);
        },
        () => window.matchMedia?.(DESKTOP)?.matches ?? true,
        () => true,
    );
}

const focusRing = "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background";

function Chip({selected, onClick, children}) {
    return (
        <button type="button" aria-pressed={selected} onClick={onClick}
                className={cn("inline-flex min-h-11 max-w-full cursor-pointer items-center gap-1.5 rounded-md border px-4 py-2 text-left text-sm font-medium leading-tight transition-colors motion-reduce:transition-none",
                    focusRing,
                    selected
                        ? "border-primary/70 bg-primary/25 text-foreground"
                        : "border-border bg-secondary/60 text-secondary-foreground hover:border-primary/40 hover:bg-secondary")}>
            {selected && <Check className="h-4 w-4 shrink-0 text-primary" aria-hidden="true"/>}
            <span className="break-words">{children}</span>
        </button>
    );
}

function Section({title, count, defaultOpen, children}) {
    const {t} = useTranslation("search");
    const [open, setOpen] = useState(defaultOpen);
    const id = useId();
    return (
        <section className="min-w-0">
            <h3 className="text-base font-semibold">
                <button type="button" aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}
                        className={cn("flex min-h-12 w-full cursor-pointer items-center gap-2 rounded-xl px-1 text-left text-foreground", focusRing)}>
                    <span className="min-w-0 flex-1 break-words">{title}</span>
                    {count > 0 && (
                        <span className="rounded-full bg-primary/25 px-2.5 py-0.5 text-xs font-semibold text-primary">
                            <span aria-hidden="true">{count}</span>
                            <span className="sr-only">{t("filters.selectedCount", {count})}</span>
                        </span>
                    )}
                    <ChevronDown aria-hidden="true"
                                 className={cn("h-5 w-5 shrink-0 text-muted-foreground transition-transform motion-reduce:transition-none", open && "rotate-180")}/>
                </button>
            </h3>
            <div id={id} hidden={!open} className="pb-2 pt-1">
                <div className="flex flex-wrap gap-2">{children}</div>
            </div>
        </section>
    );
}

function TypeSwitch({value, onChange}) {
    const {t} = useTranslation("search");
    const refs = useRef([]);
    const labelId = useId();
    const move = (e, i) => {
        const keys = {ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1};
        let next;
        if (e.key in keys) next = (i + keys[e.key] + contentTypes.length) % contentTypes.length;
        else if (e.key === "Home") next = 0;
        else if (e.key === "End") next = contentTypes.length - 1;
        else return;
        e.preventDefault();
        onChange(contentTypes[next]);
        refs.current[next]?.focus();
    };
    return (
        <div className="min-w-0">
            <h3 id={labelId} className="mb-2 px-1 text-base font-semibold text-foreground">{t("filters.type")}</h3>
            <div role="radiogroup" aria-labelledby={labelId}
                 className="grid grid-cols-3 gap-1 rounded-2xl border border-border bg-secondary/50 p-1">
                {contentTypes.map((type, i) => (
                    <button key={type} type="button" role="radio" aria-checked={value === type}
                            ref={(el) => (refs.current[i] = el)} tabIndex={value === type ? 0 : -1}
                            onClick={() => onChange(type)} onKeyDown={(e) => move(e, i)}
                            className={cn("min-h-11 cursor-pointer rounded-xl px-2 text-sm font-semibold leading-tight transition-colors motion-reduce:transition-none",
                                focusRing,
                                value === type ? "bg-primary text-primary-foreground shadow-ticket" : "text-secondary-foreground hover:bg-secondary")}>
                        {t(`filters.types.${type}`)}
                    </button>
                ))}
            </div>
        </div>
    );
}

function AwardedSwitch({checked, onChange}) {
    const {t} = useTranslation("search");
    return (
        <div className="min-w-0 md:self-end">
            <button type="button" role="switch" aria-checked={checked} onClick={() => onChange(!checked)}
                    className={cn("flex min-h-12 w-full cursor-pointer items-center gap-3 rounded-2xl border px-4 py-2 text-left transition-colors motion-reduce:transition-none",
                        focusRing, checked ? "border-primary/60 bg-primary/15" : "border-border bg-secondary/50 hover:bg-secondary")}>
                <Trophy className="h-5 w-5 shrink-0 text-lamp" aria-hidden="true"/>
                <span className="min-w-0 flex-1 break-words text-sm font-semibold text-foreground">{t("filters.awarded")}</span>
                <span aria-hidden="true"
                      className={cn("relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors motion-reduce:transition-none",
                          checked ? "bg-primary" : "bg-muted-foreground/30")}>
                    <span className={cn("inline-block h-5 w-5 rounded-full bg-white shadow transition-transform motion-reduce:transition-none",
                        checked ? "translate-x-[22px]" : "translate-x-0.5")}/>
                </span>
            </button>
        </div>
    );
}

/** The filter controls themselves, shared by the sheet and the panel. */
export function FilterSections({filters, onChange, desktop}) {
    const {t} = useTranslation("search");
    const {genres, emotions, awarded, type} = filters;
    const toggle = (list, item) => list.includes(item) ? list.filter((x) => x !== item) : [...list, item];
    return (
        <div className="space-y-4">
            <div className="grid gap-4 md:grid-cols-2">
                <TypeSwitch value={type} onChange={(v) => onChange({type: v})}/>
                <AwardedSwitch checked={awarded} onChange={(v) => onChange({awarded: v})}/>
            </div>
            <div className="grid gap-x-8 gap-y-2 lg:grid-cols-2">
                <Section title={t("filters.genres")} count={genres.length} defaultOpen>
                    {availableGenres.map((g) => (
                        <Chip key={g} selected={genres.includes(g)} onClick={() => onChange({genres: toggle(genres, g)})}>
                            {t(`common:genres.${g}`, {defaultValue: g})}
                        </Chip>
                    ))}
                </Section>
                <Section title={t("filters.emotions")} count={emotions.length} defaultOpen={desktop}>
                    {availableEmotions.map((m) => (
                        <Chip key={m} selected={emotions.includes(m)} onClick={() => onChange({emotions: toggle(emotions, m)})}>
                            {t(`common:moods.${m}`, {defaultValue: m})}
                        </Chip>
                    ))}
                </Section>
            </div>
        </div>
    );
}

/** Phone: the same sections in a bottom sheet, with "Clear all" and "Show N results" always in reach. */
export function FilterSheet({open, onOpenChange, filters, onChange, activeCount, onClear, totalHits, loading, onShowResults}) {
    const {t} = useTranslation("search");
    return (
        <DialogPrimitive.Root open={open} onOpenChange={onOpenChange}>
            <DialogPrimitive.Portal>
                <DialogPrimitive.Overlay
                    className="fixed inset-0 z-50 bg-background/75 data-[state=open]:animate-in data-[state=open]:fade-in-0 motion-reduce:animate-none"/>
                <DialogPrimitive.Content aria-describedby={undefined}
                                         className="fixed inset-x-0 bottom-0 z-50 flex max-h-[88dvh] flex-col rounded-t-3xl glass-panel shadow-ticket duration-200 data-[state=open]:animate-in data-[state=open]:slide-in-from-bottom motion-reduce:animate-none">
                    <div className="mx-auto mt-2 h-1.5 w-10 rounded-full bg-muted-foreground/40" aria-hidden="true"/>
                    <div className="flex items-center gap-3 border-b border-border px-4 pb-2 pt-1">
                        <DialogPrimitive.Title className="flex-1 text-lg font-bold text-foreground">
                            {t("filters.title")}
                            {activeCount > 0 && <span className="ml-2 text-primary">({activeCount})</span>}
                        </DialogPrimitive.Title>
                        <DialogPrimitive.Close
                            className={cn("-mr-1 inline-flex h-11 w-11 cursor-pointer items-center justify-center rounded-full text-muted-foreground hover:bg-secondary hover:text-foreground", focusRing)}>
                            <X className="h-5 w-5" aria-hidden="true"/>
                            <span className="sr-only">{t("common:actions.close")}</span>
                        </DialogPrimitive.Close>
                    </div>
                    <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-4 py-4">
                        <FilterSections filters={filters} onChange={onChange} desktop={false}/>
                    </div>
                    <div className="flex gap-3 border-t border-border px-4 pt-3 pb-[max(0.75rem,env(safe-area-inset-bottom))]">
                        <button type="button" onClick={onClear} disabled={activeCount === 0}
                                className={cn("min-h-12 cursor-pointer rounded-xl px-4 text-sm font-semibold text-foreground hover:bg-secondary disabled:cursor-not-allowed disabled:opacity-40", focusRing)}>
                            {t("filters.clear")}
                        </button>
                        <button type="button" onClick={onShowResults}
                                className={cn("inline-flex min-h-12 flex-1 cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary px-4 text-sm font-semibold leading-tight text-primary-foreground shadow-ticket", focusRing)}>
                            {loading && <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true"/>}
                            {loading ? t("common:status.loading") : activeCount === 0 && totalHits === 0 ? t("common:actions.close")
                                : t("filters.showResults", {count: totalHits})}
                        </button>
                    </div>
                </DialogPrimitive.Content>
            </DialogPrimitive.Portal>
        </DialogPrimitive.Root>
    );
}

/** The active filters as removable chips, with "Clear all". */
export function ActiveFilterChips({filters, onChange, onClear}) {
    const {t} = useTranslation("search");
    const {genres, emotions, awarded, type} = filters;
    const items = [
        ...(type !== "all" ? [{key: "type", label: t(`filters.types.${type}`), remove: () => onChange({type: "all"})}] : []),
        ...genres.map((g) => ({key: `g-${g}`, label: t(`common:genres.${g}`, {defaultValue: g}),
            remove: () => onChange({genres: genres.filter((x) => x !== g)})})),
        ...emotions.map((m) => ({key: `m-${m}`, label: t(`common:moods.${m}`, {defaultValue: m}),
            remove: () => onChange({emotions: emotions.filter((x) => x !== m)})})),
        ...(awarded ? [{key: "awarded", label: t("filters.awardedChip"), remove: () => onChange({awarded: false})}] : []),
    ];
    if (items.length === 0) return null;
    return (
        <div id="active-filters" className="flex flex-wrap items-center gap-2" role="group" aria-label={t("filters.active")}>
            {items.map((item) => (
                <button key={item.key} type="button" onClick={item.remove}
                        aria-label={t("filters.remove", {label: item.label})}
                        className={cn("inline-flex min-h-11 max-w-full cursor-pointer items-center gap-1.5 rounded-full border border-primary/40 bg-primary/15 py-2 pl-4 pr-3 text-left text-sm font-medium leading-tight text-foreground hover:bg-primary/25", focusRing)}>
                    <span className="break-words">{item.label}</span>
                    <X className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true"/>
                </button>
            ))}
            <button type="button" onClick={onClear}
                    className={cn("min-h-11 cursor-pointer rounded-full px-3 text-sm font-semibold text-primary underline-offset-4 hover:underline", focusRing)}>
                {t("filters.clear")}
            </button>
        </div>
    );
}
