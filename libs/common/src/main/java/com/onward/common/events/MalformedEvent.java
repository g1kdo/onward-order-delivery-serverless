package com.onward.common.events;

/** A message that can never succeed, however often it is retried. It is parked, not retried. */
public final class MalformedEvent extends RuntimeException {

    public MalformedEvent(String reason) {
        super(reason, null, false, false);
    }
}
