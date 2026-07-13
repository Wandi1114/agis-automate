package com.agis.engine.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything an expression can reference during a run: {@code trigger},
 * {@code steps.<id>} (outputs of completed steps), {@code vars.<name>}
 * (user-defined variables), and inside a foreach body, {@code item} / {@code index}.
 * Step outputs and variables are shared across scopes; item/index are looked up in
 * the nearest enclosing loop scope.
 */
public class RunContext {

    private static final Pattern INDEX = Pattern.compile("^([^\\[]*)((\\[\\d+])*)$");

    private final ObjectNode steps;
    private final ObjectNode vars;
    private final JsonNode trigger;
    private final RunContext parent;
    private final JsonNode item;
    private final Integer index;

    public RunContext(JsonNode trigger) {
        this.steps = JsonNodeFactory.instance.objectNode();
        this.vars = JsonNodeFactory.instance.objectNode();
        this.trigger = trigger == null ? JsonNodeFactory.instance.nullNode() : trigger;
        this.parent = null;
        this.item = null;
        this.index = null;
    }

    private RunContext(RunContext parent, JsonNode item, int index) {
        this.steps = parent.steps;
        this.vars = parent.vars;
        this.trigger = parent.trigger;
        this.parent = parent;
        this.item = item;
        this.index = index;
    }

    public RunContext childScope(JsonNode item, int index) {
        return new RunContext(this, item, index);
    }

    public void putStepOutput(String stepId, JsonNode output) {
        steps.set(stepId, output == null ? JsonNodeFactory.instance.nullNode() : output);
    }

    /** Declares a variable (run start) or overwrites it (control.setVariable). */
    public void declareVariable(String name, JsonNode value) {
        vars.set(name, value == null ? JsonNodeFactory.instance.nullNode() : value);
    }

    /** Assigns a declared variable; unknown names fail so typos surface early. */
    public void setVariable(String name, JsonNode value) {
        if (!vars.has(name)) {
            throw new EngineException("Variable '" + name + "' is not declared in the workflow's 'variables'");
        }
        declareVariable(name, value);
    }

    /**
     * Navigates a dotted path like {@code steps.fetch.body.items[0].name}.
     * Throws {@link EngineException} when the path does not resolve.
     */
    public JsonNode lookup(String path) {
        String[] tokens = path.trim().split("\\.");
        JsonNode current = rootOf(tokens[0], path);
        for (int i = 1; i < tokens.length; i++) {
            current = navigate(current, tokens[i], path);
        }
        return current;
    }

    private JsonNode rootOf(String token, String fullPath) {
        Matcher m = INDEX.matcher(token);
        if (!m.matches()) {
            throw new EngineException("Invalid expression path: " + fullPath);
        }
        String name = m.group(1);
        JsonNode base = switch (name) {
            case "trigger" -> trigger;
            case "steps" -> steps;
            case "vars" -> vars;
            case "item" -> nearestItem(fullPath);
            case "index" -> nearestIndex(fullPath);
            default -> throw new EngineException(
                    "Unknown reference '" + name + "' in expression '" + fullPath
                            + "' (expected trigger, steps, vars, item or index)");
        };
        return applyIndexes(base, m.group(2), fullPath);
    }

    private JsonNode navigate(JsonNode current, String token, String fullPath) {
        Matcher m = INDEX.matcher(token);
        if (!m.matches()) {
            throw new EngineException("Invalid expression path: " + fullPath);
        }
        String field = m.group(1);
        JsonNode next = current.get(field);
        if (next == null) {
            throw new EngineException("Path '" + fullPath + "' does not resolve: no field '" + field + "'");
        }
        return applyIndexes(next, m.group(2), fullPath);
    }

    private JsonNode applyIndexes(JsonNode node, String indexes, String fullPath) {
        if (indexes == null || indexes.isEmpty()) {
            return node;
        }
        Matcher m = Pattern.compile("\\[(\\d+)]").matcher(indexes);
        while (m.find()) {
            int i = Integer.parseInt(m.group(1));
            if (!node.isArray() || node.size() <= i) {
                throw new EngineException("Path '" + fullPath + "' does not resolve: index " + i + " out of bounds");
            }
            node = node.get(i);
        }
        return node;
    }

    private JsonNode nearestItem(String fullPath) {
        for (RunContext ctx = this; ctx != null; ctx = ctx.parent) {
            if (ctx.item != null) {
                return ctx.item;
            }
        }
        throw new EngineException("'" + fullPath + "' used outside a foreach loop");
    }

    private JsonNode nearestIndex(String fullPath) {
        for (RunContext ctx = this; ctx != null; ctx = ctx.parent) {
            if (ctx.index != null) {
                return IntNode.valueOf(ctx.index);
            }
        }
        throw new EngineException("'" + fullPath + "' used outside a foreach loop");
    }
}
