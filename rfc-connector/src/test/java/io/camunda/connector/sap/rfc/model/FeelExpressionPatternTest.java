package io.camunda.connector.sap.rfc.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The element template constraint shared by the exporting/importing/changing/tables inputs. */
public class FeelExpressionPatternTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "  ",
        "=[{name:\"a\", type:\"b\"}]",
        "=myParams",
        "=append(a, b)",
        "=[\n  {name:\"a\", type:\"b\"},\n  {name:\"c\", type:\"d\", rows:[{F:\"x\"}]}\n]\n"
      })
  void empty_input_and_feel_expressions_are_accepted(String input) {
    assertThat(input).matches(RFCConnectorRequest.FEEL_EXPRESSION_PATTERN);
  }

  @ParameterizedTest
  @ValueSource(strings = {"[{name:\"a\"}]", "abc"})
  void input_without_feel_marker_is_rejected(String input) {
    assertThat(input).doesNotMatch(RFCConnectorRequest.FEEL_EXPRESSION_PATTERN);
  }
}
