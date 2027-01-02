package com.alice.toast;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class UpdatePolicy {
    public static final class Source {
        final String name;
        final String url;
        final boolean allowRedirect;

        Source(String name, String url, boolean allowRedirect) {
            this.name = name;
            this.url = url;
            this.allowRedirect = allowRedirect;
        }
    }

    private static final Pattern MIRROR_PREFIX = Pattern.compile("^https://[a-z0-9.-]+/$");
    private static final Pattern SAFE_ID = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,63}$");
    private static final Pattern NUMERIC_LABEL = Pattern.compile("^(?:0[xX][0-9a-fA-F]+|[0-9]+)$");

    static boolean due(boolean automatic,int pending,int installed,long last,long now) {
        return (automatic || pending>=installed) && (last==0 || now<last || now-last>=86400000L);
    }

    static boolean notify(int installed,int latest,boolean automatic,int pending,int shown) {
        return latest>installed && latest>shown && (automatic || pending>=installed);
    }

    private static String requireSafeId(String id) {
        if (id == null || !SAFE_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid app id");
        }
        return id;
    }

    static boolean valid(String id,String pkg,String actualId,String actualPackage,String version,
                         String file,String url,int code) {
        if (id == null || pkg == null || actualId == null || actualPackage == null
                || version == null || file == null || url == null) {
            return false;
        }
        if (!SAFE_ID.matcher(id).matches()) {
            return false;
        }
        return id.equals(actualId) && pkg.equals(actualPackage) && code>0
            && version.matches("[0-9]+\\.[0-9]+\\.[0-9]+")
            && file.matches("[a-zA-Z0-9_][a-zA-Z0-9_.-]*\\.apk")
            && url.equals(endpoint(id)+version+"/"+file);
    }

    static boolean validMetadata(long size, String hash) {
        return size > 0 && size <= Integer.MAX_VALUE && hash != null && hash.matches("[0-9a-f]{64}");
    }

    static String endpoint(String id) {
        return "https://download.tusi.cc/apps/"+requireSafeId(id)+"/android/";
    }

    static String downloadPageUrl(String id) {
        return "https://tusi.cc/download/" + requireSafeId(id);
    }

    static List<String> manifestEndpoints(String id) {
        String safe = requireSafeId(id);
        return Collections.unmodifiableList(Arrays.asList(
            "https://download.tusi.cc/apps/" + safe + "/android/latest.json",
            "https://tusi.cc/apps/" + safe + "/android/latest.json"
        ));
    }

    private static String normalizeHost(String rawHost) {
        if (rawHost == null) return "";
        String host = rawHost.trim().toLowerCase(Locale.ROOT);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        return host;
    }

    private static int[] parseFlexibleIpv4(String[] labels) {
        if (labels.length == 0 || labels.length > 4) return null;
        long[] values = new long[labels.length];
        for (int i = 0; i < labels.length; i++) {
            String part = labels[i];
            if (part.isEmpty() || !NUMERIC_LABEL.matcher(part).matches()) return null;
            long v;
            try {
                if (part.startsWith("0x") || part.startsWith("0X")) {
                    v = Long.parseLong(part.substring(2), 16);
                } else if (part.length() > 1 && part.startsWith("0")) {
                    v = Long.parseLong(part.substring(1), 8);
                } else {
                    v = Long.parseLong(part, 10);
                }
            } catch (NumberFormatException e) {
                return null;
            }
            if (v < 0L) return null;
            values[i] = v;
        }
        for (int i = 0; i < values.length - 1; i++) {
            if (values[i] > 255L) return null;
        }
        long last = values[values.length - 1];
        long maxLast = values.length == 1 ? 0xFFFFFFFFL
            : values.length == 2 ? 0x00FFFFFFL
            : values.length == 3 ? 0x0000FFFFL : 0xFFL;
        if (last > maxLast) return null;
        long full;
        if (values.length == 1) {
            full = last;
        } else if (values.length == 2) {
            full = (values[0] << 24) | last;
        } else if (values.length == 3) {
            full = (values[0] << 24) | (values[1] << 16) | last;
        } else {
            full = (values[0] << 24) | (values[1] << 16) | (values[2] << 8) | last;
        }
        return new int[] {
            (int) ((full >>> 24) & 0xFF),
            (int) ((full >>> 16) & 0xFF),
            (int) ((full >>> 8) & 0xFF),
            (int) (full & 0xFF)
        };
    }

    private static boolean isBlockedIpv4Bytes(int[] octets) {
        int a = octets[0], b = octets[1], c = octets[2];
        return a == 0 || a == 10
            || (a == 100 && b >= 64 && b <= 127)
            || a == 127
            || (a == 169 && b == 254)
            || (a == 172 && b >= 16 && b <= 31)
            || (a == 192 && b == 0 && c == 0)
            || (a == 192 && b == 168)
            || (a == 198 && b >= 18 && b <= 19)
            || a >= 224;
    }

    private static boolean appendIpv6Groups(String[] parts, List<Byte> target, boolean allowIpv4Tail) {
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.isEmpty()) return false;
            if (p.indexOf('.') >= 0) {
                if (!allowIpv4Tail || i != parts.length - 1) return false;
                String[] v4Parts = p.split("\\.", -1);
                if (v4Parts.length != 4) return false;
                int[] v4 = parseFlexibleIpv4(v4Parts);
                if (v4 == null) return false;
                for (int oct : v4) target.add((byte) oct);
            } else {
                if (p.length() > 4) return false;
                int val;
                try {
                    val = Integer.parseInt(p, 16);
                } catch (NumberFormatException e) {
                    return false;
                }
                if (val < 0 || val > 0xFFFF) return false;
                target.add((byte) ((val >>> 8) & 0xFF));
                target.add((byte) (val & 0xFF));
            }
        }
        return true;
    }

    private static byte[] parseIpv6Literal(String host) {
        String[] halves = host.split("::", -1);
        if (halves.length > 2) return null;
        String[] leftParts = halves[0].isEmpty() ? new String[0] : halves[0].split(":", -1);
        String[] rightParts = (halves.length == 2 && !halves[1].isEmpty()) ? halves[1].split(":", -1) : new String[0];
        if (halves.length == 1 && leftParts.length == 0) return null;

        List<Byte> leftBytes = new ArrayList<>(16);
        List<Byte> rightBytes = new ArrayList<>(16);
        if (!appendIpv6Groups(leftParts, leftBytes, halves.length == 1)) return null;
        if (!appendIpv6Groups(rightParts, rightBytes, halves.length == 2)) return null;

        if (halves.length == 1) {
            if (leftBytes.size() != 16) return null;
            byte[] out = new byte[16];
            for (int i = 0; i < 16; i++) out[i] = leftBytes.get(i);
            return out;
        }
        int zeros = 16 - leftBytes.size() - rightBytes.size();
        if (zeros < 2) return null;
        byte[] out = new byte[16];
        for (int i = 0; i < leftBytes.size(); i++) out[i] = leftBytes.get(i);
        for (int i = 0; i < rightBytes.size(); i++) out[leftBytes.size() + zeros + i] = rightBytes.get(i);
        return out;
    }

    private static boolean isBlockedIpv6Bytes(byte[] b) {
        int u0 = b[0] & 0xFF, u1 = b[1] & 0xFF, u2 = b[2] & 0xFF, u3 = b[3] & 0xFF;
        int u4 = b[4] & 0xFF, u5 = b[5] & 0xFF, u10 = b[10] & 0xFF, u11 = b[11] & 0xFF;
        boolean zeroPrefix12 = true;
        for (int i = 0; i < 12; i++) {
            if (b[i] != 0) {
                zeroPrefix12 = false;
                break;
            }
        }
        if (zeroPrefix12) return true; // ::, ::1, IPv4-compatible
        boolean zeroPrefix10 = true;
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                zeroPrefix10 = false;
                break;
            }
        }
        if (zeroPrefix10 && u10 == 0xFF && u11 == 0xFF) return true; // ::ffff:0:0/96
        if (u0 == 0x00 && u1 == 0x64 && u2 == 0xFF && u3 == 0x9B) {
            boolean nat64Zero = true;
            for (int i = 4; i < 12; i++) {
                if (b[i] != 0) {
                    nat64Zero = false;
                    break;
                }
            }
            if (nat64Zero || (u4 == 0x00 && u5 == 0x01)) return true;
        }
        if (u0 == 0xFF) return true;
        if ((u0 & 0xFE) == 0xFC) return true;
        if (u0 == 0xFE && (u1 & 0xC0) == 0x80) return true;
        if (u0 == 0xFE && (u1 & 0xC0) == 0xC0) return true;
        if (u0 == 0x20 && u1 == 0x02) return true;
        if (u0 == 0x20 && u1 == 0x01 && u2 == 0x00 && u3 == 0x00) return true;
        return false;
    }

    static boolean isBlockedHost(String rawHost) {
        if (rawHost == null || rawHost.trim().isEmpty()) return true;
        String host = normalizeHost(rawHost);
        if (host.isEmpty()) return true;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c <= ' ' || c == '%' || c == '/' || c == '\\' || c == '@' || c == 0x7f || (c >= 0x80 && c <= 0x9f)) {
                return true;
            }
        }
        if (host.equals("localhost") || host.endsWith(".localhost")
                || host.endsWith(".local") || host.endsWith(".internal")) {
            return true;
        }
        if (host.indexOf(':') >= 0) {
            byte[] ipv6 = parseIpv6Literal(host);
            return ipv6 == null || isBlockedIpv6Bytes(ipv6);
        }
        String[] parts = host.split("\\.", -1);
        int[] ipv4 = parseFlexibleIpv4(parts);
        if (ipv4 != null) {
            return isBlockedIpv4Bytes(ipv4);
        }
        String lastLabel = parts[parts.length - 1];
        if (lastLabel.isEmpty() || NUMERIC_LABEL.matcher(lastLabel).matches()) {
            return true;
        }
        return false;
    }

    static boolean validMirrorPrefix(String prefix) {
        if (prefix == null || !MIRROR_PREFIX.matcher(prefix).matches()) return false;
        try {
            URI uri = URI.create(prefix);
            return "https".equals(uri.getScheme())
                && uri.getHost() != null
                && !uri.getHost().isEmpty()
                && !isBlockedHost(uri.getHost())
                && uri.getRawUserInfo() == null
                && uri.getPort() == -1
                && "/".equals(uri.getRawPath())
                && uri.getRawQuery() == null
                && uri.getRawFragment() == null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static String resolveSafeRedirect(String currentUrl, String location, boolean allowLocalHttp) {
        return resolveSafeRedirect(currentUrl, location, allowLocalHttp, null);
    }

    static String resolveSafeRedirect(
            String currentUrl, String location, boolean allowLocalHttp, Set<String> allowedDomains) {
        if (currentUrl == null || location == null || location.trim().isEmpty()) return null;
        try {
            URI base = URI.create(currentUrl.trim());
            URI target = base.resolve(location.trim());
            String scheme = target.getScheme();
            String host = target.getHost();
            if (scheme == null || host == null || host.isEmpty() || target.getRawUserInfo() != null) {
                return null;
            }
            String normHost = normalizeHost(host);
            if ("https".equalsIgnoreCase(scheme)) {
                int port = target.getPort();
                if (port != -1 && port != 443) return null;
                if (isBlockedHost(host)) return null;
                if (allowedDomains != null && !allowedDomains.isEmpty()) {
                    boolean matched = false;
                    for (String rawDomain : allowedDomains) {
                        String d = normalizeHost(rawDomain);
                        if (!d.isEmpty() && (normHost.equals(d) || normHost.endsWith("." + d))) {
                            matched = true;
                            break;
                        }
                    }
                    if (!matched) return null;
                }
                return target.toString();
            }
            if (allowLocalHttp && "http".equalsIgnoreCase(scheme) && "127.0.0.1".equals(normHost)) {
                return target.toString();
            }
            return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
