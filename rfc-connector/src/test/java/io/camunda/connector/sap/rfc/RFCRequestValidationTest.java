/*
 * Copyright Camunda Services GmbH and/or licensed to Camunda Services GmbH
 * under one or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information regarding copyright
 * ownership. Camunda licenses this file to you under the Apache License,
 * Version 2.0; you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.camunda.connector.sap.rfc;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import io.camunda.client.api.response.ActivatedJob;
import io.camunda.connector.api.error.ConnectorInputException;
import io.camunda.connector.api.secret.SecretProvider;
import io.camunda.connector.jackson.ConnectorsObjectMapperSupplier;
import io.camunda.connector.runtime.core.intrinsic.IntrinsicFunctionAllowList;
import io.camunda.connector.runtime.core.outbound.JobHandlerContext;
import io.camunda.connector.runtime.core.secret.SecretFilter;
import io.camunda.connector.sap.rfc.model.RFCConnectorRequest;
import io.camunda.connector.validation.impl.DefaultValidationProvider;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RFCRequestValidationTest {
  private static final DefaultValidationProvider RUNTIME_VALIDATOR =
      new DefaultValidationProvider();

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        """
        , "exporting": [{"name": "INPUT", "type": "CHAR", "value": "test"}]
        , "importing": [{"name": "OUTPUT", "type": "CHAR"}]
        , "changing": [{"name": "STATE", "type": "CHAR", "value": "ready"}]
        , "tables": [{"name": "RESULTS", "type": "ROW"}]
        """
      })
  void bindsValidRequestsWithTheDefaultRuntimeValidator(String parameters) {
    var context = contextWithParameters(parameters);

    assertThatCode(() -> context.bindVariables(RFCConnectorRequest.class))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsMalformedTableBeforeAccessingSap() {
    var context = contextWithParameters(", \"tables\": [{\"name\": \"RESULTS\"}]");

    try (var destination = mockStatic(DestinationProvider.class)) {
      assertThatThrownBy(() -> new RFCConnector().execute(context))
          .isInstanceOf(ConnectorInputException.class)
          .hasMessageContaining("every entry of the tables parameter must have a name and type");
      destination.verifyNoInteractions();
    }
  }

  private static JobHandlerContext contextWithParameters(String parameters) {
    var job = mock(ActivatedJob.class);
    when(job.getVariables())
        .thenReturn(
            """
            {"destination": "test-destination", "moduleType": "rfm", "moduleName": "TEST"%s}
            """
                .formatted(parameters));
    return new JobHandlerContext(
        job,
        mock(SecretProvider.class),
        RUNTIME_VALIDATOR,
        null,
        ConnectorsObjectMapperSupplier.getCopy(),
        SecretFilter.allowOnly(List.of()),
        IntrinsicFunctionAllowList.allowNone());
  }
}
