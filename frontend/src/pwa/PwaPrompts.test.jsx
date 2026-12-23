import React from 'react';
import {act, fireEvent, render, screen} from '@testing-library/react';
import {describe, expect, it, vi} from 'vitest';
import {DISMISS_KEY} from './install';

const sw = vi.hoisted(() => ({listener: null, applyUpdate: vi.fn()}));
vi.mock('@/pwa/register', () => ({
    onUpdateWaiting: (fn) => {
        sw.listener = fn;
        return () => {};
    },
    applyUpdate: sw.applyUpdate,
}));

import PwaPrompts from './PwaPrompts';

function installEvent(outcome = 'dismissed') {
    const event = new Event('beforeinstallprompt', {cancelable: true});
    event.prompt = vi.fn();
    event.userChoice = Promise.resolve({outcome});
    return event;
}

describe('PwaPrompts (F-05)', () => {
    it('offers install when the browser allows it, and "Not now" hides it for later visits', async () => {
        render(<PwaPrompts/>);
        expect(screen.queryByText('Install CoupleMovie')).toBeNull();
        const event = installEvent();
        act(() => window.dispatchEvent(event));
        expect(event.defaultPrevented).toBe(true);

        fireEvent.click(await screen.findByRole('button', {name: 'Install'}));
        expect(event.prompt).toHaveBeenCalled();
        await vi.waitFor(() => expect(localStorage.getItem(DISMISS_KEY)).not.toBeNull());
    });

    it('waits while the page holds it back, then offers install on the next page', async () => {
        const {rerender} = render(<PwaPrompts offerInstall={false}/>);
        act(() => window.dispatchEvent(installEvent()));
        expect(screen.queryByText('Install CoupleMovie')).toBeNull();
        rerender(<PwaPrompts/>);
        expect(await screen.findByText('Install CoupleMovie')).toBeInTheDocument();
    });

    it('stays hidden after a recent "Not now"', () => {
        localStorage.setItem(DISMISS_KEY, String(Date.now()));
        render(<PwaPrompts/>);
        act(() => window.dispatchEvent(installEvent()));
        expect(screen.queryByText('Install CoupleMovie')).toBeNull();
    });

    it('reloads into a new version only when the user agrees', async () => {
        render(<PwaPrompts/>);
        act(() => sw.listener(true));
        expect(sw.applyUpdate).not.toHaveBeenCalled();
        fireEvent.click(await screen.findByRole('button', {name: 'Reload'}));
        expect(sw.applyUpdate).toHaveBeenCalledTimes(1);
    });
});
