package com.atg.api.model;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

public class User {

    public enum Role { USER, ADMIN }
    public enum Membership { NONE, DERIV_VIP, WELTRADE_VIP, BOTH_VIP }

    private Long id;

    private String name;
    private String email;
    private String phone;
    private String passwordHash;
    private String avatarUrl;
    private String appAccountToken;

    private Role role = Role.USER;

    private Membership membership = Membership.NONE;
    private LocalDateTime derivVipExpiresAt;
    private LocalDateTime weltradeVipExpiresAt;

    private int points = 0;
    private int tokenVersion = 0;
    private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getAppAccountToken() { return appAccountToken; }
    public void setAppAccountToken(String appAccountToken) { this.appAccountToken = appAccountToken; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public Membership getMembership() { return effectiveMembership(LocalDateTime.now(ZoneOffset.UTC)); }
    public void setMembership(Membership membership) {
        this.membership = membership;
        if (membership == null || membership == Membership.NONE) {
            derivVipExpiresAt = null;
            weltradeVipExpiresAt = null;
            return;
        }
        derivVipExpiresAt = null;
        weltradeVipExpiresAt = null;
    }
    public LocalDateTime getDerivVipExpiresAt() { return derivVipExpiresAt; }
    public void setDerivVipExpiresAt(LocalDateTime derivVipExpiresAt) {
        this.derivVipExpiresAt = derivVipExpiresAt;
    }
    public LocalDateTime getWeltradeVipExpiresAt() { return weltradeVipExpiresAt; }
    public void setWeltradeVipExpiresAt(LocalDateTime weltradeVipExpiresAt) {
        this.weltradeVipExpiresAt = weltradeVipExpiresAt;
    }
    public boolean hasMembership(Membership required) {
        return hasMembership(required, LocalDateTime.now(ZoneOffset.UTC));
    }
    public boolean hasMembership(Membership required, LocalDateTime now) {
        if (required == null || now == null) return false;
        boolean deriv = includes(Membership.DERIV_VIP)
                && (derivVipExpiresAt == null || derivVipExpiresAt.isAfter(now));
        boolean weltrade = includes(Membership.WELTRADE_VIP)
                && (weltradeVipExpiresAt == null || weltradeVipExpiresAt.isAfter(now));
        return switch (required) {
            case DERIV_VIP -> deriv;
            case WELTRADE_VIP -> weltrade;
            case BOTH_VIP -> deriv && weltrade;
            case NONE -> false;
        };
    }
    public Membership effectiveMembership(LocalDateTime now) {
        boolean deriv = hasMembership(Membership.DERIV_VIP, now);
        boolean weltrade = hasMembership(Membership.WELTRADE_VIP, now);
        if (deriv && weltrade) return Membership.BOTH_VIP;
        if (deriv) return Membership.DERIV_VIP;
        if (weltrade) return Membership.WELTRADE_VIP;
        return Membership.NONE;
    }
    public void grantMembership(Membership granted) {
        if (granted != Membership.DERIV_VIP && granted != Membership.WELTRADE_VIP) {
            throw new IllegalArgumentException("Only a specific VIP membership can be granted");
        }
        addMembership(granted);
    }
    public void grantMembershipUntil(Membership granted, LocalDateTime expiresAt) {
        if (granted != Membership.DERIV_VIP && granted != Membership.WELTRADE_VIP) {
            throw new IllegalArgumentException("Only a specific VIP membership can be granted");
        }
        boolean alreadyPermanent = includes(granted) && expiryFor(granted) == null;
        addMembership(granted);
        if (alreadyPermanent) return;
        LocalDateTime currentExpiry = expiryFor(granted);
        LocalDateTime finalExpiry = currentExpiry != null && currentExpiry.isAfter(expiresAt)
                ? currentExpiry : expiresAt;
        setExpiryFor(granted, finalExpiry);
    }
    public LocalDateTime membershipExpiresAt(Membership type) {
        return expiryFor(type);
    }
    private boolean includes(Membership required) {
        return membership == required || membership == Membership.BOTH_VIP;
    }
    private LocalDateTime expiryFor(Membership type) {
        return switch (type) {
            case DERIV_VIP -> derivVipExpiresAt;
            case WELTRADE_VIP -> weltradeVipExpiresAt;
            default -> null;
        };
    }
    private void setExpiryFor(Membership type, LocalDateTime expiresAt) {
        if (type == Membership.DERIV_VIP) derivVipExpiresAt = expiresAt;
        else if (type == Membership.WELTRADE_VIP) weltradeVipExpiresAt = expiresAt;
    }
    private void addMembership(Membership granted) {
        if (membership == null || membership == Membership.NONE) {
            membership = granted;
        } else if (membership != granted && membership != Membership.BOTH_VIP) {
            membership = Membership.BOTH_VIP;
        }
    }
    public int getPoints() { return points; }
    public void setPoints(int points) { this.points = points; }
    public int getTokenVersion() { return tokenVersion; }
    public void setTokenVersion(int tokenVersion) { this.tokenVersion = tokenVersion; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
