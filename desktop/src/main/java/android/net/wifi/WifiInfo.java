package android.net.wifi;

/** Ver WifiManager. */
public final class WifiInfo {
    private final int frequency;
    private final int rssi;

    public WifiInfo(int frequency, int rssi) {
        this.frequency = frequency;
        this.rssi = rssi;
    }

    /** Em MHz. */
    public int getFrequency() {
        return frequency;
    }

    /** Em dBm. */
    public int getRssi() {
        return rssi;
    }
}
