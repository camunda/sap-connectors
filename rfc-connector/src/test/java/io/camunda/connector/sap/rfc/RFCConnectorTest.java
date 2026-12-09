package io.camunda.connector.sap.rfc;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.camunda.connector.api.error.ConnectorInputException;
import io.camunda.connector.api.outbound.OutboundConnectorContext;
import io.camunda.connector.sap.rfc.model.Changing;
import io.camunda.connector.sap.rfc.model.Exporting;
import io.camunda.connector.sap.rfc.model.RFCConnectorRequest;
import io.camunda.connector.sap.rfc.model.Tables;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Input handling of the connector function. These tests fail before any destination is resolved, so
 * they need neither a BTP destination nor an SAP system.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public class RFCConnectorTest {

  private static Object execute(RFCConnectorRequest request) {
    var context = mock(OutboundConnectorContext.class);
    when(context.bindVariables(RFCConnectorRequest.class)).thenReturn(request);
    return new RFCConnector().execute(context);
  }

  @Test
  void connector_specific_validation_is_applied() {
    var request =
        new RFCConnectorRequest(
            "dest",
            "bapi",
            "BAPI_X",
            null,
            null,
            null,
            new Tables[] {new Tables("T1", null, null, null, null)});
    assertThatThrownBy(() -> execute(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("every entry of the tables parameter must have a name and type");
  }

  @Test
  void rows_together_with_isReturn_are_rejected() {
    var request =
        new RFCConnectorRequest(
            "dest",
            "bapi",
            "BAPI_X",
            null,
            null,
            null,
            new Tables[] {new Tables("BAPIRET2", null, null, true, List.of(Map.of("A", 1)))});
    assertThatThrownBy(() -> execute(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("cannot have 'rows' together with 'isReturn': true");
  }

  @Test
  void unmappable_input_is_rejected_before_the_destination_is_resolved() {
    var request =
        new RFCConnectorRequest(
            "dest",
            "rfm",
            "Z_X",
            new Exporting[] {new Exporting("I_TAB", "T", List.of(Map.of("A", 1), 2))},
            null,
            null,
            null);
    assertThatThrownBy(() -> execute(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("'I_TAB' must be a list of objects");
  }

  @Test
  void changing_parameters_are_rejected_for_bapis() {
    var request =
        new RFCConnectorRequest(
            "dest",
            "bapi",
            "BAPI_X",
            null,
            null,
            new Changing[] {new Changing("C", "T", "1")},
            null);
    assertThatThrownBy(() -> execute(request))
        .isInstanceOf(ConnectorInputException.class)
        .hasMessageContaining("only supported for moduleType 'rfm'");
  }
}
