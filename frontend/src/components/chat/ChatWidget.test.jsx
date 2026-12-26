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
import {Movie} from '@/entities/Movie';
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
        auth.current = {isAuthenticated: true, user: {email: 'free@example.com', subscriptionPlan: 'FREE'}, noteAdded: vi.fn()};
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
        expect(auth.current.noteAdded).toHaveBeenCalledWith('favorites', 'tt2543164');

        // The next message continues the same conversation.
        chat.stream.mockResolvedValueOnce();
        send('and another?');
        await waitFor(() => expect(chat.stream).toHaveBeenLastCalledWith(expect.objectContaining({conversationId: 'c1'})));
    });

    it('keeps film links inside their bullet points and sentences, and opens no outside links', async () => {
        auth.current = {isAuthenticated: true, user: {email: 'free@example.com', subscriptionPlan: 'FREE'}, noteAdded: vi.fn()};
        chat.stream.mockImplementation(async ({onEvent}) => {
            onEvent({event: 'token', data: {text: 'Two ideas:\n\n* **[Arrival](movie://tt2543164)**: quiet aliens.\n* [Up](movie://tt1049413)\n  * A flying house.\n\n'}});
            onEvent({event: 'token', data: {text: 'I would pick [Up](movie://tt1049413) or [this](https://example.com).'}});
            onEvent({event: 'done', data: {route: 'FILMS'}});
        });

        render(<ChatWidget/>);
        fireEvent.click(screen.getByRole('button', {name: 'Open AI chat'}));
        send('two films');

        const arrival = await screen.findByRole('button', {name: 'Arrival'});
        const items = screen.getAllByRole('listitem').map((li) => li.textContent);
        expect(items[0]).toBe('•Arrival: quiet aliens.');
        expect(items[1]).toMatch(/^•Up\s*•A flying house\.\s*$/);
        expect(items).toHaveLength(3);
        expect(screen.getByText(/^I would pick/)).toHaveTextContent('I would pick Up or this.');
        expect(screen.queryByRole('link')).not.toBeInTheDocument();

        fireEvent.click(arrival);
        await waitFor(() => expect(Movie.getDetails).toHaveBeenCalledWith('tt2543164'));
        fireEvent.keyDown(screen.getAllByRole('button', {name: 'Up'})[0], {key: 'Enter'});
        await waitFor(() => expect(Movie.getDetails).toHaveBeenCalledWith('tt1049413'));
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
        expect(screen.queryByRole('button', {name: 'Try again'})).not.toBeInTheDocument();
    });

    it('says when an answer is cut off and retries the same question once (R-24)', async () => {
        auth.current = {isAuthenticated: true, user: {email: 'cut@example.com', subscriptionPlan: 'SOLO'}};
        chat.stream.mockImplementationOnce(async ({onEvent}) => {
            onEvent({event: 'meta', data: {conversationId: 'c9'}});
        });
        render(<ChatWidget/>);
        fireEvent.click(screen.getByRole('button', {name: 'Open AI chat'}));
        send('a thriller');
        await waitFor(() => expect(screen.getByText('The answer was cut off. Please try again.')).toBeInTheDocument());

        chat.stream.mockImplementationOnce(async ({onEvent}) => {
            onEvent({event: 'token', data: {text: 'Try Heat.'}});
            onEvent({event: 'done', data: {route: 'FILMS'}});
        });
        fireEvent.click(await screen.findByRole('button', {name: 'Try again'}));
        await waitFor(() => expect(screen.getByText('Try Heat.')).toBeInTheDocument());
        expect(screen.queryByText('The answer was cut off. Please try again.')).not.toBeInTheDocument();
        expect(screen.getAllByText('a thriller')).toHaveLength(1);
        expect(chat.stream).toHaveBeenLastCalledWith(expect.objectContaining({message: 'a thriller', conversationId: 'c9'}));
        expect(screen.queryByRole('button', {name: 'Try again'})).not.toBeInTheDocument();
    });

    it('shows a plain reason with Retry for a busy AI and none for the daily budget', async () => {
        auth.current = {isAuthenticated: true, user: {email: 'busy@example.com', subscriptionPlan: 'SOLO'}};
        chat.stream.mockImplementationOnce(async ({onEvent}) => {
            onEvent({event: 'error', data: {code: 'AI_BUSY', message: 'busy'}});
        });
        render(<ChatWidget/>);
        fireEvent.click(screen.getByRole('button', {name: 'Open AI chat'}));
        send('films');

        await waitFor(() => expect(screen.getByText('The AI is very busy right now. Please try again in a minute.')).toBeInTheDocument());

        chat.stream.mockImplementationOnce(async ({onEvent}) => {
            onEvent({event: 'error', data: {code: 'AI_BUDGET_EXCEEDED', message: 'budget'}});
        });
        fireEvent.click(await screen.findByRole('button', {name: 'Try again'}));

        await waitFor(() => expect(screen.getByText(/today's AI allowance for everyone is used up/)).toBeInTheDocument());
        expect(screen.queryByRole('button', {name: 'Try again'})).not.toBeInTheDocument();
    });
});
