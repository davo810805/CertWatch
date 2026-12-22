
JSch jsch = new JSch();

newSession = jsch.getSession(
        username,
        host,
        port
);

Properties config = new Properties();

// No utilizar autenticación mediante llave pública.
config.put("PubkeyAuthentication", "no");

// Utilizar solamente contraseña.
config.put("PreferredAuthentications", "password");

// No solicitar verificación interactiva de llaves del servidor.
config.put("StrictHostKeyChecking", "no");

config.put("MaxAuthTries", "1");

newSession.setConfig(config);
newSession.setPassword(password);
newSession.setUserInfo(new SshUserInfo(password));

newSession.connect(15000);
