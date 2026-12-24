// F-08: draws one Wrapped story as a 1080x1920 PNG in the browser (canvas). Nothing is uploaded and no external
// image is drawn (posters would taint the canvas and leak a third-party request): just the story's drawing and text,
// the names the user chose to show, and the app name.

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

const PICTURE_HEIGHT = 970;

/** The story's own drawing (an inline SVG without outside images) as an image, or null when it can't be read. */
function pictureImage(svg) {
    if (!svg) return Promise.resolve(null);
    const copy = svg.cloneNode(true);
    copy.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
    copy.setAttribute('viewBox', '-50 -20 490 440');
    copy.setAttribute('width', String(WIDTH));
    copy.setAttribute('height', String(PICTURE_HEIGHT));
    return new Promise((resolve) => {
        const img = new Image();
        img.onload = () => resolve(img);
        img.onerror = () => resolve(null);
        img.src = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(new XMLSerializer().serializeToString(copy))}`;
    });
}

/**
 * Draws {title, big, caption, lines} under the story's picture, in its colours, and resolves to a PNG Blob.
 * Film posters are left out: the picture has a blank ticket in their place.
 */
export async function renderCardImage(model, {footer = 'CoupleMovie', theme, picture, canvas = document.createElement('canvas')} = {}) {
    canvas.width = WIDTH;
    canvas.height = HEIGHT;
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('Canvas is not supported');
    const {bg = token('--background', '#121b3d'), ink = token('--foreground', '#fff3ea'), soft = ink} = theme || {};
    ctx.fillStyle = bg;
    ctx.fillRect(0, 0, WIDTH, HEIGHT);
    const image = await pictureImage(picture);
    if (image) ctx.drawImage(image, 0, 40, WIDTH, PICTURE_HEIGHT);

    const left = 96;
    const max = WIDTH - left * 2;
    let y = 1100;
    ctx.fillStyle = bg;
    ctx.fillRect(0, y - 70, WIDTH, HEIGHT);
    ctx.textBaseline = 'alphabetic';
    ctx.fillStyle = ink;
    ctx.font = `700 52px ${FONT}`;
    for (const l of wrapText(ctx, model.title, max).slice(0, 2)) {
        ctx.fillText(l, left, y);
        y += 62;
    }
    const bigSize = !model.big || model.big.length <= 6 ? 190 : model.big.length <= 16 ? 120 : 84;
    ctx.font = `800 ${bigSize}px ${DISPLAY}`;
    y -= 30;
    for (const l of wrapText(ctx, model.big, max).slice(0, 3)) {
        y += bigSize * 0.95;
        ctx.fillText(l, left, y);
    }
    y += 88;
    ctx.font = `600 44px ${FONT}`;
    ctx.fillStyle = soft;
    for (const l of wrapText(ctx, model.caption, max).slice(0, 2)) {
        ctx.fillText(l, left, y);
        y += 56;
    }
    y += 24;
    ctx.fillStyle = ink;
    ctx.font = `600 44px ${FONT}`;
    const lines = model.lines || [];
    // A whole group's lines (one per person) go in two columns, as on screen.
    const columns = lines.length > 4;
    if (columns) {
        ctx.font = `600 38px ${FONT}`;
        const rows = Math.ceil(lines.length / 2);
        lines.forEach((line, i) => {
            const fits = wrapText(ctx, line, max / 2 - 24)[0];
            ctx.fillText(fits, left + (i < rows ? 0 : max / 2), y + (i % rows) * 52);
        });
    }
    for (const line of columns ? [] : lines) {
        for (const l of wrapText(ctx, line, max)) {
            if (y > HEIGHT - 190) break;
            ctx.fillText(l, left, y);
            y += 60;
        }
    }
    ctx.font = `700 52px ${DISPLAY}`;
    ctx.fillText(footer, left, HEIGHT - 90);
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
