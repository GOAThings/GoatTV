package android.net.nsd;

/** Procura aparelhos na rede de casa (as TVs com a GoatTV). */
public abstract class NsdManager {
    public static final int PROTOCOL_DNS_SD = 1;

    public interface DiscoveryListener {
        void onStartDiscoveryFailed(String type, int error);

        void onStopDiscoveryFailed(String type, int error);

        void onDiscoveryStarted(String type);

        void onDiscoveryStopped(String type);

        void onServiceFound(NsdServiceInfo info);

        void onServiceLost(NsdServiceInfo info);
    }

    public interface ResolveListener {
        void onResolveFailed(NsdServiceInfo info, int error);

        void onServiceResolved(NsdServiceInfo info);
    }

    public abstract void discoverServices(String type, int protocol, DiscoveryListener listener);

    public abstract void stopServiceDiscovery(DiscoveryListener listener);

    public abstract void resolveService(NsdServiceInfo info, ResolveListener listener);
}
