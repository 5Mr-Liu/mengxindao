// SPDX-License-Identifier: GPL-3.0-only
package com.tungsten.fcl.mxd;

public final class EndpointTest {
    public static void main(String[] args) {
        expect("  play.example.org  ", "play.example.org");
        expect("play.example.org:02555", "play.example.org:2555");
        expect("192.0.2.10:65535", "192.0.2.10:65535");
        expect("[2001:db8::2]:1", "[2001:db8::2]:1");
        expect("[::1]", "[::1]");
        expect("例子.测试", "xn--fsqu00a.xn--0zwm56d");
        for (String bad : new String[]{"", ":1234", "a:", "x:0", "x:65536", "x:xyz", "x:+1",
                "x:1:2", "2001:db8::1", "[ff::1", "[host]", "[::1]junk", "mc://host",
                "host/path", "user@host", "a b", "x --server bad", "x\ny", "256.0.0.1", "foo..bar"}) {
            try {
                Endpoint.parse(bad);
                throw new AssertionError("Accepted " + bad);
            } catch (IllegalArgumentException expected) {
                // Invalid input should leave the settings dialog open.
            }
        }
        System.out.println("All 26 endpoint cases passed.");
    }

    private static void expect(String input, String wanted) {
        if (!wanted.equals(Endpoint.parse(input))) throw new AssertionError(input);
    }
}
