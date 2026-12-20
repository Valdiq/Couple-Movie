import {describe, expect, it} from 'vitest';
import {formatPrice, groupMonthlyPrice, ownedPlans} from './pricing';

describe('pricing', () => {
    it('prices a group by slots: 6 included, $4.99 per extra person', () => {
        expect(groupMonthlyPrice(6)).toBe(19.99);
        expect(groupMonthlyPrice(7)).toBe(24.98);
        expect(groupMonthlyPrice(10)).toBe(39.95);
    });

    it('formats USD in the current language', () => {
        expect(formatPrice(5.99, 'en')).toBe('$5.99');
        expect(formatPrice(5.99, 'de')).toMatch(/5,99/);
    });

    it('lists what the user has, never the old $15 plan', () => {
        expect(ownedPlans({subscriptionPlan: 'FREE', entitlements: {}})).toEqual([]);
        expect(ownedPlans({subscriptionPlan: 'SOLO'})).toEqual([{plan: 'solo', amount: 5.99}]);
        expect(ownedPlans({subscriptionPlan: 'DUO', entitlements: {groupPlanSlots: 8}})).toEqual([
            {plan: 'duo', amount: 9.99}, {plan: 'group', slots: 8, amount: 29.97}]);
        expect(ownedPlans({subscriptionPlan: 'FREE', entitlements: {trialActive: true, trialEndsAt: '2026-12-27T10:00:00'}}))
            .toEqual([{plan: 'duoTrial', endsAt: '2026-12-27T10:00:00'}]);
        expect(ownedPlans({subscriptionPlan: 'FREE', entitlements: {coveredByPartnerDuo: true}})).toEqual([{plan: 'partnerDuo'}]);
    });
});
