import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import org.springframework.boot.loader.launch.Archive;
import org.springframework.boot.loader.launch.WarLauncher;
import org.springframework.boot.loader.net.protocol.Handlers;

public class RfcWarCompatibilityCheck extends WarLauncher {

  private RfcWarCompatibilityCheck(Archive archive) throws Exception {
    super(archive);
  }

  public static void main(String[] args) throws Exception {
    Handlers.register();
    try (var archive = Archive.create(new File(args[0]))) {
      new RfcWarCompatibilityCheck(archive).checkGateway();
    }
  }

  private void checkGateway() throws Exception {
    // Use the packaged Spring Boot WAR loader, not Maven's test classpath.
    var loader = createClassLoader(getClassPathUrls());
    var gateway = loader.loadClass("io.camunda.zeebe.gateway.protocol.GatewayGrpc");
    var methodDescriptor = loader.loadClass("io.grpc.MethodDescriptor");
    var marshallerType = loader.loadClass("io.grpc.MethodDescriptor$Marshaller");
    var requestType = loader.loadClass(
        "io.camunda.zeebe.gateway.protocol.GatewayOuterClass$DeployResourceRequest");
    requestType.getMethod("getDescriptor").invoke(null);
    var builder = requestType.getMethod("newBuilder").invoke(null);
    builder.getClass().getMethod("setTenantId", String.class).invoke(builder, "candidate-smoke");
    var request = builder.getClass().getMethod("build").invoke(builder);
    var method = gateway.getMethod("getDeployResourceMethod").invoke(null);
    var marshaller = methodDescriptor.getMethod("getRequestMarshaller").invoke(method);
    try (var bytes = (InputStream) marshallerType.getMethod("stream", Object.class)
        .invoke(marshaller, request)) {
      var decoded = marshallerType.getMethod("parse", InputStream.class)
          .invoke(marshaller, new ByteArrayInputStream(bytes.readAllBytes()));
      if (!request.equals(decoded)) {
        throw new IllegalStateException("Packaged DeployResourceRequest gRPC round trip failed");
      }
    }
    System.out.println("PASS: packaged DeployResourceRequest descriptor and gRPC round trip");
  }
}
