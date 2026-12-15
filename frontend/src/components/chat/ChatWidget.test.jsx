import React from 'react';
import {describe, expect, it, vi, beforeEach} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';

const auth = vi.hoisted(() => ({current: {}}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth.current}));
const chat = vi.hoisted(() => ({stream: vi.fn(), confirmAction: vi.fn(), declineAction: vi.fn()}));
vi.mock('@/services/aiChatService', () => ({aiChatService: chat}));
vi.mock('@/entities/Movie', () => ({Movie: {getDetails: vi.fn()}}));
vi.mock('@/components/movie/MovieDetails', () => ({default: () => null}));

import ChatWidget from './ChatWidget';
import i18n from '@/i18n';

const send = (text) => {
    fireEvent.change(screen.getByLabelText('Message the AI chat'), {target: {value: text}});
    fireEvent.click(screen.getByRole('button', {name: 'Send'}));
};

describe('ChatWidget (AI chat v2)', () => {
    beforeEach(() => {
        sessionStorage.clear();
        vi.clearAllMocks();
    });

    it('is hidden when signed out', () => {
        auth.current = {isAuthenticated: false};
        render(<ChatWidget/>);
        expect(screen.queryByRole('button', {name: 'Open AI chat'})).not.toBeInTheDocument();
    });

    it('streams text, shows verified film cards and asks before adding to a list', async () => {
        auth.current = {isAuthenticated: true, user: {email: 'free@example.com', subscriptionPlan: 'FREE'}};
        chat.stream.mockImplementation(async ({onEvent}) => {
            onEvent({event: 'meta', data: {conversationId: 'c1'}});
            onEvent({event: 'token', data: {text: 'Try '}});
            onEvent({event: 'token', data: {text: '[Arrival](movie://tt2543164) tonight.'}});
            onEvent({event: 'card', data: {imdbId: 'tt2543164', title: 'Arrival', year: '2016', imdbRating: 7.9}});
            onEvent({event: 'action', data: {id: 'a1', imdbId: 'tt2543164', title: 'Arrival', list: 'favorites', label: 'your favourites'}});
            onEvent({event: 'done', data: {route: 'FILMS'}});
        });
        chat.confirmAction.mockResolvedValue({status: 'added', message: 'Added Arrival to your favourites.'});

        render(<ChatWidget/>);
        fireEvent.click(screen.getByRole('button', {name: 'Open AI chat'}));
        expect(screen.getByText('AI chat: decide together')).toBeInTheDocument();
        send('something with aliens');

        expect(await screen.findByText('Add', {exact: false})).toBeInTheDocument();
        expect(screen.getByRole('button', {name: 'Arrival'})).toBeInTheDocument();
        expect(screen.getByText('2016 · ⭐ 7.9')).toBeInTheDocument();
        expect(chat.stream).toHaveBeenCalledWith(expect.objectContaining({message: 'something with aliens', conversationId: null}));

        fireEvent.click(screen.getByRole('button', {name: 'Confirm'}));
        expect(await screen.findByText('Added Arrival to your favourites.')).toBeInTheDocument();
        expect(chat.confirmAction).toHaveBeenCalledWith('a1');

        // The next message continues the same conversation.
        chat.stream.mockResolvedValueOnce();
        send('and another?');
        await waitFor(() => expect(chat.stream).toHaveBeenLastCalledWith(expect.objectContaining({conversationId: 'c1'})));
    });

    it('follows the interface language and translates stream error codes (P5.2)', async () => {
        await i18n.changeLanguage('pl');
        await i18n.loadNamespaces(['chat', 'errors']);
        auth.current = {isAuthenticated: true, user: {email: 'pl@example.com', subscriptionPlan: 'FREE'}};
        chat.stream.mockImplementation(async ({onEvent}) => {
            onEvent({event: 'error', data: {code: 'AI_FAILED', message: 'The AI is unavailable right now.'}});
        });
        render(<ChatWidget/>);
        fireEvent.click(screen.getByRole('button', {name: 'Otwórz czat AI'}));
        expect(screen.getByText('Czat AI: wybierajcie razem')).toBeInTheDocument();
        fireEvent.change(screen.getByLabelText('Wiadomość do czatu AI'), {target: {value: 'cześć'}});
        fireEvent.click(screen.getByRole('button', {name: 'Wyślij'}));
        await waitFor(() => expect(chat.stream).toHaveBeenCalled());
        expect(await screen.findByText('AI jest teraz niedostępna. Spróbuj ponownie za chwilę.')).toBeInTheDocument();
        await i18n.changeLanguage('en');
    });

    it('shows the plan limit message from the server', async () => {
        auth.current = {isAuthenticated: true, user: {email: 'limit@example.com', subscriptionPlan: 'FREE'}};
        chat.stream.mockRejectedValue(Object.assign(new Error('You have used this week\'s free AI chat messages.'),
            {status: 403, code: 'LIMIT_EXCEEDED'}));
        render(<ChatWidget/>);
        fireEvent.click(screen.getByRole('button', {name: 'Open AI chat'}));
        send('hi');
        expect(await screen.findByText(/used this week's free AI chat messages/)).toBeInTheDocument();
    });
});
