package tv.nature.home;

/** One unacknowledged pulse at a time. Elapsed time includes suspend, uptime does not. */
final class ExitWatch {
    interface Listener { void change(String state,long delay); }
    private final Listener listener;
    private long started=-1,suspendDelta;
    private int level;

    ExitWatch(Listener listener) {this.listener=listener;}

    void reset() {started=-1;level=0;}

    boolean pulse(long uptime,long elapsed,boolean allowed) {
        if (!allowed) {reset();return false;}
        if (started>=0 && Math.abs(elapsed-uptime-suspendDelta)>250) reset();
        if (started>=0) {
            check(uptime-started);
            return false;
        }
        started=uptime;
        suspendDelta=elapsed-uptime;
        return true;
    }

    void acknowledge(long uptime,long elapsed,boolean allowed) {
        if (allowed && started>=0 && Math.abs(elapsed-uptime-suspendDelta)<=250) {
            long delay=uptime-started;
            check(delay);
            if (level>0) listener.change("recovered",delay);
        }
        reset();
    }

    private void check(long delay) {
        if (delay>=2000 && level==0) {level=1;listener.change("warning",delay);}
        if (delay>=5000 && level==1) {level=2;listener.change("extended",delay);}
    }
}
