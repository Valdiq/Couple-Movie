import React from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';

const api = vi.hoisted(() => ({get: vi.fn(), put: vi.fn(), post: vi.fn()}));
vi.mock('@/api/axios', () => ({default: api}));

import NightNotifyPrompt, {PROMPT_DISMISS_KEY} from './NightNotifyPrompt';

const UA = navigator.userAgent;

function browserWithPush({permission = 'default', subscription = null} = {}) {
    const pushManager = {
        getSubscription: vi.fn().mockResolvedValue(subscription),
        subscribe: vi.fn().mockResolvedValue({endpoint: 'https://fcm.googleapis.com/fcm/send/x', options: {},
            toJSON: () => ({endpoint: 'https://fcm.googleapis.com/fcm/send/x', keys: {p256dh: 'p', auth: 'a'}})}),
    };
    const registration = {pushManager};
    vi.stubGlobal('Notification', {permission, requestPermission: vi.fn().mockResolvedValue('granted')});
    vi.stubGlobal('PushManager', function PushManager() {});
    Object.defineProperty(navigator, 'serviceWorker', {configurable: true, value: {
        ready: Promise.resolve(registration), getRegistration: vi.fn().mockResolvedValue(registration),
    }});
}

function userAgent(ua) {
    Object.defineProperty(navigator, 'userAgent', {configurable: true, value: ua});
}

describe('NightNotifyPrompt (R-27)', () => {
    beforeEach(() => {
        vi.clearAllMocks();
        localStorage.clear();
        api.get.mockResolvedValue({data: {enabled: true, publicKey: 'BAEC_-8'}});
        api.post.mockResolvedValue({});
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        delete navigator.serviceWorker;
        userAgent(UA);
    });

    it('offers to turn notifications on, asking permission only on the click', async () => {
        browserWithPush();
        render(<NightNotifyPrompt/>);
        const button = await screen.findByRole('button', {name: 'Turn on notifications'});
        expect(screen.getByText(/plans, changes or cancels a movie night/)).toBeInTheDocument();
        expect(Notification.requestPermission).not.toHaveBeenCalled();
        fireEvent.click(button);
        await screen.findByText('Notifications are on for this device.');
        expect(api.post).toHaveBeenCalledWith('/push/subscribe', expect.objectContaining({lang: 'en'}));
    });

    it('shows nothing when this device already gets notifications', async () => {
        browserWithPush({permission: 'granted', subscription: {endpoint: 'x'}});
        const {container} = render(<NightNotifyPrompt/>);
        await waitFor(() => expect(api.get).toHaveBeenCalled());
        await new Promise((r) => setTimeout(r, 20));
        expect(container).toBeEmptyDOMElement();
    });

    it('stays hidden for 30 days after it is dismissed', async () => {
        browserWithPush();
        const first = render(<NightNotifyPrompt/>);
        fireEvent.click(await screen.findByRole('button', {name: 'Hide this tip'}));
        await waitFor(() => expect(screen.queryByRole('button', {name: 'Turn on notifications'})).toBeNull());
        expect(Number(localStorage.getItem(PROMPT_DISMISS_KEY))).toBeGreaterThan(0);
        first.unmount();
        api.get.mockClear();
        render(<NightNotifyPrompt/>);
        await new Promise((r) => setTimeout(r, 20));
        expect(screen.queryByRole('button', {name: 'Turn on notifications'})).toBeNull();
        expect(api.get).not.toHaveBeenCalled();
    });

    it('tells iPhone Safari users to install the app first', async () => {
        userAgent('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1');
        render(<NightNotifyPrompt/>);
        await screen.findByText(/Add to Home Screen/);
        expect(screen.queryByRole('button', {name: 'Turn on notifications'})).toBeNull();
    });
});
