package android.net;

/** Ver ConnectivityManager. */
public final class NetworkCapabilities {
    public static final int TRANSPORT_WIFI = 1;
    public static final int TRANSPORT_ETHERNET = 3;

    private final int transport;

    public NetworkCapabilities(int transport) {
        this.transport = transport;
    }

    public boolean hasTransport(int transport) {
        return this.transport == transport;
    }
}
