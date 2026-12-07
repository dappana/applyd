package dev.dappana.applyd.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the {@code @Tool} methods with the MCP server.
 */
@Configuration(proxyBeanMethods = false)
class McpToolsConfig {

	@Bean
	ToolCallbackProvider applydToolCallbacks(ApplydMcpTools tools) {
		return MethodToolCallbackProvider.builder().toolObjects(tools).build();
	}

}
