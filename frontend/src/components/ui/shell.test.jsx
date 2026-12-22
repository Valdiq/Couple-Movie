import React, {useState} from 'react';
import {describe, expect, it} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {Dialog, DialogContent, DialogDescription, DialogTitle} from './dialog';
import {Toaster} from './toaster';
import LanguageSwitcher from './LanguageSwitcher';

function PlanDialog() {
    const [open, setOpen] = useState(false);
    return (
        <>
            <button type="button" onClick={() => setOpen(true)}>Plan a night</button>
            <Dialog open={open} onOpenChange={setOpen}>
                <DialogContent>
                    <DialogTitle>Plan</DialogTitle>
                    <DialogDescription>Pick a date</DialogDescription>
                    <label htmlFor="d">Date</label><input id="d" type="date"/>
                    <label htmlFor="w">Who</label><select id="w"><option>Me</option></select>
                </DialogContent>
            </Dialog>
        </>
    );
}

describe('mobile shell (Batch A)', () => {
    it('R-05: opening a dialog focuses the dialog, not its first field (no picker opens by itself)', async () => {
        render(<PlanDialog/>);
        fireEvent.click(screen.getByText('Plan a night'));
        const dialog = await screen.findByRole('dialog');
        await waitFor(() => expect(dialog).toHaveFocus());
        expect(screen.getByLabelText('Date')).not.toHaveFocus();
        expect(screen.getByLabelText('Who')).not.toHaveFocus();
    });

    it('R-01: the toast containers never swallow taps on the header and keep clear of the status bar', () => {
        const {container} = render(<Toaster/>);
        const boxes = container.querySelectorAll('.fixed');
        expect(boxes.length).toBeGreaterThan(0);
        boxes.forEach((box) => {
            expect(box.className).toContain('pointer-events-none');
            expect(box.className).toContain('env(safe-area-inset-top)');
        });
    });

    it('R-06: the language picker is the styled, labelled Select', () => {
        render(<LanguageSwitcher id="lang"/>);
        const trigger = screen.getByLabelText('Language');
        expect(trigger.tagName).toBe('BUTTON');
        expect(trigger).toHaveAttribute('role', 'combobox');
        expect(trigger).toHaveTextContent('English');
    });
});
