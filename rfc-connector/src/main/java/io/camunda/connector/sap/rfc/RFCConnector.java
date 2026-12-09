package io.camunda.connector.sap.rfc;

import com.sap.cloud.sdk.cloudplatform.connectivity.Destination;
import com.sap.cloud.sdk.result.ResultElement;
import com.sap.cloud.sdk.s4hana.connectivity.exception.RequestExecutionException;
import com.sap.cloud.sdk.s4hana.connectivity.exception.RequestSerializationException;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.AbstractRemoteFunctionRequest;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.AbstractRemoteFunctionRequestResult;
import com.sap.conn.jco.JCoRuntimeException;
import io.camunda.connector.api.annotation.OutboundConnector;
import io.camunda.connector.api.error.ConnectorException;
import io.camunda.connector.api.outbound.OutboundConnectorContext;
import io.camunda.connector.api.outbound.OutboundConnectorFunction;
import io.camunda.connector.generator.java.annotation.ElementTemplate;
import io.camunda.connector.sap.rfc.model.*;
import io.camunda.connector.sap.rfc.model.validator.CustomValidationProvider;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@SuppressWarnings({"deprecation", "rawtypes"})
@OutboundConnector(
    name = "SAPRFCOUTBOUNDCONNECTOR",
    inputVariables = {
      "destination",
      "moduleName",
      "moduleType",
      "exporting",
      "importing",
      "changing",
      "tables"
    },
    type = "io.camunda:sap:rfc:outbound:1")
@ElementTemplate(
    id = "io.camunda.connector.sap.rfc.outbound.v1",
    name = "SAP RFC connector",
    version = 2,
    icon = "sap-rfc-connector-outbound.svg",
    documentationRef = "https://docs.camunda.io/xxx",
    inputDataClass = RFCConnectorRequest.class)
public class RFCConnector implements OutboundConnectorFunction {

  private static final Logger LOGGER = LoggerFactory.getLogger(RFCConnector.class);

  @Override
  public Object execute(OutboundConnectorContext context) {
    RFCConnectorRequest request = context.bindVariables(RFCConnectorRequest.class);
    // note: the connector-specific checks are invoked explicitly, as the connector runtime
    // decides on its own which ValidationProvider .bindVariables uses
    new CustomValidationProvider().validate(request);
    return executeRequest(request);
  }

  private Object executeRequest(RFCConnectorRequest request) {
    //> built first, so that invalid input is reported without contacting the destination service;
    //> deliberately outside the try block below, to keep its ConnectorInputException as is
    AbstractRemoteFunctionRequest req = RequestMapper.toSdkRequest(request);

    Destination destination = DestinationProvider.getDestination(request.destination());
    LOGGER.debug("Destination {}: {}", request.destination(), destination.getPropertyNames());

    //> TODO: relay via element template
    //    try {
    //      RemoteFunctionCache.clearCache(destination);
    //    } catch (RemoteFunctionException e) {
    //      throw new RuntimeException(e);
    //    }

    try {

      LOGGER.debug(
          "RFC request start at {}",
          LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss:SSS")));
      AbstractRemoteFunctionRequestResult result =
          (AbstractRemoteFunctionRequestResult) req.execute(destination);

      LOGGER.debug(
          "RFC request finished at {}",
          LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss:SSS")));
      var _r = buildResponse(request, result);

      return request.moduleType().equals("bapi")
          ? new BapiConnectorResponse(
              ((JSONObject) _r.get("tables")).toMap(), ((JSONObject) _r.get("importing")).toMap())
          : new RfmConnectorResponse(
              ((JSONObject) _r.get("tables")).toMap(),
              ((JSONObject) _r.get("importing")).toMap(),
              ((JSONObject) _r.get("changing")).toMap());

    } catch (RequestSerializationException e) {
      throw new ConnectorException(
          ErrorCodes.REQUEST_SERIALIZATION_ERROR.name(),
          buildErrorMsg(e, "Request serialization error: "),
          e);
    } catch (RequestExecutionException e) {
      throw new ConnectorException(
          ErrorCodes.REQUEST_EXECUTION_ERROR.name(),
          buildErrorMsg(e, "Request execution error: "),
          e);
    } catch (JCoRuntimeException e) {
      throw new ConnectorException(
          ErrorCodes.JCO_RUNTIME_ERROR.name(), buildErrorMsg(e, "JCo runtime error: "), e);
    } catch (Exception e) {
      throw new ConnectorException(
          ErrorCodes.GENERIC_ERROR.name(), buildErrorMsg(e, "Unknown error: "), e);
    }
  }

  private static String buildErrorMsg(Exception e, String prefix) {
    String msg = !prefix.isBlank() ? prefix + e.getMessage() : prefix;
    msg += e.getCause() != null ? " caused by: " + e.getCause().getMessage() : "";
    return msg;
  }

  static JSONObject buildResponse(
      RFCConnectorRequest request, AbstractRemoteFunctionRequestResult result) {

    var finalResult = new JSONObject();

    var tablesNode = new JSONObject();
    if (request.tables() != null && request.tables().length > 0) {
      LOGGER.debug("received {} TABLES", request.tables().length);
      for (Tables t :
          Arrays.stream(request.tables())
              .filter(x -> !Boolean.TRUE.equals(x.isReturn()))
              .toArray(Tables[]::new)) { //> we only want the "non-returntables"
        var _t = result.get(t.name()).getAsCollection().asList(HashMap.class);
        tablesNode.put(t.name(), _t);
      }
    }
    finalResult.put("tables", tablesNode);

    var importingNode = new JSONObject();
    if (request.importing() != null && request.importing().length > 0) {
      LOGGER.debug("received {} IMPORTING", request.importing().length);
      for (Importing i : request.importing()) {
        Object _i = toResponseValue(result.get(i.name()), "importing", i.name());
        importingNode.put(i.name(), _i);
      }
    }
    finalResult.put("importing", importingNode);

    // only with RFMs
    var changingNode = new JSONObject();
    if (request.changing() != null && request.changing().length > 0) {
      LOGGER.debug("received {} CHANGING", request.changing().length);
      for (Changing c : request.changing()) {
        Object _c = toResponseValue(result.get(c.name()), "changing", c.name());
        changingNode.put(c.name(), _c);
      }
    }
    finalResult.put("changing", changingNode);

    return finalResult;
  }

  //> tables are returned as lists, atomic values as strings, structures in their string form
  private static Object toResponseValue(ResultElement resultItem, String kind, String name) {
    if (resultItem.isResultCollection()) {
      return resultItem.getAsCollection().asList(HashMap.class);
    } else if (resultItem.isResultPrimitive()) {
      return resultItem.getAsPrimitive().asString();
    } else if (resultItem.isResultObject()) {
      return resultItem.getAsObject().toString();
    }
    throw new ConnectorException(
        ErrorCodes.REQUEST_SERIALIZATION_ERROR.name(),
        "Unknown result type for " + kind + " parameter: " + name);
  }
}
