package io.camunda.connector.sap.rfc.model;

import io.camunda.connector.generator.java.annotation.FeelMode;
import io.camunda.connector.generator.java.annotation.TemplateProperty;
import jakarta.validation.constraints.NotEmpty;

// note: the regex constraints on the list parameters are element template constraints only
// (checked by the Modeler). They must not be jakarta.validation @Pattern annotations: those only
// apply to character sequences and make the runtime's default validator reject every request.
// The content of the lists is checked by the CustomValidationProvider and the RequestMapper.
public record RFCConnectorRequest(
    @TemplateProperty(
            label = "BTP destination name",
            description = "BTP destination pointing to the SAP System to connect to (e.g. a4h)",
            feel = FeelMode.optional)
        @NotEmpty
        String destination,
    @TemplateProperty(
            label = "BAPI or RFC?",
            type = TemplateProperty.PropertyType.Dropdown,
            defaultValue = "bapi",
            choices = {
              @TemplateProperty.DropdownPropertyChoice(value = "bapi", label = "BAPI"),
              @TemplateProperty.DropdownPropertyChoice(value = "rfm", label = "RFM"),
            },
            constraints = @TemplateProperty.PropertyConstraints(notEmpty = true))
        String moduleType,
    @TemplateProperty(label = "BAPI/module name", feel = FeelMode.optional) @NotEmpty
        String moduleName,
    @TemplateProperty(
            label = "exporting parameter",
            description =
                "variables to send to the module/BAPI; 'value' can be a scalar, a context (structure) or a list of contexts (table)",
            feel = FeelMode.optional,
            optional = true,
            defaultValue = "=[{name:\"param\", type:\"type\", value:\"value\"}]",
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value = RFCConnectorRequest.FEEL_EXPRESSION_PATTERN,
                            message = RFCConnectorRequest.VALUE_LIST_MESSAGE)))
        Exporting[] exporting,
    @TemplateProperty(
            label = "importing parameter",
            description =
                "which variables the module/BAPI returns should be picked up; set 'isReturn' to true for a RETURN structure so that error messages fail the call",
            feel = FeelMode.optional,
            optional = true,
            defaultValue = "=[{name:\"param\", type:\"type\"}]",
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value = RFCConnectorRequest.FEEL_EXPRESSION_PATTERN,
                            message = RFCConnectorRequest.IMPORTING_LIST_MESSAGE)))
        Importing[] importing,
    @TemplateProperty(
            label = "changing parameter",
            description =
                "which variables the module/BAPI receives and returns should be processed; 'value' can be a scalar, a context (structure) or a list of contexts (table)",
            feel = FeelMode.optional,
            optional = true,
            defaultValue = "=[{name:\"param\", type:\"type\", value:\"value\"}]",
            condition =
                @TemplateProperty.PropertyCondition(property = "moduleType", equals = "rfm"),
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value = RFCConnectorRequest.FEEL_EXPRESSION_PATTERN,
                            message = RFCConnectorRequest.VALUE_LIST_MESSAGE)))
        Changing[] changing,
    @TemplateProperty(
            label = "tables parameter",
            description =
                "which tables the module/BAPI receives and returns should be managed; use 'rows' (list of contexts) to send table data,\n for RETURN table BAPIRET2, set 'isReturn' to true",
            feel = FeelMode.optional,
            optional = true,
            type = TemplateProperty.PropertyType.String,
            defaultValue =
                "=[{name:\"table\", type: \"some_type\"},{name:\"BAPIRET2\", isReturn:true}]",
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value = RFCConnectorRequest.FEEL_EXPRESSION_PATTERN,
                            message = RFCConnectorRequest.TABLES_LIST_MESSAGE)))
        Tables[] tables) {

  /**
   * Empty, or any FEEL expression (a list literal, a variable, a function call, ...). The Modeler
   * cannot evaluate the expression, so it only checks for the leading '='; the entries of the
   * resulting list are validated by the connector.
   */
  static final String FEEL_EXPRESSION_PATTERN = "^\\s*(=[\\s\\S]+)?\\s*$";

  /** exporting and changing */
  static final String VALUE_LIST_MESSAGE =
      "must be a FEEL expression resulting in a list, e.g. =[{name:\"param\", type:\"type\", value:\"value\"}]";

  static final String IMPORTING_LIST_MESSAGE =
      "must be a FEEL expression resulting in a list, e.g. =[{name:\"param\", type:\"type\"}]";

  static final String TABLES_LIST_MESSAGE =
      "must be a FEEL expression resulting in a list, e.g. =[{name:\"table\", type:\"type\", rows:[{FIELD:\"value\"}]}]";
}
