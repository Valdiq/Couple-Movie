import {describe, expect, it} from 'vitest';
import {createSseParser} from './sse';

describe('createSseParser', () => {
    it('parses events split across chunks', () => {
        const events = [];
        const parser = createSseParser((e) => events.push(e));
        parser.push('event:meta\ndata:{"conversationId":"c1"}\n\nevent:tok');
        parser.push('en\ndata:{"text":"Hi\\nthere"}\n\n');
        parser.push('event:done\r\ndata:{"route":"FILMS"}');
        parser.flush();
        expect(events).toEqual([
            {event: 'meta', data: {conversationId: 'c1'}},
            {event: 'token', data: {text: 'Hi\nthere'}},
            {event: 'done', data: {route: 'FILMS'}},
        ]);
    });

    it('keeps non-JSON data as text and skips empty blocks', () => {
        const events = [];
        const parser = createSseParser((e) => events.push(e));
        parser.push(': comment\n\ndata: plain\n\n');
        parser.flush();
        expect(events).toEqual([{event: 'message', data: 'plain'}]);
    });
});
