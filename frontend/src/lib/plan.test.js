import {describe, expect, it} from 'vitest';
import {hasOwnPaidPlan, meUpgraded, planLabel} from './plan';

describe('plan helpers', () => {
    it('treats a missing entitlements object as free', () => {
        expect(meUpgraded({subscriptionPlan: 'FREE'})).toBe(false);
        expect(planLabel(null)).toBe('Free');
    });

    it('shows a partner covered by Duo as Duo without owning the plan', () => {
        const covered = {subscriptionPlan: 'FREE', entitlements: {plan: 'FREE', coveredByPartnerDuo: true, me: {upgraded: true}}};
        expect(meUpgraded(covered)).toBe(true);
        expect(planLabel(covered)).toBe('Duo');
        expect(hasOwnPaidPlan(covered)).toBe(false);
    });

    it('labels Solo payers', () => {
        const solo = {subscriptionPlan: 'SOLO', entitlements: {plan: 'SOLO', me: {upgraded: true}}};
        expect(planLabel(solo)).toBe('Solo');
        expect(hasOwnPaidPlan(solo)).toBe(true);
    });
});
