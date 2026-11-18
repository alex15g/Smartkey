package com.smartkey.owner;

import java.util.List;

public record OwnerNotificationPage(List<OwnerNotificationView> items, long unreadCount) {
}
