// Shrinks an uploaded avatar to a small JPEG data URL. The backend accepts inline images only up to
// about 150 KB (IMP-03, T-10); a 256 px JPEG is typically 15-40 KB.
export async function resizeImageToDataUrl(file, maxSize = 256, quality = 0.85) {
    const url = URL.createObjectURL(file);
    try {
        const img = await new Promise((resolve, reject) => {
            const image = new Image();
            image.onload = () => resolve(image);
            image.onerror = () => reject(new Error('Could not read image'));
            image.src = url;
        });
        const scale = Math.min(1, maxSize / Math.max(img.width, img.height));
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(1, Math.round(img.width * scale));
        canvas.height = Math.max(1, Math.round(img.height * scale));
        canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height);
        return canvas.toDataURL('image/jpeg', quality);
    } finally {
        URL.revokeObjectURL(url);
    }
}
