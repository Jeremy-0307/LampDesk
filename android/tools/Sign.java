import com.android.apksig.*;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.List;

public class Sign {
  public static void main(String[] args) throws Exception {
    char[] pw = System.getenv("KEY_SECRET").toCharArray();
    var key = KeyStore.getInstance(new File(args[0]), pw);
    var config =
        new ApkSigner.SignerConfig.Builder(
                "LampDesk",
                (PrivateKey) key.getKey("lampdesk", pw),
                List.of((X509Certificate) key.getCertificate("lampdesk")))
            .build();
    var apk = new File(args[2]);
    new ApkSigner.Builder(List.of(config))
        .setInputApk(new File(args[1]))
        .setOutputApk(apk)
        .setV1SigningEnabled(false)
        .setV2SigningEnabled(true)
        .setV3SigningEnabled(true)
        .setV4SigningEnabled(false)
        .build()
        .sign();
    var result = new ApkVerifier.Builder(apk).build().verify();
    if (!result.isVerified()) throw new IOException(result.getErrors().toString());
    System.out.println(
        "APK verified, V2="
            + result.isVerifiedUsingV2Scheme()
            + " V3="
            + result.isVerifiedUsingV3Scheme());
  }
}
