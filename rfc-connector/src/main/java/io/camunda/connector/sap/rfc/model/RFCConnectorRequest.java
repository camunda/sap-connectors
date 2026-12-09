package io.camunda.connector.sap.rfc.model;

import io.camunda.connector.generator.java.annotation.FeelMode;
import io.camunda.connector.generator.java.annotation.TemplateProperty;
import jakarta.validation.constraints.NotEmpty;

// note: the regex constraints on the list parameters are element template constraints only
// (checked by the Modeler). They must not be jakarta.validation @Pattern annotations: those only
// apply to character sequences and make the runtime's default validator reject every request.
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
            description = "variables to send to the the module/BAPI",
            feel = FeelMode.optional,
            optional = true,
            defaultValue = "=[{name:\"param\", type:\"type\", value:\"value\"}]",
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value =
                                "^\\s*(=\\[\\s*(\\{\\s*name\\s*:\\s*[^,{}]*,\\s*type\\s*:\\s*[^,{}]*,\\s*value\\s*:\\s*[^,{}]*\\}\\s*(,\\s*\\{\\s*name\\s*:\\s*[^,{}]*,\\s*type\\s*:\\s*[^,{}]*,\\s*value\\s*:\\s*[^,{}]*\\}\\s*)*)?\\s*\\])?\\s*$",
                            message =
                                "must be an array list with each entry having 'name', 'type' and 'value' keys")))
        Exporting[] exporting,
    @TemplateProperty(
            label = "importing parameter",
            description = "which variables the module/BAPI returns should be picked up",
            feel = FeelMode.optional,
            optional = true,
            defaultValue = "=[{name:\"param\", type:\"type\"}]",
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value =
                                "^\\s*(=\\[\\s*(\\{\\s*name\\s*:\\s*[^,{}]*,\\s*type\\s*:\\s*[^,{}]*\\}\\s*(,\\s*\\{\\s*name\\s*:\\s*[^,{}]*,\\s*type\\s*:\\s*[^,{}]*\\}\\s*)*)?\\s*\\])?\\s*$",
                            message =
                                "must be an array list with each entry having 'name' and 'type' keys")))
        Importing[] importing,
    @TemplateProperty(
            label = "changing parameter",
            description =
                "which variables the module/BAPI receives and returns should be processed",
            feel = FeelMode.optional,
            optional = true,
            defaultValue = "=[{name:\"param\", type:\"type\", value:\"value\"}]",
            condition =
                @TemplateProperty.PropertyCondition(property = "moduleType", equals = "rfm"),
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value =
                                "^\\s*(=\\[\\s*(\\{\\s*name\\s*:\\s*[^,{}]*,\\s*type\\s*:\\s*[^,{}]*(,\\s*value\\s*:\\s*[^,{}]*?)?\\}\\s*(,\\s*\\{\\s*name\\s*:\\s*[^,{}]*,\\s*type\\s*:\\s*[^,{}]*(,\\s*value\\s*:\\s*[^,{}]*?)?\\}\\s*)*)?\\s*\\])?\\s*$",
                            message =
                                "must be an array list with each entry having 'name', 'type' and (optional) 'value' keys")))
        Changing[] changing,
    @TemplateProperty(
            label = "tables parameter",
            description =
                "which tables the module/BAPI receives and returns should be managed,\n for RETURN table BAPIRET2, set 'isReturn' to true",
            feel = FeelMode.optional,
            optional = true,
            type = TemplateProperty.PropertyType.String,
            defaultValue =
                "=[{name:\"table\", type: \"some_type\"},{name:\"BAPIRET2\", isReturn:true}]",
            constraints =
                @TemplateProperty.PropertyConstraints(
                    pattern =
                        @TemplateProperty.Pattern(
                            value =
                                "^\\s*(=\\[\\s*(\\{\\s*name\\s*:\\s*[^,{}]*,\\s*(type\\s*:\\s*[^,{}]*|isReturn\\s*:\\s*true)\\s*\\}\\s*(,\\s*\\{\\s*name\\s*:\\s*[^,{}]*,\\s*(type\\s*:\\s*[^,{}]*|isReturn\\s*:\\s*true)\\s*\\}\\s*)*)?\\s*\\])?\\s*$",
                            message =
                                "must be an array list with each entry having 'name'; type and isReturn are mutually exclusive")))
        Tables[] tables) {}
