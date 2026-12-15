import React from 'react';
import {describe, expect, it} from 'vitest';
import {render} from '@testing-library/react';
import home from '@/pages/Home.jsx?raw';
import EmojiIcon, {EMOJI_ICONS} from './EmojiIcon';

describe('EmojiIcon', () => {
    it('renders a bundled SVG, never a remote image', () => {
        const {container} = render(<EmojiIcon emoji="💕"/>);
        expect(container.querySelector('svg')).not.toBeNull();
        expect(container.querySelector('img')).toBeNull();
    });

    it('has an icon for every mood on the Home page', () => {
        const moods = [...home.matchAll(/emoji: "([^"]+)"/g)].map(m => m[1]);
        expect(moods.length).toBeGreaterThan(0);
        for (const emoji of moods) expect(EMOJI_ICONS).toHaveProperty([emoji]);
    });

    it('falls back to text for an unknown emoji without a network request', () => {
        const {container} = render(<EmojiIcon emoji="🦄"/>);
        expect(container.textContent).toBe('🦄');
        expect(container.querySelector('img')).toBeNull();
    });
});
