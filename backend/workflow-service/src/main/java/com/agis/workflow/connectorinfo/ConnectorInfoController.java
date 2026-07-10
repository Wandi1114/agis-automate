package com.agis.workflow.connectorinfo;

import com.agis.common.catalog.ConnectorCatalog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/connectors")
public class ConnectorInfoController {

    @GetMapping
    public List<ConnectorCatalog.ConnectorInfo> list() {
        return ConnectorCatalog.CONNECTORS;
    }
}
