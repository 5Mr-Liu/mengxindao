// SPDX-License-Identifier: GPL-3.0-only
package com.tungsten.fcl.mxd;

import java.net.IDN;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

final class Endpoint {
    private Endpoint() {}

    // Accept an endpoint, never a URL, command line, login, or arbitrary launch arguments.
    static String parse(String input) {
        String value = input.trim();
        if (value.isEmpty() || value.length() > 320) throw new IllegalArgumentException();
        int split = value.startsWith("[") ? value.indexOf(']') + 1 : value.indexOf(':');
        String host = split < 0 ? value : value.substring(0, split);
        String suffix = split < 0 ? "" : value.substring(split);
        if (host.startsWith("[")) {
            String ip = host.substring(1, host.length() - 1);
            if (!ip.contains(":") || !ip.matches("[a-fA-F0-9:.]+")) throw new IllegalArgumentException();
            try {
                if (!(InetAddress.getByName(ip) instanceof Inet6Address)) throw new IllegalArgumentException();
            } catch (UnknownHostException e) {
                throw new IllegalArgumentException(e);
            }
        } else {
            host = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES);
            if (host.isEmpty() || host.length() > 253 || !host.matches("[a-zA-Z0-9.-]+")
                    || host.startsWith(".") || host.contains("..")) throw new IllegalArgumentException();
            if (host.matches("[0-9.]+")) {
                String[] parts = host.split("\\.", -1);
                if (parts.length != 4) throw new IllegalArgumentException();
                for (String p : parts) {
                    if (p.isEmpty() || p.length() > 3 || Integer.parseInt(p) > 255)
                        throw new IllegalArgumentException();
                }
            }
        }
        if (suffix.isEmpty()) return host;
        if (!suffix.matches(":[0-9]{1,5}")) throw new IllegalArgumentException();
        int port = Integer.parseInt(suffix.substring(1));
        if (port < 1 || port > 65535) throw new IllegalArgumentException();
        return host + ":" + port;
    }
}
