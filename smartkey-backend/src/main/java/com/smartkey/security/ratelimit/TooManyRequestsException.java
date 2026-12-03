package com.smartkey.security.ratelimit;

public class TooManyRequestsException extends RuntimeException {

    private final long retryAfterSeconds;
    private final boolean firstInWindow;

    public TooManyRequestsException(long retryAfterSeconds, boolean firstInWindow) {
        super("request limit exceeded; retry later");
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
        this.firstInWindow = firstInWindow;
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    //true only for the first refused request of a window, so a caller can alert once per episode
    public boolean firstInWindow() {
        return firstInWindow;
    }
}
