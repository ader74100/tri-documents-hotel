package ch.hotel.tri.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Déclare les outils en lecture seule exposés par le serveur MCP (/mcp, protégé par le jeton MCP_JETON). */
@Configuration
public class ServeurMcp {

    @Bean
    ToolCallbackProvider outilsMcp(OutilsDocuments outils) {
        return MethodToolCallbackProvider.builder().toolObjects(outils).build();
    }
}
