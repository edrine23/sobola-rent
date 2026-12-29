package com.sobolarent.identity.application;

import com.sobolarent.files.FileLinks;
import java.util.Set;

/**
 * The signed-in user's own account: what the apps show and use to decide which screens to offer.
 *
 * @param photo links to the profile photo; null when there is none
 */
public record MyProfile(AccountSummary account, Set<String> permissions, boolean mustChangePassword, FileLinks photo) {}
