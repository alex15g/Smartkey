package com.smartkey.auth.service;

import java.util.UUID;

public record AccountActionEmailRequested(UUID messageId, String recipient, AccountActionPurpose purpose,
                                         String actionUrl) {
}
