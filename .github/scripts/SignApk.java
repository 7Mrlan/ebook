import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Signs an existing aligned APK with the same private Java properties that Gradle consumes. */
public final class SignApk {
    /** Passwords are child-process environment values, never command arguments or console output. */
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 3) {
            throw new IllegalArgumentException("Usage: SignApk.java <signing.properties> <aligned.apk> <signed.apk>");
        }
        final Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(Path.of(arguments[0]))) {
            properties.load(input);
        }
        final String sdk = System.getenv("ANDROID_HOME");
        if (sdk == null || sdk.isBlank()) {
            throw new IOException("ANDROID_HOME must identify the installed Android signing tools");
        }
        final ProcessBuilder signer = new ProcessBuilder(List.of("java", "-jar",
            sdk + "/build-tools/35.0.0/lib/apksigner.jar", "sign", "--ks", required(properties, "storeFile"),
            "--ks-key-alias", required(properties, "keyAlias"), "--ks-pass", "env:EREAD_STORE_PASSWORD",
            "--key-pass", "env:EREAD_KEY_PASSWORD", "--out", arguments[2], arguments[1]));
        final Map<String, String> environment = signer.environment();
        environment.put("EREAD_STORE_PASSWORD", required(properties, "storePassword"));
        environment.put("EREAD_KEY_PASSWORD", required(properties, "keyPassword"));
        final int exitCode = signer.inheritIO().start().waitFor();
        if (exitCode != 0) {
            throw new IOException("Android APK signing failed with exit code " + exitCode);
        }
    }

    /** Missing signing values fail explicitly instead of selecting another certificate. */
    private static String required(Properties properties, String name) throws IOException {
        final String value = properties.getProperty(name);
        if (value == null) {
            throw new IOException("Required production signing property is missing: " + name);
        }
        return value;
    }
}
