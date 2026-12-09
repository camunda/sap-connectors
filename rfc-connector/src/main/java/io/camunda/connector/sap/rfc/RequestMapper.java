package io.camunda.connector.sap.rfc;

import com.sap.cloud.sdk.s4hana.connectivity.rfc.AbstractRemoteFunctionRequest;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.AbstractRemoteFunctionRequestResult;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.BapiRequest;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.Fields;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.ParameterFields;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.RfmRequest;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.Table;
import com.sap.cloud.sdk.s4hana.connectivity.rfc.TableRow;
import io.camunda.connector.api.error.ConnectorInputException;
import io.camunda.connector.sap.rfc.model.Changing;
import io.camunda.connector.sap.rfc.model.Exporting;
import io.camunda.connector.sap.rfc.model.Importing;
import io.camunda.connector.sap.rfc.model.RFCConnectorRequest;
import io.camunda.connector.sap.rfc.model.Tables;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.ArrayUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Maps the connector's request model to a remote function request of the SAP Cloud SDK.
 *
 * <p>A parameter value can be
 *
 * <ul>
 *   <li>a scalar (String, Boolean, Integer, Long, Double, BigInteger, BigDecimal), sent as a field,
 *   <li>a {@link Map} (FEEL context), sent as a structure, or
 *   <li>a {@link List} of {@link Map}s, sent as a table.
 * </ul>
 *
 * Structures and table rows may nest further structures and tables. Fields with a {@code null}
 * value are not sent, so they keep their initial value on the ABAP side.
 */
@SuppressWarnings("deprecation")
public final class RequestMapper {

  private static final Logger LOGGER = LoggerFactory.getLogger(RequestMapper.class);

  private RequestMapper() {}

  /**
   * @throws ConnectorInputException if a parameter value cannot be mapped
   */
  public static AbstractRemoteFunctionRequest<?, ?> toSdkRequest(RFCConnectorRequest request) {
    if ("bapi".equals(request.moduleType())) {
      LOGGER.debug("Building BAPI request for {}", request.moduleName());
      if (ArrayUtils.isNotEmpty(request.changing())) {
        throw new ConnectorInputException(
            "changing parameters are only supported for moduleType 'rfm'");
      }
      BapiRequest bapi = new BapiRequest(request.moduleName());
      exporting(bapi, request);
      importing(bapi, request);
      tables(bapi, request);
      return bapi;
    }

    LOGGER.debug("Building RFM request for {}", request.moduleName());
    RfmRequest rfm = new RfmRequest(request.moduleName());
    exporting(rfm, request);
    importing(rfm, request);
    changing(rfm, request);
    tables(rfm, request);
    return rfm;
  }

  //> what we're sending to the called module
  private static <
          R extends AbstractRemoteFunctionRequest<R, S>,
          S extends AbstractRemoteFunctionRequestResult<R, S>>
      void exporting(R rfc, RFCConnectorRequest request) {
    if (request.exporting() == null) {
      return;
    }
    LOGGER.debug("sending EXPORTING: {}", ArrayUtils.toString(request.exporting()));
    for (Exporting e : request.exporting()) {
      switch (e.value()) {
        case Map<?, ?> map ->
            fillStructure(rfc.withExportingFields(e.name(), e.type()), map, e.name());
        case List<?> list ->
            fillTable(rfc.withExportingTable(e.name(), e.type()), rows(list, e.name()), e.name());
        case String v -> rfc.withExporting(e.name(), e.type(), v);
        case Boolean v -> rfc.withExporting(e.name(), e.type(), v);
        case Integer v -> rfc.withExporting(e.name(), e.type(), v);
        case Long v -> rfc.withExporting(e.name(), e.type(), v);
        case Double v -> rfc.withExporting(e.name(), e.type(), v);
        case BigInteger v -> rfc.withExporting(e.name(), e.type(), v);
        case BigDecimal v -> rfc.withExporting(e.name(), e.type(), v);
        case null, default -> throw unsupported(e.name(), e.value());
      }
    }
  }

  //> what's expected back from the called module
  private static <
          R extends AbstractRemoteFunctionRequest<R, S>,
          S extends AbstractRemoteFunctionRequestResult<R, S>>
      void importing(R rfc, RFCConnectorRequest request) {
    if (request.importing() == null) {
      return;
    }
    LOGGER.debug("sending IMPORTING: {}", ArrayUtils.toString(request.importing()));
    for (Importing i : request.importing()) {
      if (Boolean.TRUE.equals(i.isReturn())) {
        //> the SDK evaluates this parameter for error messages
        rfc.withImportingAsReturn(i.name(), i.type());
      } else {
        rfc.withImporting(i.name(), i.type());
      }
    }
  }

