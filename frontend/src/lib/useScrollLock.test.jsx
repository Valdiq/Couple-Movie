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

    it('lets a drag through only where something under the finger can scroll, and only while locked', () => {
        vi.spyOn(window, 'scrollTo').mockImplementation(() => {});
        const drag = (el, dy) => {
            const at = (y) => ({bubbles: true, cancelable: true, touches: [{clientX: 0, clientY: y}]});
            const fire = (type, y) => {
                const event = new Event(type, at(y));
                Object.defineProperty(event, 'touches', {value: at(y).touches});
                el.dispatchEvent(event);
                return event;
            };
            fire('touchstart', 100);
            return fire('touchmove', 100 + dy).defaultPrevented;
        };
        const {getByTestId, rerender} = render(<><Locker on/><header data-testid="header"/>
            <div data-testid="list" style={{overflowY: 'auto'}}/></>);
        const list = getByTestId('list');
        Object.defineProperties(list, {scrollHeight: {value: 500}, clientHeight: {value: 100}});

        expect(drag(getByTestId('header'), -30)).toBe(true);
        expect(drag(list, -30)).toBe(false);
        expect(drag(list, 30)).toBe(true); // already at the top
        rerender(<><Locker on={false}/><header data-testid="header"/></>);
        expect(drag(getByTestId('header'), -30)).toBe(false);
    });
});
