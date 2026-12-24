package android.net;

import android.os.Parcel;
import android.os.Parcelable;
import java.io.File;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Um endereço. Guarda-se tal como veio, sem o validar (como no Android): há fornecedores com endereços que o java.net.URI
 * recusa.
 */
public final class Uri implements Parcelable, Comparable<Uri> {
    public static final Uri EMPTY = new Uri("");
    public static final Parcelable.Creator<Uri> CREATOR = new Parcelable.Creator<>() {
        @Override
        public Uri createFromParcel(Parcel source) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Uri[] newArray(int size) {
            return new Uri[size];
        }
    };

    private final String text;
    private final String scheme;
    private final String authority;
    private final String path;
    private final String query;
    private final String fragment;

    private Uri(String text) {
        this.text = text;
        int hash = text.indexOf('#');
        String rest = hash < 0 ? text : text.substring(0, hash);
        fragment = hash < 0 ? null : text.substring(hash + 1);
        int colon = rest.indexOf(':');
        // "C:\\Vídeos\\…": uma só letra é um disco, e não um protocolo.
        scheme = colon <= 1 || rest.substring(0, colon).contains("/") ? null : rest.substring(0, colon);
        if (scheme != null) rest = rest.substring(colon + 1);
        if (rest.startsWith("//")) {
            int end = 2;
            while (end < rest.length() && "/?\\".indexOf(rest.charAt(end)) < 0) end++;
            authority = rest.substring(2, end);
            rest = rest.substring(end);
        } else {
            authority = null;
        }
        int mark = rest.indexOf('?');
        // "mailto:a@b": sem barra, não há caminho.
        boolean opaque = scheme != null && authority == null && !rest.startsWith("/");
        path = opaque ? null : mark < 0 ? rest : rest.substring(0, mark);
        query = opaque || mark < 0 ? null : rest.substring(mark + 1);
    }

    public static Uri parse(String text) {
        return new Uri(text);
    }

    public static Uri fromFile(File file) {
        return new Uri("file://" + encode(file.getAbsolutePath().replace('\\', '/').replaceFirst("^(?!/)", "/"), "/:"));
    }

    public static Uri fromParts(String scheme, String part, String fragment) {
        return new Uri(scheme + ":" + encode(part) + (fragment == null ? "" : "#" + encode(fragment)));
    }

    public static Uri withAppendedPath(Uri base, String segment) {
        return base.buildUpon().appendEncodedPath(segment).build();
    }

    public boolean isRelative() {
        return scheme == null;
    }

    public boolean isAbsolute() {
        return scheme != null;
    }

    public boolean isOpaque() {
        return path == null;
    }

    public boolean isHierarchical() {
        return path != null;
    }

    public String getScheme() {
        return scheme;
    }

    public String getEncodedAuthority() {
        return authority;
    }

    public String getAuthority() {
        return decode(authority);
    }

    public String getUserInfo() {
        int at = authority == null ? -1 : authority.lastIndexOf('@');
        return at < 0 ? null : decode(authority.substring(0, at));
    }

    public String getHost() {
        if (authority == null) return null;
        String host = authority.substring(authority.lastIndexOf('@') + 1);
        int colon = portColon(host);
        return decode(colon < 0 ? host : host.substring(0, colon));
    }

