// IMP-16: a small Server-Sent Events parser for fetch() streams (EventSource cannot POST or send a token).
// Feed it decoded text as it arrives; it calls onEvent({event, data}) for every complete event, with data parsed
// as JSON when possible.
export function createSseParser(onEvent) {
    let buffer = '';

    const emit = (block) => {
        let event = 'message';
        const data = [];
        for (const line of block.split(/\r?\n/)) {
            if (line.startsWith('event:')) event = line.slice(6).trim();
            else if (line.startsWith('data:')) data.push(line.slice(5).replace(/^ /, ''));
        }
        if (data.length === 0) return;
        const raw = data.join('\n');
        let parsed = raw;
        try {
            parsed = JSON.parse(raw);
        } catch {
            // Not JSON: hand over the text as it is.
        }
        onEvent({event, data: parsed});
    };

    return {
        push(text) {
            buffer += text;
            const blocks = buffer.split(/\r?\n\r?\n/);
            buffer = blocks.pop();
            blocks.forEach(emit);
        },
        flush() {
            if (buffer.trim()) emit(buffer);
            buffer = '';
        },
    };
}