  //> what we're both sending to and expecting back from the called module (RFMs only)
  private static void changing(RfmRequest rfm, RFCConnectorRequest request) {
    if (request.changing() == null) {
      return;
    }
    LOGGER.debug("sending CHANGING: {}", ArrayUtils.toString(request.changing()));
    for (Changing c : request.changing()) {
      switch (c.value()) {
        case null -> rfm.withChanging(c.name(), c.type());
        case Map<?, ?> map ->
            fillStructure(rfm.withChangingFields(c.name(), c.type()), map, c.name());
        case List<?> list ->
            fillTable(rfm.withChangingTable(c.name(), c.type()), rows(list, c.name()), c.name());
        case String v -> rfm.withChanging(c.name(), c.type(), v);
        case Boolean v -> rfm.withChanging(c.name(), c.type(), v);
        case Integer v -> rfm.withChanging(c.name(), c.type(), v);
        case Long v -> rfm.withChanging(c.name(), c.type(), v);
        case Double v -> rfm.withChanging(c.name(), c.type(), v);
        case BigInteger v -> rfm.withChanging(c.name(), c.type(), v);
        case BigDecimal v -> rfm.withChanging(c.name(), c.type(), v);
        default -> throw unsupported(c.name(), c.value());
      }
    }
  }

  //> tables we're sending to and/or expecting back from the called module
  private static <
          R extends AbstractRemoteFunctionRequest<R, S>,
          S extends AbstractRemoteFunctionRequestResult<R, S>>
      void tables(R rfc, RFCConnectorRequest request) {
    if (request.tables() == null) {
      return;
    }
    LOGGER.debug("sending TABLES: {}", ArrayUtils.toString(request.tables()));
    for (Tables t : request.tables()) {
      if (Boolean.TRUE.equals(t.isReturn())) {
        //> specific BAPIRET2 handling: 'name' denotes the type of the table parameter "RETURN"
        rfc.withTableAsReturn(t.name());
      } else {
        Table<R> table = rfc.withTable(t.name(), t.type());
        if (t.rows() != null) {
          fillTable(table, rows(t.rows(), t.name()), t.name());
        }
      }
    }
  }

  private static void fillTable(Table<?> table, List<Map<?, ?>> rows, String path) {
    for (int i = 0; i < rows.size(); i++) {
      fillRow(table.row(), rows.get(i), path + "[" + i + "]");
    }
  }

  private static void fillRow(TableRow<?> row, Map<?, ?> values, String path) {
    Fields scalars = Fields.fields();
    for (Map.Entry<?, ?> entry : values.entrySet()) {
      String name = String.valueOf(entry.getKey());
      String fieldPath = path + "." + name;
      switch (entry.getValue()) {
        case null -> {} //> not sent, keeps its initial value
        case Map<?, ?> map -> fillStructure(row.fields(name, null), map, fieldPath);
        case List<?> list -> fillTable(row.table(name, null), rows(list, fieldPath), fieldPath);
        default -> addScalar(scalars, name, entry.getValue(), fieldPath);
      }
    }
    if (!scalars.isEmpty()) {
      row.fields(scalars);
    }
  }

  private static void fillStructure(ParameterFields<?> structure, Map<?, ?> values, String path) {
    Fields scalars = Fields.fields();
    for (Map.Entry<?, ?> entry : values.entrySet()) {
      String name = String.valueOf(entry.getKey());
      String fieldPath = path + "." + name;
      switch (entry.getValue()) {
        case null -> {} //> not sent, keeps its initial value
        case Map<?, ?> map -> fillStructure(structure.fields(name, null), map, fieldPath);
        case List<?> list ->
            fillTable(structure.table(name, null), rows(list, fieldPath), fieldPath);
        default -> addScalar(scalars, name, entry.getValue(), fieldPath);
      }
    }
    if (!scalars.isEmpty()) {
      structure.fields(scalars);
    }
  }

  private static void addScalar(Fields fields, String name, Object value, String path) {
    switch (value) {
      case String v -> fields.field(name, null, v);
      case Boolean v -> fields.field(name, null, v);
      case Integer v -> fields.field(name, null, v);
      case Long v -> fields.field(name, null, v);
      case Double v -> fields.field(name, null, v);
      case BigInteger v -> fields.field(name, null, v);
      case BigDecimal v -> fields.field(name, null, v);
      default -> throw unsupported(path, value);
    }
  }

  private static List<Map<?, ?>> rows(List<?> list, String path) {
    if (!list.stream().allMatch(Map.class::isInstance)) {
      throw new ConnectorInputException("'" + path + "' must be a list of objects");
    }
    return list.stream().<Map<?, ?>>map(Map.class::cast).toList();
  }

  private static ConnectorInputException unsupported(String path, Object value) {
    return new ConnectorInputException(
        "unsupported value for '"
            + path
            + "': "
            + (value == null ? "null" : value.getClass().getName()));
  }
}
