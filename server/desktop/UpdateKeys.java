import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * The CI's throwaway keys for Trackhop Desktop's update test (desktop-update.yml, update-e2e.sh),
 * with the JDK only, so it runs the same on Linux, macOS and Windows:
 *
 *   java server/desktop/UpdateKeys.java generate <dir>      a new Ed25519 pair: <dir>/private.pk8, <dir>/public.txt
 *   java server/desktop/UpdateKeys.java sums <dir>          <dir>/SHA256SUMS of the files in it, as sha256sum writes it
 *   java server/desktop/UpdateKeys.java sign <private.pk8> <file>     <file>.sig, as `openssl pkeyutl -sign -rawin` writes it
 *   java server/desktop/UpdateKeys.java verify <public.txt> <file>    checks <file>.sig
 *
 * Never for the real key: that one is made on the maintainer's own computer with openssl and lives
 * only in the secret DESKTOP_UPDATE_SIGNING_KEY of the environment "desktop-signing" (packaging/README.md).
 */
public class UpdateKeys {
    public static void main(String[] args) throws Exception {
        if (args.length < 2) usage();
        switch (args[0]) {
            case "generate" -> {
                Path dir = Path.of(args[1]);
                Files.createDirectories(dir);
                KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
                Files.writeString(dir.resolve("private.pk8"), Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()) + "\n");
                String pub = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
                Files.writeString(dir.resolve("public.txt"), pub + "\n");
                System.out.println(pub);
            }
            case "sums" -> {
                Path dir = Path.of(args[1]);
                List<Path> files = new ArrayList<>();
                try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
                    for (Path p : s) {
                        String n = p.getFileName().toString();
                        if (Files.isRegularFile(p) && !n.startsWith("SHA256SUMS")) files.add(p);
                    }
                }
                files.sort((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()));
                StringBuilder out = new StringBuilder();
                for (Path p : files) out.append(sha256(p)).append("  ").append(p.getFileName()).append('\n');
                Files.writeString(dir.resolve("SHA256SUMS"), out.toString());
                System.out.print(out);
            }
            case "sign" -> {
                if (args.length < 3) usage();
                byte[] der = Base64.getDecoder().decode(Files.readString(Path.of(args[1])).trim());
                PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(der));
                Signature s = Signature.getInstance("Ed25519");
                s.initSign(key);
                s.update(Files.readAllBytes(Path.of(args[2])));
                Files.write(Path.of(args[2] + ".sig"), s.sign());
            }
            case "verify" -> {
                if (args.length < 3) usage();
                byte[] der = Base64.getDecoder().decode(Files.readString(Path.of(args[1])).trim());
                PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
                Signature s = Signature.getInstance("Ed25519");
                s.initVerify(key);
                s.update(Files.readAllBytes(Path.of(args[2])));
                if (!s.verify(Files.readAllBytes(Path.of(args[2] + ".sig")))) {
                    System.err.println("UpdateKeys: the signature of " + args[2] + " does not check out");
                    System.exit(1);
                }
                System.out.println(args[2] + ": signature checked");
            }
            default -> usage();
        }
    }

    private static String sha256(Path p) throws IOException, java.security.NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (var in = Files.newInputStream(p)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static void usage() {
        System.err.println("usage: UpdateKeys generate <dir> | sums <dir> | sign <private.pk8> <file> | verify <public.txt> <file>");
        System.exit(2);
    }
}
