package io.camunda.connector.sap.rfc;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.camunda.connector.api.error.ConnectorInputException;
import io.camunda.connector.sap.rfc.model.Changing;
import io.camunda.connector.sap.rfc.model.Exporting;
import io.camunda.connector.sap.rfc.model.Importing;
import io.camunda.connector.sap.rfc.model.RFCConnectorRequest;
import io.camunda.connector.sap.rfc.model.Tables;
import io.camunda.connector.sap.rfc.model.validator.CustomValidationProvider;
import io.camunda.connector.validation.impl.DefaultValidationProvider;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The connector runtime validates every bound request with its own {@link
 * DefaultValidationProvider} (Hibernate Validator). The request model must therefore be valid for
 * that provider, independently of the connector's own {@link CustomValidationProvider}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RequestValidationTest {

  private final DefaultValidationProvider runtimeDefault = new DefaultValidationProvider();

  @Test
  void runtime_default_validator_accepts_request_without_parameters() {
    var request = new RFCConnectorRequest("dest", "bapi", "BAPI_X", null, null, null, null);
    assertThatCode(() -> runtimeDefault.validate(request)).doesNotThrowAnyException();
  }

  @Test
  void runtime_default_validator_accepts_request_with_all_parameter_kinds() {
    var request =
        new RFCConnectorRequest(
            "dest",
            "rfm",
            "Z_X",
            new Exporting[] {new Exporting("A", "T", "1")},
            new Importing[] {new Importing("B", "T", null)},
            new Changing[] {new Changing("C", "T", "1")},
            new Tables[] {new Tables("D", "T", null, null, null)});
    assertThatCode(() -> runtimeDefault.validate(request)).doesNotThrowAnyException();
  }

  @Test
  void runtime_default_validator_still_rejects_empty_destination() {
    var request = new RFCConnectorRequest("", "bapi", "BAPI_X", null, null, null, null);
    assertThatThrownBy(() -> runtimeDefault.validate(request))
        .isInstanceOf(ConnectorInputException.class);
  }

  @Test
  void tables_entry_without_type_and_isReturn_is_rejected_without_npe() {
    var request =
        new RFCConnectorRequest(
            "dest",
            "bapi",
            "BAPI_X",
            null,
            null,
            null,
            new Tables[] {new Tables("D", null, null, null, null)});
    assertThatThrownBy(() -> new CustomValidationProvider().validate(request))
        .isInstanceOf(ConnectorInputException.class);
  }
}
