package io.camunda.connector.sap.rfc.model;

/**
 * An IMPORTING parameter.
 *
 * @param isReturn if true, the parameter is evaluated for error messages (e.g. a RETURN structure)
 */
public record Importing(String name, String type, Boolean isReturn) {}
