import axios from 'axios';

/**
 * Repeated clicks: while a change is still on its way to the server, the very same change again gets the first one's
 * answer instead of being sent twice. Only the newest change counts, so "add, remove, add" still sends all three.
 * Reading, uploads and requests that can be stopped are left alone.
 */
export function shareRepeats(adapter) {
    let newest = null;
    return (config) => {
        const send = () => axios.getAdapter(adapter)(config);
        const {data} = config;
        if (config.method === 'get' || config.signal || (data && typeof data !== 'string')) return send();
        const key = JSON.stringify([config.method, axios.getUri(config), data, config.headers?.Authorization]);
        if (newest?.key === key) return newest.answer.then((response) => ({...response}));
        const entry = {key, answer: send()};
        newest = entry;
        const done = () => {
            if (newest === entry) newest = null;
        };
        entry.answer.then(done, done);
        return entry.answer;
    };
}
