package com.sap.cloud.sdk.s4hana.connectivity.rfc;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Test helper that exposes the parameters of an SAP Cloud SDK remote function request as plain Java
 * collections.
 *
 * <p>It lives in the SDK's package on purpose: the request's parameter list and its value types are
 * package-private, and there is no public way to inspect a request before it is executed.
 */
@SuppressWarnings({"deprecation", "rawtypes"})
public final class RequestInspector {

  private RequestInspector() {}

  /**
   * @return one map per parameter, in the order they were added, with the keys {@code kind}
   *     (EXPORTING, IMPORTING, CHANGING, TABLES), {@code name} and {@code value}. The value is the
   *     raw value for fields, a {@code Map} for structures and a {@code List} of {@code Map}s for
   *     tables.
   */
  public static List<Map<String, Object>> parameters(AbstractRemoteFunctionRequest<?, ?> request) {
    List<Map<String, Object>> result = new ArrayList<>();
    for (Parameter parameter : request.getParameters()) {
      Value<?> value = parameter.getParameterValue();
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("kind", parameter.getParameterKind().name());
      entry.put("name", value.getName());
      entry.put("value", plain(value));
      result.add(entry);
    }
    return result;
  }

  /**
   * @return the names of the parameters the SDK evaluates for error messages
   */
  @SuppressWarnings("unchecked")
  public static Set<String> returnParameterNames(AbstractRemoteFunctionRequest<?, ?> request) {
    try {
      Field field = AbstractRemoteFunctionRequest.class.getDeclaredField("returnParameterNames");
      field.setAccessible(true);
      return new LinkedHashSet<>((Set<String>) field.get(request));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Object plain(Value<?> value) {
    return switch (value.getValueType()) {
      case FIELD -> value.getValue();
      case STRUCTURE -> structure(value.getAsStructure());
      case TABLE -> {
        List<Object> rows = new ArrayList<>();
        for (List<Value<?>> row : value.getAsTable()) {
          rows.add(structure(row));
        }
        yield rows;
      }
    };
  }

  private static Map<String, Object> structure(List<Value<?>> values) {
    Map<String, Object> result = new LinkedHashMap<>();
    for (Value<?> item : values) {
      result.put(item.getName(), plain(item));
    }
    return result;
  }
}