    public int getPort() {
        if (authority == null) return -1;
        String host = authority.substring(authority.lastIndexOf('@') + 1);
        int colon = portColon(host);
        try {
            return colon < 0 ? -1 : Integer.parseInt(host.substring(colon + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Os dois pontos da porta (os de um IPv6 estão dentro de parênteses retos). */
    private static int portColon(String host) {
        int colon = host.lastIndexOf(':');
        return colon < host.lastIndexOf(']') ? -1 : colon;
    }

    public String getEncodedPath() {
        return path;
    }

    public String getPath() {
        return decode(path);
    }

    public List<String> getPathSegments() {
        if (path == null) return List.of();
        ArrayList<String> all = new ArrayList<>();
        for (String s : path.split("/")) if (!s.isEmpty()) all.add(decode(s));
        return all;
    }

    public String getLastPathSegment() {
        List<String> all = getPathSegments();
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    public String getEncodedQuery() {
        return query;
    }

    public String getQuery() {
        return decode(query);
    }

    public String getFragment() {
        return decode(fragment);
    }

    public String getEncodedFragment() {
        return fragment;
    }

    public String getEncodedSchemeSpecificPart() {
        int from = scheme == null ? 0 : scheme.length() + 1;
        int hash = text.indexOf('#');
        return text.substring(from, hash < 0 ? text.length() : hash);
    }

    public String getSchemeSpecificPart() {
        return decode(getEncodedSchemeSpecificPart());
    }

    public Set<String> getQueryParameterNames() {
        if (query == null || query.isEmpty()) return Collections.emptySet();
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String part : query.split("&")) names.add(decode(part.split("=", 2)[0]));
        return names;
    }

    public List<String> getQueryParameters(String key) {
        ArrayList<String> all = new ArrayList<>();
        if (query == null) return all;
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if (decode(pair[0]).equals(key)) all.add(pair.length < 2 ? "" : decode(pair[1].replace('+', ' ')));
        }
        return all;
    }

    public String getQueryParameter(String key) {
        List<String> all = getQueryParameters(key);
        return all.isEmpty() ? null : all.get(0);
    }

    public Uri normalizeScheme() {
        return scheme == null ? this : new Uri(scheme.toLowerCase(java.util.Locale.ROOT) + text.substring(scheme.length()));
    }

    public Builder buildUpon() {
        return new Builder(this);
    }

    @Override
    public String toString() {
        return text;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Uri u && u.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public int compareTo(Uri other) {
        return text.compareTo(other.text);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel out, int flags) {}

    public static String encode(String text) {
        return encode(text, null);
    }

    public static String encode(String text, String allow) {
        if (text == null) return null;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            boolean plain = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "_-!.~'()*".indexOf(c) >= 0 || (allow != null && allow.indexOf(c) >= 0);
            if (plain) {
                out.append((char) c);
            } else {
                for (byte b : new String(Character.toChars(c)).getBytes(StandardCharsets.UTF_8)) out.append(String.format("%%%02X", b));
            }
        }
        return out.toString();
    }

    public static String decode(String text) {
        if (text == null || text.indexOf('%') < 0) return text;
        try {
            return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }

    /** Um endereço a mudar. */
    public static final class Builder {
        private String scheme;
        private String authority;
        private String path;
        private String query;
        private String fragment;

        public Builder() {}

        private Builder(Uri from) {
            scheme = from.scheme;
            authority = from.authority;
            path = from.path;
            query = from.query;
            fragment = from.fragment;
        }

        public Builder scheme(String scheme) {
            this.scheme = scheme;
            return this;
        }

        public Builder authority(String authority) {
            this.authority = encode(authority, "@:[]");
            return this;
        }

        public Builder encodedAuthority(String authority) {
            this.authority = authority;
            return this;
        }

        public Builder path(String path) {
            this.path = encode(path, "/");
            return this;
        }

        public Builder encodedPath(String path) {
            this.path = path;
            return this;
        }

        public Builder appendPath(String segment) {
            return appendEncodedPath(encode(segment));
        }

        public Builder appendEncodedPath(String segment) {
            String base = path == null ? "" : path;
            path = base.endsWith("/") ? base + segment : base + "/" + segment;
            return this;
        }

        public Builder encodedQuery(String query) {
            this.query = query;
            return this;
        }

        public Builder clearQuery() {
            query = null;
            return this;
        }

        public Builder appendQueryParameter(String key, String value) {
            String part = encode(key) + "=" + encode(value);
            query = query == null || query.isEmpty() ? part : query + "&" + part;
            return this;
        }

        public Builder fragment(String fragment) {
            this.fragment = encode(fragment);
            return this;
        }

        public Uri build() {
            StringBuilder out = new StringBuilder();
            if (scheme != null) out.append(scheme).append(':');
            if (authority != null) out.append("//").append(authority);
            if (path != null) out.append(authority != null && !path.isEmpty() && !path.startsWith("/") ? "/" : "").append(path);
            if (query != null) out.append('?').append(query);
            if (fragment != null) out.append('#').append(fragment);
            return new Uri(out.toString());
        }
    }
}
