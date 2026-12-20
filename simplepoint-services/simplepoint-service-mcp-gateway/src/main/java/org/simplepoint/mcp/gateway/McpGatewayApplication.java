package org.simplepoint.mcp.gateway;

import org.simplepoint.platform.composition.spring.EnablePlatformModules;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/** Modular independent MCP Gateway process selecting the mcp-gateway protocol module. */
@SpringBootApplication(scanBasePackageClasses = McpGatewayApplication.class)
@EnablePlatformModules({"mcp-gateway"})
@EnableMethodSecurity
public class McpGatewayApplication {

  /** Starts the modular MCP Gateway. */
  public static void main(final String[] args) {
    SpringApplication.run(McpGatewayApplication.class, args);
  }
}
