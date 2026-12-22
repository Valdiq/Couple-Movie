import React from 'react';
import {afterEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';

const auth = vi.hoisted(() => ({user: {id: 7}}));
vi.mock('@/lib/AuthContext', () => ({useAuthUser: () => auth.user}));

import PanelSection, {PanelGroup} from './PanelSection';
import SpaceTabs from './SpaceTabs';
import StatsHeader from './StatsHeader';
import Avatar from '@/components/ui/Avatar';

const phone = (matches) => {
    window.matchMedia = vi.fn((q) => ({matches: q.includes('max-width') ? matches : false, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {}}));
};
afterEach(() => {
    delete window.matchMedia;
    auth.user = {id: 7};
});

const panel = (props = {}) => (
    <PanelGroup>
        <PanelSection id="taste" titleId="taste-title" title="Taste match" summary="78%" {...props}>
            <p>Panel body</p>
        </PanelSection>
    </PanelGroup>
);

describe('PanelSection (R-18)', () => {
    it('starts open on wide screens and closed on phones', () => {
        phone(false);
        const {unmount} = render(panel());
        expect(screen.getByText('Panel body')).toBeInTheDocument();
        unmount();
        phone(true);
        render(panel());
        expect(screen.queryByText('Panel body')).not.toBeInTheDocument();
        const toggle = screen.getByRole('button', {name: /Taste match/});
        expect(toggle).toHaveAttribute('aria-expanded', 'false');
        expect(screen.getByText('78%')).toBeInTheDocument();
    });

    it('remembers the choice per user', () => {
        phone(true);
        const {unmount} = render(panel());
        fireEvent.click(screen.getByRole('button', {name: /Taste match/}));
        expect(screen.getByText('Panel body')).toBeInTheDocument();
        unmount();

        // Same user, new visit: still open. Another user on the same device: the phone default.
        const again = render(panel());
        expect(screen.getByText('Panel body')).toBeInTheDocument();
        again.unmount();
        auth.user = {id: 8};
        render(panel());
        expect(screen.queryByText('Panel body')).not.toBeInTheDocument();
    });

    it('opens on phones when it needs attention, unless the user closed it', () => {
        phone(true);
        const {unmount} = render(panel({attention: true}));
        expect(screen.getByText('Panel body')).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: /Taste match/}));
        unmount();
        render(panel({attention: true}));
        expect(screen.queryByText('Panel body')).not.toBeInTheDocument();
    });

    it('stays open on this visit after the attention is gone (a closed vote shows its result)', () => {
        phone(true);
        const {rerender} = render(panel({attention: true}));
        rerender(panel({attention: false}));
        expect(screen.getByText('Panel body')).toBeInTheDocument();
    });

    it('shows the header actions only while open', () => {
        phone(false);
        render(panel({actions: <button type="button">Plan a night</button>}));
        expect(screen.getByRole('button', {name: 'Plan a night'})).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: /Taste match/}));
        expect(screen.queryByRole('button', {name: 'Plan a night'})).not.toBeInTheDocument();
    });
});

describe('SpaceTabs (R-14, R-15)', () => {
    const tabs = [{key: 'a', label: 'All', count: 3}, {key: 'b', label: 'Watchlist', count: 2}, {key: 'c', label: 'Watched', count: 1}];

    it('is one tab bar: tabs do not wrap and the active one is selected', () => {
        const onChange = vi.fn();
        render(<SpaceTabs tabs={tabs} active="b" onChange={onChange} label="List"/>);
        const bar = screen.getByRole('tablist', {name: 'List'});
        expect(bar.className).toContain('overflow-x-auto');
        for (const tab of screen.getAllByRole('tab')) expect(tab.className).toContain('whitespace-nowrap');
        expect(screen.getByRole('tab', {name: /Watchlist/})).toHaveAttribute('aria-selected', 'true');
        fireEvent.click(screen.getByRole('tab', {name: /Watched/}));
        expect(onChange).toHaveBeenCalledWith('c');
        fireEvent.keyDown(bar, {key: 'ArrowLeft'});
        expect(onChange).toHaveBeenLastCalledWith('a');
    });
});

describe('StatsHeader (R-19) and Avatar (R-20)', () => {
    it('shows every number in its own tile', () => {
        render(<StatsHeader stats={[{label: 'Total', value: 27}, {label: 'Watched', value: 7}]}><p>Name</p></StatsHeader>);
        expect(screen.getByText('27').parentElement).toHaveTextContent('Total27');
        expect(screen.getByText('7').parentElement).toHaveTextContent('Watched7');
    });

    it('keeps a fixed, non-shrinking circle that the photo covers', () => {
        const {container} = render(<Avatar src="https://img.test/wide.jpg" className="h-12 w-12"/>);
        const box = container.firstChild;
        expect(box.className).toMatch(/rounded-full/);
        expect(box.className).toMatch(/shrink-0/);
        expect(box.className).toMatch(/aspect-square/);
        expect(box.querySelector('img').className).toMatch(/object-cover/);
    });

    it('shows the fallback without a photo', () => {
        render(<Avatar fallback="M" className="h-12 w-12"/>);
        expect(screen.getByText('M')).toBeInTheDocument();
    });
});
