import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {useModalA11y} from './useModalA11y';

function Modal({onClose}) {
    const ref = useModalA11y(true, onClose);
    return (
        <div ref={ref} role="dialog" aria-label="Test">
            <button type="button">First</button>
            <button type="button">Last</button>
        </div>
    );
}

describe('useModalA11y', () => {
    it('focuses the first control, closes on Escape and wraps Tab', async () => {
        const onClose = vi.fn();
        render(<Modal onClose={onClose}/>);
        await waitFor(() => expect(screen.getByText('First')).toHaveFocus());

        screen.getByText('Last').focus();
        fireEvent.keyDown(document, {key: 'Tab'});
        expect(screen.getByText('First')).toHaveFocus();

        fireEvent.keyDown(document, {key: 'Tab', shiftKey: true});
        expect(screen.getByText('Last')).toHaveFocus();

        fireEvent.keyDown(document, {key: 'Escape'});
        expect(onClose).toHaveBeenCalledTimes(1);
    });
});
