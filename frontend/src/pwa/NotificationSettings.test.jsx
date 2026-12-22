import React from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';

const api = vi.hoisted(() => ({get: vi.fn(), put: vi.fn(), post: vi.fn()}));
vi.mock('@/api/axios', () => ({default: api}));

import NotificationSettings from './NotificationSettings';

const PREFS = {liveMatch: true, sessionJoined: true, inviteAccepted: true, partnerLinked: true, sealedRatings: true, groupVotes: true, movieNights: true, wrapped: true, emailMovieNights: true};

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
    return pushManager;
}

describe('NotificationSettings (F-05)', () => {
    beforeEach(() => {
        vi.clearAllMocks();
        api.get.mockImplementation((url) => Promise.resolve({data: url === '/push/config'
            ? {enabled: true, publicKey: 'BAEC_-8'} : PREFS}));
        api.post.mockResolvedValue({});
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        delete navigator.serviceWorker;
    });

    it('asks for permission only after the button is clicked, then registers this browser', async () => {
        const pushManager = browserWithPush();
        render(<NotificationSettings/>);
        const button = await screen.findByRole('button', {name: 'Turn on notifications'});
        expect(Notification.requestPermission).not.toHaveBeenCalled();

        fireEvent.click(button);
        await screen.findByText('Notifications are on for this device.');
        expect(Notification.requestPermission).toHaveBeenCalledTimes(1);
        expect(pushManager.subscribe).toHaveBeenCalledWith(expect.objectContaining({userVisibleOnly: true}));
        expect(api.post).toHaveBeenCalledWith('/push/subscribe',
            {endpoint: 'https://fcm.googleapis.com/fcm/send/x', keys: {p256dh: 'p', auth: 'a'}, lang: 'en'});
    });

    it('saves a category change', async () => {
        browserWithPush();
        api.put.mockResolvedValue({data: {...PREFS, liveMatch: false}});
        render(<NotificationSettings/>);
        const box = await screen.findByRole('checkbox', {name: 'We match on a film in a live session'});
        fireEvent.click(box);
        await waitFor(() => expect(api.put).toHaveBeenCalledWith('/push/preferences', {liveMatch: false}));
        await waitFor(() => expect(box).not.toBeChecked());
    });

    it('saves the movie-night email setting, also where push is not available (R-27)', async () => {
        api.put.mockResolvedValue({data: {...PREFS, emailMovieNights: false}});
        render(<NotificationSettings/>);
        const box = await screen.findByRole('checkbox', {name: /Email me about movie nights/});
        expect(box).toBeChecked();
        fireEvent.click(box);
        await waitFor(() => expect(api.put).toHaveBeenCalledWith('/push/preferences', {emailMovieNights: false}));
        await waitFor(() => expect(box).not.toBeChecked());
    });

    it('says so when the server has push turned off', async () => {
        browserWithPush();
        api.get.mockImplementation((url) => Promise.resolve({data: url === '/push/config' ? {enabled: false} : PREFS}));
        render(<NotificationSettings/>);
        await screen.findByText('Notifications are not available right now.');
        expect(screen.queryByRole('button', {name: 'Turn on notifications'})).toBeNull();
    });

    it('explains a browser without push', async () => {
        render(<NotificationSettings/>);
        await screen.findByText(/can't show notifications/);
    });
});
