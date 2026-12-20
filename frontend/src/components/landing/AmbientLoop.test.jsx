import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {render, screen} from '@testing-library/react';
import AmbientLoop, {AMBIENT_VIDEO, shouldPlayVideo} from './AmbientLoop';

const win = ({reduce = false, saveData = false} = {}) => ({
    matchMedia: vi.fn(() => ({matches: reduce})),
    navigator: {connection: {saveData}},
});

describe('AmbientLoop (design C, P5.4)', () => {
    it('ships without footage: the slot shows the original CSS scene only', () => {
        expect(AMBIENT_VIDEO).toBeNull();
        render(<AmbientLoop/>);
        const slot = screen.getByTestId('ambient-loop');
        expect(slot).toHaveAttribute('aria-hidden', 'true');
        expect(slot.querySelector('svg')).not.toBeNull();
        expect(slot.querySelector('video')).toBeNull();
    });

    it('plays a video only with motion allowed and no data saver', () => {
        expect(shouldPlayVideo('/media/a.mp4', win())).toBe(true);
        expect(shouldPlayVideo('/media/a.mp4', win({reduce: true}))).toBe(false);
        expect(shouldPlayVideo('/media/a.mp4', win({saveData: true}))).toBe(false);
        expect(shouldPlayVideo(null, win())).toBe(false);
    });

    it('renders a muted, inline, looping video when one is set and allowed', () => {
        window.matchMedia = vi.fn(() => ({matches: false}));
        render(<AmbientLoop videoSrc="/media/a.mp4"/>);
        const video = screen.getByTestId('ambient-loop').querySelector('video');
        expect(video).not.toBeNull();
        expect(video.muted).toBe(true);
        expect(video).toHaveAttribute('playsinline');
        expect(video.loop).toBe(true);
    });
});
