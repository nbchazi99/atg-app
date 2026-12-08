package com.atg.api.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserMembershipExpiryTest {

    @Test
    void expiresEachVipIndependently() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        User user = new User();
        user.setMembership(User.Membership.BOTH_VIP);
        user.setDerivVipExpiresAt(now.minusSeconds(1));
        user.setWeltradeVipExpiresAt(now.plusDays(2));

        assertFalse(user.hasMembership(User.Membership.DERIV_VIP, now));
        assertTrue(user.hasMembership(User.Membership.WELTRADE_VIP, now));
        assertEquals(User.Membership.WELTRADE_VIP, user.effectiveMembership(now));
    }

    @Test
    void extendingMembershipKeepsLaterExistingExpiry() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime currentExpiry = now.plusDays(10);
        User user = new User();
        user.setMembership(User.Membership.DERIV_VIP);
        user.setDerivVipExpiresAt(currentExpiry);

        user.grantMembershipUntil(User.Membership.DERIV_VIP, now.plusDays(5));

        assertEquals(currentExpiry, user.membershipExpiresAt(User.Membership.DERIV_VIP));
    }

    @Test
    void legacyMembershipWithoutExpiryRemainsGrandfathered() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        User user = new User();
        user.setMembership(User.Membership.DERIV_VIP);

        user.grantMembershipUntil(User.Membership.DERIV_VIP, now.plusDays(30));

        assertTrue(user.hasMembership(User.Membership.DERIV_VIP, now));
        assertNull(user.membershipExpiresAt(User.Membership.DERIV_VIP));
    }
}
