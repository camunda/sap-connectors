package io.camunda.connector.sap.rfc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sap.cloud.sdk.s4hana.connectivity.rfc.BapiRequest;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.RequestInspector;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.RfmRequest;
import io.camunda.connector.api.error.ConnectorInputException;
import io.camunda.connector.sap.rfc.model.Changing;
import io.camunda.connector.sap.rfc.model.Exporting;
import io.camunda.connector.sap.rfc.model.Importing;
import io.camunda.connector.sap.rfc.model.RFCConnectorRequest;
import io.camunda.connector.sap.rfc.model.Tables;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@SuppressWarnings("deprecation")
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RequestMapperTest {

  private static List<Map<String, Object>> params(RFCConnectorRequest request) {
    return RequestInspector.parameters(RequestMapper.toSdkRequest(request));
  }

  private static RFCConnectorRequest rfm(
      Exporting[] exporting, Importing[] importing, Changing[] changing, Tables[] tables) {
    return new RFCConnectorRequest("dest", "rfm", "Z_X", exporting, importing, changing, tables);
  }

  private static Map<String, Object> mapWithNull(String kind, String name) {
    var map = new HashMap<String, Object>();
    map.put("kind", kind);
    map.put("name", name);
    map.put("value", null);
    return map;
  }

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

  @Test
  void module_type_selects_request_class() {
    assertThat(
            RequestMapper.toSdkRequest(
                new RFCConnectorRequest("d", "bapi", "BAPI_X", null, null, null, null)))
        .isInstanceOf(BapiRequest.class);
    assertThat(RequestMapper.toSdkRequest(rfm(null, null, null, null)))
        .isInstanceOf(RfmRequest.class);
  }

  @Test
  void legacy_scalar_request_maps_as_before() {
    var request =
        new RFCConnectorRequest(
            "d",
            "bapi",
            "BAPI_COSTCENTER_GETLIST1",
            new Exporting[] {new Exporting("CONTROLLINGAREA", "BAPI0012_GEN-CO_AREA", "1000")},
            new Importing[] {new Importing("X", "T", null)},
            null,
            new Tables[] {
              new Tables("COSTCENTERLIST", "BAPI0012_CCLIST", null, null, null),
              new Tables("BAPIRET2", null, null, true, null)
            });
    var sdk = RequestMapper.toSdkRequest(request);
    assertThat(RequestInspector.parameters(sdk))
        .containsExactly(
            Map.of("kind", "EXPORTING", "name", "CONTROLLINGAREA", "value", "1000"),
            mapWithNull("IMPORTING", "X"),
            Map.of("kind", "TABLES", "name", "COSTCENTERLIST", "value", List.of()),
            Map.of("kind", "TABLES", "name", "RETURN", "value", List.of()));
    assertThat(RequestInspector.returnParameterNames(sdk)).containsExactly("RETURN");
  }

  @Test
  void exporting_map_becomes_structure() {
    var value = new LinkedHashMap<String, Object>();
    value.put("PROJECT_DEFINITION", "PROJ-0001");
    value.put("DESCRIPTION", "Demo");
    assertThat(
            params(
                rfm(
                    new Exporting[] {new Exporting("I_PROJECT_DEFINITION", "T", value)},
                    null,
                    null,
                    null)))
        .containsExactly(
            Map.of("kind", "EXPORTING", "name", "I_PROJECT_DEFINITION", "value", value));
  }

  @Test
  void exporting_list_of_maps_becomes_table() {
    var rows = List.of(Map.<String, Object>of("A", "1"), Map.<String, Object>of("A", "2"));
    assertThat(params(rfm(new Exporting[] {new Exporting("I_TAB", "T", rows)}, null, null, null)))
        .containsExactly(Map.of("kind", "EXPORTING", "name", "I_TAB", "value", rows));
  }

  @Test
  void exporting_empty_list_becomes_empty_table() {
    assertThat(
            params(rfm(new Exporting[] {new Exporting("I_TAB", "T", List.of())}, null, null, null)))
        .containsExactly(Map.of("kind", "EXPORTING", "name", "I_TAB", "value", List.of()));
  }

  @Test
  void tables_rows_are_sent() {
    var rows =
        List.of(
            Map.<String, Object>of("METHOD", "CREATE", "REFNUMBER", "000001"),
            Map.<String, Object>of("METHOD", "SAVE"));
    assertThat(
            params(
                rfm(
                    null,
                    null,
                    null,
                    new Tables[] {new Tables("I_METHOD_PROJECT", "T", null, null, rows)})))
        .containsExactly(Map.of("kind", "TABLES", "name", "I_METHOD_PROJECT", "value", rows));
  }

  @Test
  void nested_structure_and_table_inside_row() {
    var row =
        Map.<String, Object>of("SUB", Map.of("F", "x"), "ITEMS", List.of(Map.of("N", 1)), "K", "v");
    assertThat(
            params(
                rfm(
                    null,
                    null,
                    null,
                    new Tables[] {new Tables("T1", "T", null, null, List.of(row))})))
        .containsExactly(Map.of("kind", "TABLES", "name", "T1", "value", List.of(row)));
  }

  @Test
  void nested_structure_and_table_inside_structure() {
    var value =
        Map.<String, Object>of("SUB", Map.of("F", "x"), "ITEMS", List.of(Map.of("N", 1)), "K", "v");
    assertThat(params(rfm(new Exporting[] {new Exporting("P", "T", value)}, null, null, null)))
        .containsExactly(Map.of("kind", "EXPORTING", "name", "P", "value", value));
  }

  @Test
  void scalar_types_are_passed_unchanged() {
    var value = new LinkedHashMap<String, Object>();
    value.put("S", "x");
    value.put("B", true);
    value.put("I", 1);
    value.put("L", 2L);
    value.put("D", 1.5d);
    value.put("BI", new BigInteger("3"));
    value.put("BD", new BigDecimal("1234.50"));
    assertThat(params(rfm(new Exporting[] {new Exporting("P", "T", value)}, null, null, null)))
        .containsExactly(Map.of("kind", "EXPORTING", "name", "P", "value", value));
  }

  @Test
  void top_level_scalar_types_are_passed_unchanged() {
    var exporting =
        new Exporting[] {
          new Exporting("S", "T", "x"),
          new Exporting("B", "T", true),
          new Exporting("I", "T", 1),
          new Exporting("L", "T", 2L),
          new Exporting("D", "T", 1.5d),
          new Exporting("BI", "T", new BigInteger("3")),
          new Exporting("BD", "T", new BigDecimal("1234.50"))
        };
    assertThat(params(rfm(exporting, null, null, null)))
        .extracting(p -> p.get("value"))
        .containsExactly("x", true, 1, 2L, 1.5d, new BigInteger("3"), new BigDecimal("1234.50"));
  }

  @Test
  void null_fields_are_skipped() {
    var value = new LinkedHashMap<String, Object>();
    value.put("A", "1");
    value.put("B", null);
    assertThat(params(rfm(new Exporting[] {new Exporting("P", "T", value)}, null, null, null)))
        .containsExactly(Map.of("kind", "EXPORTING", "name", "P", "value", Map.of("A", "1")));
  }

  @Test
  void null_fields_in_tables_rows_are_skipped() {
    var row = new LinkedHashMap<String, Object>();
    row.put("A", "1");
    row.put("B", null);
    assertThat(
            params(
                rfm(
                    null,
                    null,
                    null,
                    new Tables[] {new Tables("T1", "T", null, null, List.of(row))})))
        .containsExactly(
            Map.of("kind", "TABLES", "name", "T1", "value", List.of(Map.of("A", "1"))));
  }

  @Test
  void null_fields_in_exporting_table_rows_are_skipped() {
    var row = new LinkedHashMap<String, Object>();
    row.put("A", "1");
    row.put("B", null);
    assertThat(
            params(
                rfm(new Exporting[] {new Exporting("I_TAB", "T", List.of(row))}, null, null, null)))
        .containsExactly(
            Map.of("kind", "EXPORTING", "name", "I_TAB", "value", List.of(Map.of("A", "1"))));
  }

  @Test
  void null_fields_in_nested_structure_are_skipped() {
    var inner = new LinkedHashMap<String, Object>();
    inner.put("F", "x");
    inner.put("G", null);
    var value = Map.<String, Object>of("SUB", inner);
    assertThat(params(rfm(new Exporting[] {new Exporting("P", "T", value)}, null, null, null)))
        .containsExactly(
            Map.of("kind", "EXPORTING", "name", "P", "value", Map.of("SUB", Map.of("F", "x"))));
  }

  @Test
  void null_fields_in_rows_of_a_table_nested_in_a_structure_are_skipped() {
    var row = new LinkedHashMap<String, Object>();
    row.put("N", 1);
    row.put("M", null);
    var value = Map.<String, Object>of("ITEMS", List.of(row));
    assertThat(params(rfm(new Exporting[] {new Exporting("P", "T", value)}, null, null, null)))
        .containsExactly(
            Map.of(
                "kind",
                "EXPORTING",
                "name",
                "P",
                "value",
                Map.of("ITEMS", List.of(Map.of("N", 1)))));
  }

  @Test
  void list_with_a_single_null_element_is_rejected_with_parameter_name() {
    var request =
        rfm(
            new Exporting[] {new Exporting("I_TAB", "T", Arrays.asList((Object) null))},
            null,
            null,
            null);
    assertThatThrownBy(() -> RequestMapper.toSdkRequest(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("'I_TAB' must be a list of objects");
  }

  @Test
  void big_decimal_with_many_decimals_is_passed_unchanged_at_top_level() {
    var params =
        params(
            rfm(
                new Exporting[] {new Exporting("P", "T", new BigDecimal("1234567.123456789"))},
                null,
                null,
                null));

    assertThat(params.get(0).get("value"))
        .isExactlyInstanceOf(BigDecimal.class)
        .isEqualTo(new BigDecimal("1234567.123456789"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void big_decimal_with_many_decimals_is_passed_unchanged_in_a_structure_field() {
    var value = Map.<String, Object>of("F", new BigDecimal("1234567.123456789"));
    var params = params(rfm(new Exporting[] {new Exporting("P", "T", value)}, null, null, null));

    assertThat(((Map<String, Object>) params.get(0).get("value")).get("F"))
        .isExactlyInstanceOf(BigDecimal.class)
        .isEqualTo(new BigDecimal("1234567.123456789"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void big_decimal_with_many_decimals_is_passed_unchanged_in_a_table_row_field() {
    var row = Map.<String, Object>of("C", new BigDecimal("1234567.123456789"));
    var params =
        params(
            rfm(null, null, null, new Tables[] {new Tables("T1", "T", null, null, List.of(row))}));

    assertThat(((List<Map<String, Object>>) params.get(0).get("value")).get(0).get("C"))
        .isExactlyInstanceOf(BigDecimal.class)
        .isEqualTo(new BigDecimal("1234567.123456789"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void scalar_fields_of_a_structure_keep_their_input_order() {
    var value = new LinkedHashMap<String, Object>();
    value.put("ZULU", "1");
    value.put("ALPHA", 2);
    value.put("MIKE", true);
    value.put("BRAVO", new BigDecimal("4.5"));
    value.put("YANKEE", 5L);
    var params = params(rfm(new Exporting[] {new Exporting("P", "T", value)}, null, null, null));

    assertThat(((Map<String, Object>) params.get(0).get("value")).keySet())
        .containsExactly("ZULU", "ALPHA", "MIKE", "BRAVO", "YANKEE");
  }

  @Test
  @SuppressWarnings("unchecked")
  void scalar_fields_of_a_table_row_keep_their_input_order() {
    var row = new LinkedHashMap<String, Object>();
    row.put("ZULU", "1");
    row.put("ALPHA", 2);
    row.put("MIKE", true);
    row.put("BRAVO", new BigDecimal("4.5"));
    row.put("YANKEE", 5L);
    var params =
        params(
            rfm(null, null, null, new Tables[] {new Tables("T1", "T", null, null, List.of(row))}));

    assertThat(((List<Map<String, Object>>) params.get(0).get("value")).get(0).keySet())
        .containsExactly("ZULU", "ALPHA", "MIKE", "BRAVO", "YANKEE");
  }

  @Test
  void importing_isReturn_registers_return_parameter() {
    var sdk =
        RequestMapper.toSdkRequest(
            rfm(null, new Importing[] {new Importing("RETURN", "BAPIRETURN1", true)}, null, null));
    assertThat(RequestInspector.returnParameterNames(sdk)).containsExactly("RETURN");
    assertThat(RequestInspector.parameters(sdk))
        .containsExactly(mapWithNull("IMPORTING", "RETURN"));
  }

  @Test
  void changing_structure_and_table_for_rfm() {
    var structure = Map.<String, Object>of("F", "x");
    var table = List.of(Map.<String, Object>of("C", "y"));
    assertThat(
            params(
                rfm(
                    null,
                    null,
                    new Changing[] {
                      new Changing("CS", "T", structure),
                      new Changing("CT", "T", table),
                      new Changing("CV", "T", "z"),
                      new Changing("CN", "T", null)
                    },
                    null)))
        .containsExactly(
            Map.of("kind", "CHANGING", "name", "CS", "value", structure),
            Map.of("kind", "CHANGING", "name", "CT", "value", table),
            Map.of("kind", "CHANGING", "name", "CV", "value", "z"),
            mapWithNull("CHANGING", "CN"));
  }

  @Test
  void changing_with_bapi_is_rejected() {
    var request =
        new RFCConnectorRequest(
            "d", "bapi", "BAPI_X", null, null, new Changing[] {new Changing("C", "T", "1")}, null);
    assertThatThrownBy(() -> RequestMapper.toSdkRequest(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("only supported for moduleType 'rfm'");
  }

  @Test
  void mixed_list_is_rejected_with_parameter_name() {
    var request =
        rfm(
            new Exporting[] {new Exporting("I_TAB", "T", List.of(Map.of("A", "1"), "x"))},
            null,
            null,
            null);
    assertThatThrownBy(() -> RequestMapper.toSdkRequest(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("'I_TAB' must be a list of objects");
  }

  @Test
  void unsupported_nested_value_is_rejected_with_path() {
    var row = Map.<String, Object>of("SUB", List.of(List.of("x")));
    var request =
        rfm(null, null, null, new Tables[] {new Tables("I_TAB", "T", null, null, List.of(row))});
    assertThatThrownBy(() -> RequestMapper.toSdkRequest(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("I_TAB[0].SUB");
  }

  @Test
  void unsupported_scalar_type_is_rejected_with_path() {
    var request =
        rfm(new Exporting[] {new Exporting("P", "T", Map.of("F", new Object()))}, null, null, null);
    assertThatThrownBy(() -> RequestMapper.toSdkRequest(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("unsupported value for 'P.F': java.lang.Object");
  }
}
