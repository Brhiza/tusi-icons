package com.alice.toast;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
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

    static boolean due(boolean automatic,int pending,int installed,long last,long now) {
        return (automatic || pending>=installed) && (last==0 || now<last || now-last>=86400000L);
    }

    static boolean notify(int installed,int latest,boolean automatic,int pending,int shown) {
        return latest>installed && latest>shown && (automatic || pending>=installed);
    }

    static boolean valid(String id,String pkg,String actualId,String actualPackage,String version,
                         String file,String url,int code) {
        return id.equals(actualId) && pkg.equals(actualPackage) && code>0
            && version.matches("[0-9]+\\.[0-9]+\\.[0-9]+")
            && file.matches("[a-zA-Z0-9_][a-zA-Z0-9_.-]*\\.apk")
            && url.equals(endpoint(id)+version+"/"+file);
    }

    static boolean validMetadata(long size, String hash) {
        return size > 0 && size <= Integer.MAX_VALUE && hash != null && hash.matches("[0-9a-f]{64}");
    }

    static String endpoint(String id) {
        return "https://download.tusi.cc/apps/"+id+"/android/";
    }

    static String downloadPageUrl(String id) {
        return "https://tusi.cc/download/" + id;
    }

    static List<String> manifestEndpoints(String id) {
        return Collections.unmodifiableList(Arrays.asList(
            "https://download.tusi.cc/apps/" + id + "/android/latest.json",
            "https://tusi.cc/apps/" + id + "/android/latest.json"
        ));
    }

    private static boolean isBlockedHost(String rawHost) {
        if (rawHost == null || rawHost.isEmpty()) return true;
        String host = rawHost.toLowerCase(Locale.ROOT);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.equals("localhost") || host.endsWith(".localhost") || host.endsWith(".local")) {
            return true;
        }
        if (host.equals("::1") || host.equals("0:0:0:0:0:0:0:1") || host.equals("::")) {
            return true;
        }
        if (host.indexOf(':') >= 0) {
            return host.startsWith("fc") || host.startsWith("fd")
                || host.startsWith("fe8") || host.startsWith("fe9")
                || host.startsWith("fea") || host.startsWith("feb");
        }
        String[] parts = host.split("\\.", -1);
        if (parts.length == 4) {
            int[] octets = new int[4];
            boolean allNum = true;
            for (int i = 0; i < 4; i++) {
                if (parts[i].isEmpty() || parts[i].length() > 3) {
                    allNum = false;
                    break;
                }
                for (int j = 0; j < parts[i].length(); j++) {
                    char c = parts[i].charAt(j);
                    if (c < '0' || c > '9') {
                        allNum = false;
                        break;
                    }
                }
                if (!allNum) break;
                octets[i] = Integer.parseInt(parts[i]);
                if (octets[i] > 255) {
                    allNum = false;
                    break;
                }
            }
            if (allNum) {
                int a = octets[0], b = octets[1];
                if (a == 0 || a == 10 || a == 127) return true;
                if (a == 169 && b == 254) return true;
                if (a == 172 && b >= 16 && b <= 31) return true;
                if (a == 192 && b == 168) return true;
            }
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
        if (location == null || location.trim().isEmpty()) return null;
        try {
            URI base = URI.create(currentUrl);
            URI target = base.resolve(location.trim());
            String scheme = target.getScheme();
            String host = target.getHost();
            if (scheme == null || host == null || host.isEmpty() || target.getRawUserInfo() != null) {
                return null;
            }
            if ("https".equalsIgnoreCase(scheme)) {
                return isBlockedHost(host) ? null : target.toString();
            }
            if (allowLocalHttp && "http".equalsIgnoreCase(scheme) && "127.0.0.1".equals(host)) {
                return target.toString();
            }
            return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
