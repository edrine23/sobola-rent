package com.sobolarent.identity.application;

import java.util.Set;

/** The signed-in user's own account: what the apps show and use to decide which screens to offer. */
public record MyProfile(AccountSummary account, Set<String> permissions, boolean mustChangePassword) {}
