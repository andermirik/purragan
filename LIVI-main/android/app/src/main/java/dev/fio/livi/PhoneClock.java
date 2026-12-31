package dev.fio.livi;

import dev.univ.nyanui.PhoneTime;

// Bluetooth identification may precede projection. The tunnel can repeat the
// sample. Keep the two callbacks on the activity thread and publish once.
final class PhoneClock {
    interface Sink { void send(long seconds, int offset, long received); }

    private boolean connected, sent;
    private long seconds, received = -1;
    private int offset;

    void sample(long seconds, int offset, long received, long now, Sink sink) {
        if (sent || received < this.received || PhoneTime.unix(seconds) < 0) return;
        this.seconds = seconds;
        this.offset = offset;
        this.received = received;
        if (connected) publish(now, sink);
    }

    void projection(boolean active, long now, Sink sink) {
        connected = active;
        sent = false;
        if (active) publish(now, sink);
        else received = -1;
    }

    private void publish(long now, Sink sink) {
        sent = PhoneTime.fresh(received, now);
        if (sent) sink.send(seconds, offset, received);
        else sink.send(0, Integer.MIN_VALUE, -1);
    }
}
