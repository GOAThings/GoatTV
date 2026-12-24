package android.net.wifi;

/** O Wi-Fi do computador: a força e a banda da ligação. */
public abstract class WifiManager {
    public abstract WifiInfo getConnectionInfo();

    /** O Windows não precisa que se peça o multicast. */
    public final MulticastLock createMulticastLock(String name) {
        return new MulticastLock();
    }

    public static final class MulticastLock {
        public void setReferenceCounted(boolean counted) {}

        public void acquire() {}

        public void release() {}
    }
}
