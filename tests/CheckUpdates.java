package com.alice.toast;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

class CheckUpdates {
    public static void main(String[] args) {
        String sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assert UpdatePolicy.validMetadata(3, sha);
        assert !UpdatePolicy.validMetadata(0, sha);
        assert !UpdatePolicy.validMetadata(Long.MAX_VALUE, sha);
        assert !UpdatePolicy.validMetadata(3, null);
        assert !UpdatePolicy.validMetadata(3, "../bad");

        assert !UpdatePolicy.due(false, 0, 1, 0, 100);
        assert UpdatePolicy.due(true, 0, 1, 0, 100);
        assert UpdatePolicy.due(false, 1, 1, 0, 100);
        assert !UpdatePolicy.due(true, 0, 1, 100, 1000);
        assert UpdatePolicy.due(true, 0, 1, 100, 100 + 86400000L);
        assert !UpdatePolicy.due(false, 1, 2, 0, 100);
        assert UpdatePolicy.due(true, 1, 2, 1000, 500);
        assert UpdatePolicy.notify(1, 2, true, 0, 1);
        assert !UpdatePolicy.notify(1, 2, true, 0, 2);
        assert UpdatePolicy.notify(1, 2, false, 1, 0);
        assert !UpdatePolicy.notify(2, 2, true, 1, 0);

        String url = UpdatePolicy.endpoint("a") + "1.0.0/a.apk";
        assert UpdatePolicy.valid("a", "p", "a", "p", "1.0.0", "a.apk", url, 1);
        assert !UpdatePolicy.valid("a", "p", "a", "q", "1.0.0", "a.apk", url, 1);
        assert !UpdatePolicy.valid("a", "p", "b", "p", "1.0.0", "a.apk", url, 1);
        assert !UpdatePolicy.valid("a", "p", "a", "p", "1.0.0", "a.apk", url + "?url=test", 1);
        assert !UpdatePolicy.valid("a", "p", "a", "p", "1.0.0", "a.apk", url.replace("tusi.cc", "example.org"), 1);

        assert UpdatePolicy.manifestEndpoints("toast-skeuomorphic").equals(Arrays.asList(
            "https://download.tusi.cc/apps/toast-skeuomorphic/android/latest.json",
            "https://tusi.cc/apps/toast-skeuomorphic/android/latest.json"
        ));
        assert "https://tusi.cc/download/toast-skeuomorphic".equals(
            UpdatePolicy.downloadPageUrl("toast-skeuomorphic")
        );

        assert UpdatePolicy.validMirrorPrefix("https://fastgit.cc/");
        assert !UpdatePolicy.validMirrorPrefix("http://fastgit.cc/");
        assert !UpdatePolicy.validMirrorPrefix("https://fastgit.cc/sub/");
        assert !UpdatePolicy.validMirrorPrefix("https://fastgit.cc:8443/");

        assert UpdatePolicy.resolveSafeRedirect("https://a.test/x", "https://b.test/y", false) != null;
        assert UpdatePolicy.resolveSafeRedirect("https://a.test/x", "http://b.test/y", false) == null;
        assert UpdatePolicy.resolveSafeRedirect("https://a.test/x", "http://127.0.0.1:8080/y", false) == null;
        assert UpdatePolicy.resolveSafeRedirect("https://a.test/x", "http://127.0.0.1:8080/y", true) != null;
        String[] blockedHosts = {
            "localhost", "localhost.", "sub.localhost.", "127.0.0.1", "127.1", "0177.0.0.1",
            "2130706433", "0x7f000001", "10.0.0.1", "100.64.0.1", "100.127.255.255",
            "172.16.0.5", "192.168.1.2", "169.254.1.1", "[::1]", "[::ffff:127.0.0.1]",
            "[::ffff:7f00:1]", "[::127.0.0.1]", "[64:ff9b::127.0.0.1]", "[fe80::1]",
            "[fc00::1]", "[fd12::1]", "printer.local", "metadata.google.internal"
        };
        for (String h : blockedHosts) {
            assert UpdatePolicy.isBlockedHost(h) : "Should block host " + h;
            assert !UpdatePolicy.validMirrorPrefix("https://" + h + "/") : "Should block mirror host " + h;
            assert UpdatePolicy.resolveSafeRedirect("https://a.test/x", "https://" + h + "/y", false) == null
                : "Should block redirect host " + h;
        }
        assert !UpdatePolicy.valid("a", "p", "a", "p", "1.0.0", "a.apk", null, 1);
        assert !UpdatePolicy.valid(null, "p", "a", "p", "1.0.0", "a.apk", url, 1);
        assert !UpdatePolicy.valid("../x", "p", "../x", "p", "1.0.0", "a.apk", "https://download.tusi.cc/apps/../x/android/1.0.0/a.apk", 1);
        try {
            UpdatePolicy.endpoint("../bad");
            assert false : "Should reject invalid endpoint id";
        } catch (IllegalArgumentException expected) {
            // expected
        }
        Set<String> allowed = new HashSet<>(Collections.singletonList("tusi.cc"));
        assert UpdatePolicy.resolveSafeRedirect("https://tusi.cc/a", "https://download.tusi.cc/b", false, allowed) != null;
        assert UpdatePolicy.resolveSafeRedirect("https://tusi.cc/a", "https://evil.example/b", false, allowed) == null;
        assert UpdatePolicy.resolveSafeRedirect("https://tusi.cc/a", "https://tusi.cc:8443/b", false, allowed) == null;
        assert UpdatePolicy.resolveSafeRedirect("https://tusi.cc/a", "https://user:pass@tusi.cc/b", false, allowed) == null;
        System.out.println("CheckUpdates OK");
    }
}
