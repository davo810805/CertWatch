
package com.certwatch.net.ssh;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SshCommandParser {

    public static class ConnectionCommand {
        public final String host;
        public final String username;
        public final int port;

        public ConnectionCommand(String host, String username, int port) {
            this.host = host;
            this.username = username;
            this.port = port;
        }
    }

    public static ConnectionCommand parse(String command) {

        if (command == null) {
            return null;
        }

        String text = command.trim();

        Pattern pattern = Pattern.compile(
                "^ssh\\s+(?:-p\\s+(\\d+)\\s+)?([a-zA-Z0-9_.-]+)@([a-zA-Z0-9_.:-]+)$"
        );

        Matcher matcher = pattern.matcher(text);

        if (!matcher.matches()) {
            return null;
        }

        int port = 22;

        if (matcher.group(1) != null) {
            try {
                port = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        if (port < 1 || port > 65535) {
            return null;
        }

        String username = matcher.group(2);
        String host = matcher.group(3);

        return new ConnectionCommand(host, username, port);
    }
}
