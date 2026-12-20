/**
 * Convierte una IP literal a bytes.
 * No realiza resolución DNS para nombres de dominio.
 */
private static byte[] parseIp(String value) {

    if (value == null || value.trim().isEmpty()) {
        return null;
    }

    String host = value.trim();

    if (host.startsWith("[") && host.endsWith("]")) {
        host = host.substring(1, host.length() - 1);
    }

    // IPv6
    if (host.indexOf(':') >= 0) {

        // El identificador de zona no forma parte de la IP.
        int zone = host.indexOf('%');

        if (zone >= 0) {

            if (zone == 0 || zone == host.length() - 1) {
                return null;
            }

            host = host.substring(0, zone);
        }

        try {

            byte[] address = InetAddress.getByName(host).getAddress();

            return address.length == 16 ? address : null;

        } catch (UnknownHostException e) {

            return null;
        }
    }

    // IPv4
    if (!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
        return null;
    }

    String[] parts = host.split("\\.");

    byte[] address = new byte[4];

    for (int i = 0; i < 4; i++) {

        try {

            int number = Integer.parseInt(parts[i]);

            if (number < 0 || number > 255) {
                return null;
            }

            address[i] = (byte) number;

        } catch (NumberFormatException e) {

            return null;
        }
    }

    return address;
}
