// F-08: draws one Wrapped card as a 1080x1920 PNG in the browser (canvas). Nothing is uploaded and no external
// image is drawn (posters would taint the canvas and leak a third-party request): just the card's text, the
// names the user chose to show, and the app name.

export const WIDTH = 1080;
export const HEIGHT = 1920;

/** Splits text into lines that fit maxWidth, breaking at spaces (or inside a word that is too long). */
export function wrapText(ctx, text, maxWidth) {
    const words = String(text || '').split(/\s+/).filter(Boolean);
    const lines = [];
    let line = '';
    for (const word of words) {
        const candidate = line ? `${line} ${word}` : word;
        if (ctx.measureText(candidate).width <= maxWidth) {
            line = candidate;
            continue;
        }
        if (line) lines.push(line);
        let rest = word;
        while (ctx.measureText(rest).width > maxWidth && rest.length > 1) {
            let cut = rest.length - 1;
            while (cut > 1 && ctx.measureText(rest.slice(0, cut)).width > maxWidth) cut--;
            lines.push(rest.slice(0, cut));
            rest = rest.slice(cut);
        }
        line = rest;
    }
    if (line) lines.push(line);
    return lines;
}

function token(name, fallback) {
    if (typeof document === 'undefined') return fallback;
    const v = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
    return v ? `hsl(${v.split(/\s+/).join(', ')})` : fallback;
}

const FONT = "'Nunito Variable', system-ui, -apple-system, 'Segoe UI', sans-serif";
const DISPLAY = "'Podkova Variable', Georgia, serif";

/** Draws {title, big, caption, lines} and resolves to a PNG Blob. */
export function renderCardImage(model, {footer = 'CoupleMovie', canvas = document.createElement('canvas')} = {}) {
    canvas.width = WIDTH;
    canvas.height = HEIGHT;
    const ctx = canvas.getContext('2d');
    if (!ctx) return Promise.reject(new Error('Canvas is not supported'));
    const bg = ctx.createLinearGradient(0, 0, 0, HEIGHT);
    bg.addColorStop(0, token('--background', '#121b3d'));
    bg.addColorStop(1, token('--card', '#560f2f'));
    ctx.fillStyle = bg;
    ctx.fillRect(0, 0, WIDTH, HEIGHT);
    // String lights across the top: y = 40..130 along a sagging wire.
    const lamp = token('--lamp', '#ffd18a');
    ctx.strokeStyle = token('--night', '#0b1130');
    ctx.lineWidth = 6;
    ctx.beginPath();
    ctx.moveTo(0, 40);
    ctx.quadraticCurveTo(WIDTH / 2, 220, WIDTH, 40);
    ctx.stroke();
    ctx.fillStyle = lamp;
    for (let i = 0; i < 9; i++) {
        const u = (i + 0.5) / 9;
        const [x, by] = [u * WIDTH, 40 + 360 * u * (1 - u) + 22];
        for (const [r, alpha] of [[30, 0.25], [15, 1]]) {
            ctx.globalAlpha = alpha;
            ctx.beginPath();
            ctx.arc(x, by, r, 0, Math.PI * 2);
            ctx.fill();
        }
    }

    const left = 96;
    const max = WIDTH - left * 2;
    let y = 320;
    ctx.textBaseline = 'alphabetic';
    ctx.fillStyle = token('--primary-text', '#a9e2ff');
    ctx.font = `600 48px ${FONT}`;
    for (const l of wrapText(ctx, model.title, max)) {
        ctx.fillText(l, left, y);
        y += 64;
    }
    y += 80;
    ctx.fillStyle = token('--foreground', '#fff3ea');
    const bigSize = model.big && model.big.length <= 6 ? 220 : 104;
    ctx.font = `700 ${bigSize}px ${DISPLAY}`;
    for (const l of wrapText(ctx, model.big, max).slice(0, 4)) {
        y += bigSize;
        ctx.fillText(l, left, y);
    }
    y += 70;
    ctx.font = `500 46px ${FONT}`;
    ctx.fillStyle = token('--muted-foreground', '#e0c6d6');
    for (const l of wrapText(ctx, model.caption, max)) {
        ctx.fillText(l, left, y);
        y += 62;
    }
    y += 50;
    ctx.fillStyle = token('--foreground', '#fff3ea');
    ctx.font = `500 50px ${FONT}`;
    for (const line of model.lines || []) {
        for (const l of wrapText(ctx, line, max)) {
            if (y > HEIGHT - 220) break;
            ctx.fillText(l, left, y);
            y += 70;
        }
        y += 14;
    }
    ctx.fillStyle = token('--accent', '#ff8fa6');
    ctx.font = `700 60px ${DISPLAY}`;
    ctx.fillText(footer, left, HEIGHT - 120);
    return new Promise((resolve, reject) => canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('No image'))), 'image/png'));
}

/** Shares the PNG with the system share sheet where files can be shared, otherwise downloads it. */
export async function shareOrDownload(blob, filename) {
    const file = typeof File !== 'undefined' ? new File([blob], filename, {type: 'image/png'}) : null;
    if (file && navigator.canShare?.({files: [file]}) && navigator.share) {
        try {
            await navigator.share({files: [file]});
            return 'shared';
        } catch (e) {
            if (e?.name === 'AbortError') return 'cancelled';
        }
    }
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    return 'downloaded';
}
