import {describe, expect, it, vi} from 'vitest';
import {render} from '@testing-library/react';
import {useScrollLock} from './useScrollLock';

function Locker({on}) {
    useScrollLock(on);
    return null;
}

describe('useScrollLock (R-03)', () => {
    it('pins the body while active, shares one lock between nested users and restores the scroll position', () => {
        const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => {});
        Object.defineProperty(window, 'scrollY', {configurable: true, value: 420});

        const outer = render(<Locker on/>);
        expect(document.body.style.position).toBe('fixed');
        expect(document.body.style.top).toBe('-420px');
        expect(document.documentElement.style.overflow).toBe('hidden');

        const inner = render(<Locker on/>);
        inner.unmount();
        expect(document.body.style.position).toBe('fixed');

        outer.rerender(<Locker on={false}/>);
        expect(document.body.style.position).toBe('');
        expect(document.body.style.top).toBe('');
        expect(document.documentElement.style.overflow).toBe('');
        expect(scrollTo).toHaveBeenCalledWith({top: 420, left: 0, behavior: 'instant'});
        Object.defineProperty(window, 'scrollY', {configurable: true, value: 0});
    });

    it('does nothing while inactive', () => {
        render(<Locker on={false}/>);
        expect(document.body.style.position).toBe('');
    });
});
