package android.net.nsd;

import java.net.InetAddress;
import java.util.Map;

/** Um aparelho encontrado: o nome, o endereço e o que diz de si. */
public final class NsdServiceInfo {
    private String serviceName;
    private String serviceType;
    private InetAddress host;
    private int port;
    private Map<String, byte[]> attributes = Map.of();

    public String getServiceName() {
        return serviceName;
    }

    public void setServiceName(String name) {
        serviceName = name;
    }

    public String getServiceType() {
        return serviceType;
    }

    public void setServiceType(String type) {
        serviceType = type;
    }

    public InetAddress getHost() {
        return host;
    }

    public void setHost(InetAddress host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public Map<String, byte[]> getAttributes() {
        return attributes;
    }

    public void setAttributes(Map<String, byte[]> attributes) {
        this.attributes = attributes;
    }
}
