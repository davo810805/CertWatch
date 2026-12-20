package com.certwatch.net.tools;

import java.util.HashMap;
import java.util.Map;

/** Nombres de servicios conocidos por puerto TCP. */
final class Services {
    private Services() {}

    private static final Map<Integer, String> M = new HashMap<>();

    static {
        Object[][] d = {
                {20, "ftp-data"}, {21, "ftp"}, {22, "ssh"}, {23, "telnet"}, {25, "smtp"}, {53, "dns"}, {67, "dhcp"},
                {80, "http"}, {110, "pop3"}, {111, "rpcbind"}, {119, "nntp"}, {123, "ntp"}, {135, "msrpc"},
                {137, "netbios-ns"}, {139, "netbios-ssn"}, {143, "imap"}, {161, "snmp"}, {179, "bgp"},
                {389, "ldap"}, {443, "https"}, {445, "microsoft-ds (SMB)"}, {465, "smtps"}, {500, "isakmp"},
                {514, "syslog"}, {515, "printer"}, {548, "afp"}, {554, "rtsp"}, {587, "submission"},
                {631, "ipp"}, {636, "ldaps"}, {873, "rsync"}, {993, "imaps"}, {995, "pop3s"}, {1080, "socks"},
                {1194, "openvpn"}, {1433, "ms-sql"}, {1521, "oracle"}, {1723, "pptp"}, {1883, "mqtt"},
                {2049, "nfs"}, {2082, "cpanel"}, {2083, "cpanel-ssl"}, {2181, "zookeeper"}, {2375, "docker"},
                {3000, "http-alt (dev)"}, {3128, "squid-proxy"}, {3306, "mysql"}, {3389, "rdp"}, {3690, "svn"},
                {4443, "https-alt"}, {5000, "upnp/http-alt"}, {5060, "sip"}, {5222, "xmpp"}, {5432, "postgresql"},
                {5601, "kibana"}, {5672, "amqp"}, {5900, "vnc"}, {5984, "couchdb"}, {6379, "redis"},
                {6443, "kubernetes-api"}, {7001, "weblogic"}, {8000, "http-alt"}, {8008, "http-alt"},
                {8080, "http-proxy"}, {8081, "http-alt"}, {8443, "https-alt"}, {8888, "http-alt"},
                {9000, "http-alt/sonarqube"}, {9090, "http-alt/prometheus"}, {9200, "elasticsearch"},
                {9418, "git"}, {10000, "webmin"}, {11211, "memcached"}, {27017, "mongodb"}, {62078, "iphone-sync"}
        };
        for (Object[] r : d) M.put((Integer) r[0], (String) r[1]);
    }

    static String name(int port) {
        String n = M.get(port);
        return n == null ? "desconocido" : n;
    }

    static final int[] TOP25 = {21, 22, 23, 25, 53, 80, 110, 135, 139, 143, 443, 445, 993, 995, 1433, 1723,
            3306, 3389, 5432, 5900, 8000, 8080, 8443, 8888, 9200};

    static final int[] TOP100 = {7, 20, 21, 22, 23, 25, 53, 67, 79, 80, 81, 88, 110, 111, 119, 123, 135, 137, 139,
            143, 161, 179, 389, 443, 445, 465, 500, 514, 515, 548, 554, 587, 631, 636, 873, 993, 995, 1080, 1194,
            1433, 1521, 1723, 1883, 2049, 2082, 2083, 2181, 2375, 3000, 3128, 3306, 3389, 3690, 4443, 5000, 5060,
            5222, 5432, 5601, 5672, 5900, 5984, 6379, 6443, 7001, 8000, 8008, 8080, 8081, 8443, 8888, 9000, 9090,
            9200, 9418, 10000, 11211, 27017, 62078, 49152, 49153, 49154, 5357, 3702, 1900, 5353, 8009, 8010, 8082,
            8181, 8880, 9001, 9100, 9999, 32400, 5555, 7547, 37215};
}
