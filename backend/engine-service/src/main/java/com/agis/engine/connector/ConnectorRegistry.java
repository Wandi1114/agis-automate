package com.agis.engine.connector;

import com.agis.engine.core.EngineException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class ConnectorRegistry {

    private final Map<String, Connector> connectors;

    public ConnectorRegistry(List<Connector> connectors) {
        this.connectors = connectors.stream()
                .collect(Collectors.toUnmodifiableMap(Connector::type, Function.identity()));
    }

    public Connector get(String type) {
        Connector connector = connectors.get(type);
        if (connector == null) {
            throw new EngineException("No connector registered for step type '" + type + "'");
        }
        return connector;
    }
}
