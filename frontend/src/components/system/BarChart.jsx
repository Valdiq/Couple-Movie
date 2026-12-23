import React, {useState} from 'react';
import {useTranslation} from 'react-i18next';

/**
 * Stacked columns over time with one readout (pointer, touch or arrow keys) and the same numbers as a table.
 *
 * @param title  what is plotted; names the chart and its table
 * @param series [{key, label, color}] from the bottom of the stack up
 * @param rows   [{id, label, values: {[key]: number}}] oldest first
 * @param format shows one value
 */
export default function BarChart({title, series, rows, format}) {
    const {t} = useTranslation('system');
    const [active, setActive] = useState(null);
    const total = (row) => series.reduce((sum, s) => sum + (row.values[s.key] || 0), 0);
    const max = Math.max(...rows.map(total), 0);
    const last = rows.length - 1;
    const row = active == null ? null : rows[active];

    const point = (e) => {
        const box = e.currentTarget.getBoundingClientRect();
        const index = Math.floor(((e.clientX - box.left) / box.width) * rows.length);
        setActive(Math.min(last, Math.max(0, index)));
    };
    const step = (e) => {
        const move = {ArrowLeft: -1, ArrowRight: 1}[e.key];
        if (!move) return;
        e.preventDefault();
        setActive((i) => Math.min(last, Math.max(0, (i ?? last + (move < 0 ? 1 : 0)) + move)));
    };

    return (
        <figure className="min-w-0">
            <figcaption className="mb-2 flex flex-wrap items-center justify-between gap-x-4 gap-y-1 text-xs text-muted-foreground">
                <span className="font-medium text-foreground">{title}</span>
                {series.length > 1 && (
                    <span className="flex flex-wrap gap-x-3 gap-y-1">
                        {series.map((s) => (
                            <span key={s.key} className="flex items-center gap-1.5">
                                <span className="h-2.5 w-2.5 rounded-sm" style={{background: s.color}} aria-hidden="true"/>{s.label}
                            </span>
                        ))}
                    </span>
                )}
            </figcaption>
            {/* The readout has its own line, so it never covers a bar and nothing jumps. */}
            <p className="mb-1 min-h-8 text-xs leading-4 text-muted-foreground sm:min-h-4" aria-live="polite">
                {row ? (
                    <>
                        {row.label}{': '}
                        {series.map((s, i) => (
                            <span key={s.key}>
                                {i > 0 && ' · '}<strong className="font-semibold tabular-nums text-foreground">{format(row.values[s.key] || 0)}</strong>
                                {series.length > 1 && ` ${s.label}`}
                            </span>
                        ))}
                    </>
                ) : t('chart.max', {value: format(max)})}
            </p>
            <div role="img" tabIndex={0} aria-label={t('chart.label', {title, value: format(max)})}
                 className="flex h-28 cursor-crosshair touch-pan-y items-end border-b border-border focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                 onPointerMove={point} onPointerDown={point} onKeyDown={step}
                 onPointerLeave={(e) => e.pointerType === 'mouse' && setActive(null)} onBlur={() => setActive(null)}>
                {rows.map((r, i) => (
                    <div key={r.id} className={`flex h-full flex-1 flex-col-reverse items-center gap-0.5 px-px transition-opacity ${active == null || active === i ? '' : 'opacity-50'}`}>
                        {series.filter((s) => r.values[s.key] > 0).map((s, n, shown) => (
                            <div key={s.key} data-bar={s.key} className={`w-full max-w-6 shrink-0 ${n === shown.length - 1 ? 'rounded-t' : ''}`}
                                 style={{background: s.color, height: `max(2px, calc(${(r.values[s.key] / max) * 100}% - ${n ? 2 : 0}px))`}}/>
                        ))}
                    </div>
                ))}
            </div>
            <div className="mt-1 flex justify-between text-[11px] text-muted-foreground" aria-hidden="true">
                <span>{rows[0]?.label}</span><span>{rows[last]?.label}</span>
            </div>
            <details className="mt-1 text-xs text-muted-foreground">
                <summary className="inline-flex min-h-8 cursor-pointer items-center underline-offset-2 hover:underline">{t('chart.table')}</summary>
                <div className="max-h-56 overflow-auto">
                    <table className="w-full text-left tabular-nums">
                        <caption className="sr-only">{title}</caption>
                        <thead><tr><th scope="col" className="py-1 pr-3 font-medium">{t('chart.time')}</th>
                            {series.map((s) => <th key={s.key} scope="col" className="py-1 pr-3 text-right font-medium">{s.label}</th>)}</tr></thead>
                        <tbody>{[...rows].reverse().map((r) => (
                            <tr key={r.id} className="border-t border-border"><th scope="row" className="py-1 pr-3 font-normal">{r.label}</th>
                                {series.map((s) => <td key={s.key} className="py-1 pr-3 text-right text-foreground">{format(r.values[s.key] || 0)}</td>)}</tr>
                        ))}</tbody>
                    </table>
                </div>
            </details>
        </figure>
    );
}
