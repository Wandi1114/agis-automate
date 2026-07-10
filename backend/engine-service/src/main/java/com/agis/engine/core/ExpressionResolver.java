package com.agis.engine.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
import com.fasterxml.jackson.databind.node.DoubleNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves {@code {{path}}} templates against a {@link RunContext} and evaluates
 * step conditions. Deliberately small: dotted paths, comparison operators and
 * {@code &&}/{@code ||} — not a scripting language.
 */
@Component
public class ExpressionResolver {

    private static final Pattern TEMPLATE = Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*}}");

    /** Deep-resolves every string template inside a JSON tree. */
    public JsonNode resolve(JsonNode template, RunContext ctx) {
        if (template == null) {
            return JsonNodeFactory.instance.objectNode();
        }
        if (template.isTextual()) {
            return resolveText(template.asText(), ctx);
        }
        if (template.isObject()) {
            ObjectNode result = JsonNodeFactory.instance.objectNode();
            for (Iterator<Map.Entry<String, JsonNode>> it = template.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> entry = it.next();
                result.set(entry.getKey(), resolve(entry.getValue(), ctx));
            }
            return result;
        }
        if (template.isArray()) {
            ArrayNode result = JsonNodeFactory.instance.arrayNode();
            for (JsonNode child : template) {
                result.add(resolve(child, ctx));
            }
            return result;
        }
        return template;
    }

    /** A string that is exactly one template returns the referenced node; otherwise interpolates. */
    public JsonNode resolveText(String text, RunContext ctx) {
        Matcher exact = TEMPLATE.matcher(text.trim());
        if (exact.matches()) {
            return ctx.lookup(exact.group(1));
        }
        Matcher m = TEMPLATE.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            JsonNode value = ctx.lookup(m.group(1));
            String replacement = value.isTextual() ? value.asText() : value.toString();
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return TextNode.valueOf(sb.toString());
    }

    /** Evaluates {@code a || b && c} left-to-right; no parentheses support. */
    public boolean evalCondition(String condition, RunContext ctx) {
        if (condition == null || condition.isBlank()) {
            throw new EngineException("Empty condition");
        }
        for (String orPart : condition.split("\\|\\|")) {
            boolean allTrue = true;
            for (String andPart : orPart.split("&&")) {
                if (!evalComparison(andPart.trim(), ctx)) {
                    allTrue = false;
                    break;
                }
            }
            if (allTrue) {
                return true;
            }
        }
        return false;
    }

    private static final String[] OPERATORS = {">=", "<=", "==", "!=", " contains ", ">", "<"};

    private boolean evalComparison(String expr, RunContext ctx) {
        for (String op : OPERATORS) {
            int idx = expr.indexOf(op);
            if (idx > 0) {
                JsonNode left = evalOperand(expr.substring(0, idx).trim(), ctx);
                JsonNode right = evalOperand(expr.substring(idx + op.length()).trim(), ctx);
                return compare(left, right, op.trim(), expr);
            }
        }
        // no operator: truthiness of a single operand
        JsonNode value = evalOperand(expr, ctx);
        return truthy(value);
    }

    private JsonNode evalOperand(String operand, RunContext ctx) {
        Matcher template = TEMPLATE.matcher(operand);
        if (template.matches()) {
            return ctx.lookup(template.group(1));
        }
        if ((operand.startsWith("'") && operand.endsWith("'") && operand.length() >= 2)
                || (operand.startsWith("\"") && operand.endsWith("\"") && operand.length() >= 2)) {
            return TextNode.valueOf(operand.substring(1, operand.length() - 1));
        }
        if ("true".equals(operand) || "false".equals(operand)) {
            return BooleanNode.valueOf(Boolean.parseBoolean(operand));
        }
        if ("null".equals(operand)) {
            return JsonNodeFactory.instance.nullNode();
        }
        try {
            return DoubleNode.valueOf(Double.parseDouble(operand));
        } catch (NumberFormatException ignored) {
            return TextNode.valueOf(operand);
        }
    }

    private boolean compare(JsonNode left, JsonNode right, String op, String expr) {
        switch (op) {
            case "==":
                return nodesEqual(left, right);
            case "!=":
                return !nodesEqual(left, right);
            case "contains":
                if (left.isArray()) {
                    for (JsonNode child : left) {
                        if (nodesEqual(child, right)) {
                            return true;
                        }
                    }
                    return false;
                }
                return asText(left).contains(asText(right));
            default: {
                Double l = asNumber(left);
                Double r = asNumber(right);
                if (l == null || r == null) {
                    throw new EngineException("Cannot compare non-numeric values in '" + expr + "'");
                }
                return switch (op) {
                    case ">" -> l > r;
                    case "<" -> l < r;
                    case ">=" -> l >= r;
                    case "<=" -> l <= r;
                    default -> throw new EngineException("Unsupported operator '" + op + "'");
                };
            }
        }
    }

    private static boolean nodesEqual(JsonNode a, JsonNode b) {
        Double na = asNumber(a);
        Double nb = asNumber(b);
        if (na != null && nb != null) {
            return na.doubleValue() == nb.doubleValue();
        }
        if (a.isTextual() || b.isTextual()) {
            return asText(a).equals(asText(b));
        }
        return a.equals(b);
    }

    private static Double asNumber(JsonNode node) {
        if (node.isNumber()) {
            return node.asDouble();
        }
        if (node.isTextual()) {
            try {
                return Double.parseDouble(node.asText());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String asText(JsonNode node) {
        return node.isTextual() ? node.asText() : node.toString();
    }

    private static boolean truthy(JsonNode value) {
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        if (value.isNumber()) {
            return value.asDouble() != 0;
        }
        if (value.isTextual()) {
            return !value.asText().isEmpty();
        }
        if (value.isNull() || value.isMissingNode()) {
            return false;
        }
        return value.size() > 0 || value.isObject() || value.isArray() ? !value.isEmpty() : true;
    }
}
