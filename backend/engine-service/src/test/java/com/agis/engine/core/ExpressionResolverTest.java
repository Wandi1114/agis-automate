package com.agis.engine.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExpressionResolverTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ExpressionResolver resolver = new ExpressionResolver();
    private RunContext ctx;

    @BeforeEach
    void setUp() throws Exception {
        ctx = new RunContext(mapper.readTree("""
                {"source": "webhook", "count": 3}
                """));
        ctx.putStepOutput("fetch", mapper.readTree("""
                { "status": 200,
                  "body": { "count": 2, "name": "agis",
                            "errors": [ {"message": "boom"}, {"message": "bang"} ],
                            "tags": ["a", "b"] } }
                """));
    }

    @Test
    void wholeTemplateReturnsReferencedNode() {
        JsonNode result = resolver.resolveText("{{steps.fetch.body.errors}}", ctx);
        assertThat(result.isArray()).isTrue();
        assertThat(result).hasSize(2);
    }

    @Test
    void navigatesArrayIndexes() {
        assertThat(resolver.resolveText("{{steps.fetch.body.errors[1].message}}", ctx).asText())
                .isEqualTo("bang");
    }

    @Test
    void interpolatesIntoStrings() {
        JsonNode result = resolver.resolveText(
                "Found {{steps.fetch.body.count}} errors in {{steps.fetch.body.name}}", ctx);
        assertThat(result.asText()).isEqualTo("Found 2 errors in agis");
    }

    @Test
    void resolvesTriggerData() {
        assertThat(resolver.resolveText("{{trigger.source}}", ctx).asText()).isEqualTo("webhook");
    }

    @Test
    void deepResolvesObjectTemplates() throws Exception {
        JsonNode template = mapper.readTree("""
                { "summary": "Error: {{steps.fetch.body.errors[0].message}}",
                  "nested": { "count": "{{steps.fetch.body.count}}" },
                  "list": ["{{steps.fetch.body.name}}"] }
                """);
        JsonNode result = resolver.resolve(template, ctx);
        assertThat(result.get("summary").asText()).isEqualTo("Error: boom");
        assertThat(result.get("nested").get("count").asInt()).isEqualTo(2);
        assertThat(result.get("list").get(0).asText()).isEqualTo("agis");
    }

    @Test
    void missingPathThrowsWithClearMessage() {
        assertThatThrownBy(() -> resolver.resolveText("{{steps.ghost.body}}", ctx))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("ghost");
    }

    @Test
    void itemAndIndexResolveInChildScope() throws Exception {
        RunContext child = ctx.childScope(mapper.readTree("{\"message\": \"boom\"}"), 4);
        assertThat(resolver.resolveText("{{item.message}}", child).asText()).isEqualTo("boom");
        assertThat(resolver.resolveText("{{index}}", child).asInt()).isEqualTo(4);
    }

    @Test
    void itemOutsideLoopThrows() {
        assertThatThrownBy(() -> resolver.resolveText("{{item.message}}", ctx))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("outside a foreach");
    }

    @Test
    void comparisonOperators() {
        assertThat(resolver.evalCondition("{{steps.fetch.body.count}} > 0", ctx)).isTrue();
        assertThat(resolver.evalCondition("{{steps.fetch.body.count}} > 5", ctx)).isFalse();
        assertThat(resolver.evalCondition("{{steps.fetch.body.count}} >= 2", ctx)).isTrue();
        assertThat(resolver.evalCondition("{{steps.fetch.body.count}} <= 1", ctx)).isFalse();
        assertThat(resolver.evalCondition("{{steps.fetch.body.count}} == 2", ctx)).isTrue();
        assertThat(resolver.evalCondition("{{steps.fetch.body.count}} != 2", ctx)).isFalse();
        assertThat(resolver.evalCondition("{{steps.fetch.body.name}} == 'agis'", ctx)).isTrue();
        assertThat(resolver.evalCondition("{{steps.fetch.status}} == 200", ctx)).isTrue();
    }

    @Test
    void containsOperator() {
        assertThat(resolver.evalCondition("{{steps.fetch.body.tags}} contains 'a'", ctx)).isTrue();
        assertThat(resolver.evalCondition("{{steps.fetch.body.tags}} contains 'z'", ctx)).isFalse();
        assertThat(resolver.evalCondition("{{steps.fetch.body.name}} contains 'gi'", ctx)).isTrue();
    }

    @Test
    void logicalOperators() {
        assertThat(resolver.evalCondition(
                "{{steps.fetch.body.count}} > 0 && {{steps.fetch.status}} == 200", ctx)).isTrue();
        assertThat(resolver.evalCondition(
                "{{steps.fetch.body.count}} > 5 || {{steps.fetch.status}} == 200", ctx)).isTrue();
        assertThat(resolver.evalCondition(
                "{{steps.fetch.body.count}} > 5 && {{steps.fetch.status}} == 200", ctx)).isFalse();
    }
}
