package io.camunda.connector.sap.rfc;

import static org.assertj.core.api.Assertions.assertThat;

import com.sap.cloud.sdk.s4hana.connectivity.rfc.RequestInspector;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.RfmRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@SuppressWarnings("deprecation")
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RequestMapperTest {

  @Test
  void inspector_reads_fields_structures_and_tables() {
    var sdk = new RfmRequest("Z_X");
    sdk.withExporting("A", "T", "1");
    sdk.withExportingFields("S", "T").field("F1", "T", "x").end();
    sdk.withTable("TAB", "T").row().field("C1", "T", 5).end();
    sdk.withTableAsReturn("BAPIRET2");

    assertThat(RequestInspector.parameters(sdk))
        .containsExactly(
            Map.of("kind", "EXPORTING", "name", "A", "value", "1"),
            Map.of("kind", "EXPORTING", "name", "S", "value", Map.of("F1", "x")),
            Map.of("kind", "TABLES", "name", "TAB", "value", List.of(Map.of("C1", 5))),
            Map.of("kind", "TABLES", "name", "RETURN", "value", List.of()));
    assertThat(RequestInspector.returnParameterNames(sdk)).containsExactly("RETURN");
  }
}
