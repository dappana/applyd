package dev.dappana.applyd.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application settings bound from the {@code app.*} section of application.yml.
 */
@ConfigurationProperties("app")
public record AppProperties(String baseUrl, String tokenEncryptionKey, String jwtSigningKey, OAuth oauth) {

	public AppProperties {
		if (baseUrl == null || baseUrl.isBlank()) {
			baseUrl = "http://localhost:8080";
		}
		baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
		if (oauth == null) {
			oauth = new OAuth(null, null, false, null, null);
		}
	}

	/** The MCP resource identifier advertised to clients (RFC 9728 / RFC 8707). */
	public String mcpResourceUrl() {
		return baseUrl + "/mcp";
	}

	public record OAuth(Duration accessTokenTtl, Duration refreshTokenTtl, boolean allowLoopbackRedirectUris,
			List<String> allowedRedirectUris, List<StaticClient> clients) {

		public OAuth {
			accessTokenTtl = accessTokenTtl != null ? accessTokenTtl : Duration.ofHours(1);
			refreshTokenTtl = refreshTokenTtl != null ? refreshTokenTtl : Duration.ofDays(30);
			allowedRedirectUris = allowedRedirectUris != null ? List.copyOf(allowedRedirectUris) : List.of();
			clients = clients != null ? List.copyOf(clients) : List.of();
		}

	}

	/** A pre-registered confidential OAuth client (e.g. ChatGPT configured in the OpenAI developer portal). */
	public record StaticClient(String clientId, String clientSecret, List<String> redirectUris) {

		public StaticClient {
			redirectUris = redirectUris != null ? List.copyOf(redirectUris) : List.of();
		}

	}

}
