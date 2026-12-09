import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public class GuavaRuntimeCheck {
  public static void main(String[] args) throws Exception {
    // Fixed classes from Guava 33.7.2-jre (custom JAR) or 33.8.0-jre (base runtime).
    var expected =
        Map.of(
            "CompactHashMap",
            List.of(
                "3fce7f865516d760ceb0c4fa6a9764d658529c1be297dc3163c67d4eece291ac",
                "bde8d753956361fc22a4c6c0da8d0afa59da2a40fec1fde87069b9f4b6fb9b78"),
            "CompactHashSet",
            List.of(
                "79f299ad41714bac403d9b1295add6a9f3997f209c166dae8ec359a28a0a70db",
                "f0495c31b7280b3f293006e3d05a51dfbf5d57e5b4d4ffcb2a25dc3234da1850"),
            "MapMakerInternalMap$AbstractSerializationProxy",
            List.of(
                "7759f0f346d9ade80dec268ae80da54b789e7b50348c977703e293e3bf6a9b57",
                "849bf8c66bedaaf22d1c2fd9a786b764bd76587b4c5d112c1b058549aab4784a"));
    for (var entry : expected.entrySet()) {
      var type = Class.forName("com.google.common.collect." + entry.getKey());
      var origin = type.getProtectionDomain().getCodeSource().getLocation();
      var classFile = "/com/google/common/collect/" + entry.getKey() + ".class";
      try (var bytes = type.getResourceAsStream(classFile)) {
        if (bytes == null) {
          throw new IllegalStateException("Missing loaded Guava class: " + type.getName());
        }
        var digest =
            HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.readAllBytes()));
        if (!entry.getValue().contains(digest)) {
          throw new IllegalStateException(
              "Unverified Guava class: " + type.getName() + " origin=" + origin + " sha256=" + digest);
        }
        System.out.println(type.getName() + " origin=" + origin + " sha256=" + digest);
      }
    }
  }
}
