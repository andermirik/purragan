package dev.fio.livi;

// Called on the activity thread. Idle, a planned restart and normal disconnect are not failures.
final class ConnectionState {
    private int protocol;
    private boolean waitingForVideo;
    private String failure;

    void cancelAttempt() {
        waitingForVideo=false;
        failure=null;
    }

    void projection(int next, boolean visible, boolean service) {
        if (next != protocol) {
            failure=next==0 && waitingForVideo && !service ? "video" : null;
            waitingForVideo=next==1 && !service;
            protocol=next;
        }
        if (visible || service) cancelAttempt();
    }

    void bluetooth(boolean ready, boolean service) {
        if (!ready && !service && protocol==0) failure="bluetooth";
        else if ("bluetooth".equals(failure)) failure=null;
    }

    String takeFailure(boolean foreground) {
        if (!foreground) return null;
        String reason=failure;
        failure=null;
        return reason;
    }
}
