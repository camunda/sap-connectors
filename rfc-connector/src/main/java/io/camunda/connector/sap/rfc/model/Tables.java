package io.camunda.connector.sap.rfc.model;

import java.util.List;
import java.util.Map;

/**
 * A TABLES parameter.
 *
 * @param rows optional rows to send to the module/BAPI; each row maps field names to values
 */
public record Tables(
    String name, String type, String value, Boolean isReturn, List<Map<String, Object>> rows) {}
