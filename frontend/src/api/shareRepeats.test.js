import {beforeEach, describe, expect, it, vi} from 'vitest';
import axios from 'axios';
import {shareRepeats} from './shareRepeats';

const sent = [];
const answer = (i, body = {}) => sent[i].resolve({status: 200, headers: {}, config: sent[i].config, data: JSON.stringify(body)});
const flush = () => vi.waitFor(() => expect(sent.length).toBeGreaterThan(0));
const api = axios.create({baseURL: 'http://api', adapter: shareRepeats((config) =>
    new Promise((resolve, reject) => sent.push({config, resolve, reject})))});

describe('shareRepeats', () => {
    beforeEach(() => {
        sent.length = 0;
    });

    it('sends five quick presses once and answers all of them', async () => {
        const presses = Array.from({length: 5}, () => api.post('/subscription/checkout', {plan: 'DUO'}));
        await flush();
        answer(0, {url: 'pay'});
        for (const {data} of await Promise.all(presses)) expect(data).toEqual({url: 'pay'});
        expect(sent).toHaveLength(1);
    });

    it('sends again after an answer or an error', async () => {
        const first = api.post('/nights', {day: 1});
        await flush();
        sent[0].reject(new Error('offline'));
        await expect(first).rejects.toThrow('offline');
        const second = api.post('/nights', {day: 1});
        await vi.waitFor(() => expect(sent).toHaveLength(2));
        answer(1);
        await second;
    });

    it('keeps different changes, "add, remove, add" and reading apart', async () => {
        const all = [api.post('/favorites', {id: 1}), api.delete('/favorites/1'), api.post('/favorites', {id: 1}),
            api.post('/favorites', {id: 2}), api.get('/favorites'), api.get('/favorites')];
        await vi.waitFor(() => expect(sent).toHaveLength(6));
        sent.forEach((_, i) => answer(i));
        await Promise.all(all);
    });
});
