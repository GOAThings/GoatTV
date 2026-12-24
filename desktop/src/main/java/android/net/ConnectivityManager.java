package android.net;

/** Por onde o computador está ligado. */
public abstract class ConnectivityManager {
    public final Network getActiveNetwork() {
        return new Network();
    }

    public abstract NetworkCapabilities getNetworkCapabilities(Network network);
}
