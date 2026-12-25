package com.aitriage;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

public class MutableClock extends Clock {

    private volatile Instant instant;
    private final ZoneId zone;

    public MutableClock(LocalDateTime time, ZoneId zone) {
        this.zone = zone;
        set(time);
    }

    public void set(LocalDateTime time) {
        this.instant = time.atZone(zone).toInstant();
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        MutableClock copy = new MutableClock(LocalDateTime.ofInstant(instant, zone), zone);
        return copy;
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
