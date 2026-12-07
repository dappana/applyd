package dev.dappana.applyd;

import java.security.Principal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.dappana.applyd.auth.AesTokenEncryptor;
import dev.dappana.applyd.auth.GoogleAccessTokenService;
import dev.dappana.applyd.drive.DriveFile;
import dev.dappana.applyd.drive.GoogleDriveService;
import dev.dappana.applyd.sheets.ApplicationRow;
import dev.dappana.applyd.sheets.ApplicationStatus;
import dev.dappana.applyd.sheets.GoogleSheetsService;
import dev.dappana.applyd.user.User;
import dev.dappana.applyd.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Boots the full application (embedded PostgreSQL, Google APIs mocked) and exercises the OAuth metadata,
 * dynamic client registration, public-client refresh tokens and the MCP tools over Streamable HTTP.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(EmbeddedPostgresConfig.class)
class ApplydIntegrationTest {

	private static final String CLAUDE_CALLBACK = "https://claude.ai/api/mcp/auth_callback";

	private static final ParameterizedTypeReference<Map<String, Object>> JSON_MAP = new ParameterizedTypeReference<>() {
	};

	@Value("${local.server.port}")
	int port;

	@Autowired
	UserRepository users;

	@Autowired
	AesTokenEncryptor encryptor;

	@Autowired
	RegisteredClientRepository clients;

	@Autowired
	OAuth2AuthorizationService authorizations;

	@Autowired
	JwtDecoder jwtDecoder;

	@MockitoBean
	GoogleAccessTokenService googleTokens;

	@MockitoBean
	GoogleSheetsService sheets;

	@MockitoBean
	GoogleDriveService drive;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder()
			.baseUrl("http://localhost:" + port)
			.defaultStatusHandler(status -> true, (request, response) -> {
			})
			.build();
		when(googleTokens.getAccessToken(any())).thenReturn("google-access-token");
	}

	@Test
	void publishesAuthorizationServerAndProtectedResourceMetadata() {
		Map<String, Object> as = http.get().uri("/.well-known/oauth-authorization-server").retrieve().body(JSON_MAP);
		assertThat(as).containsEntry("issuer", "http://localhost:8080")
			.containsKey("registration_endpoint")
			.containsKey("authorization_endpoint")
			.containsKey("token_endpoint");
		assertThat((List<Object>) as.get("code_challenge_methods_supported")).contains("S256");

		Map<String, Object> resource = http.get()
			.uri("/.well-known/oauth-protected-resource")
			.retrieve()
			.body(JSON_MAP);
		assertThat(resource).containsEntry("resource", "http://localhost:8080/mcp");
		assertThat((List<Object>) resource.get("authorization_servers")).containsExactly("http://localhost:8080");
	}

	@Test
	void mcpRequiresBearerTokenAndPointsToResourceMetadata() {
		ResponseEntity<String> response = http.post()
			.uri("/mcp")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{}")
			.retrieve()
			.toEntity(String.class);

		assertThat(response.getStatusCode().value()).isEqualTo(401);
		assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).contains("resource_metadata=");
	}

	@Test
	void unauthenticatedBrowserAuthorizeRequestRedirectsToGoogle() {
		String clientId = registerPublicClient(CLAUDE_CALLBACK);
		ResponseEntity<Void> response = http.get()
			.uri(b -> b.path("/oauth2/authorize")
				.queryParam("response_type", "code")
				.queryParam("client_id", clientId)
				.queryParam("redirect_uri", CLAUDE_CALLBACK)
				.queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
				.queryParam("code_challenge_method", "S256")
				.build())
			.accept(MediaType.TEXT_HTML)
			.retrieve()
			.toBodilessEntity();

		assertThat(response.getStatusCode().is3xxRedirection()).isTrue();
		assertThat(response.getHeaders().getLocation().toString()).endsWith("/oauth2/authorization/google");
	}

	@Test
	void dynamicRegistrationRejectsUnknownRedirectUris() {
		ResponseEntity<Map<String, Object>> response = register(Map.of("redirect_uris",
				List.of("https://evil.example.com/callback"), "token_endpoint_auth_method", "none"));

		assertThat(response.getStatusCode().value()).isEqualTo(400);
		assertThat(response.getBody()).containsEntry("error", "invalid_redirect_uri");
	}

	@Test
	void dynamicRegistrationIssuesSecretForConfidentialClients() {
		ResponseEntity<Map<String, Object>> response = register(Map.of("redirect_uris", List.of(CLAUDE_CALLBACK),
				"token_endpoint_auth_method", "client_secret_post", "client_name", "ChatGPT", "scope", "openid mcp"));

		assertThat(response.getStatusCode().value()).isEqualTo(201);
		assertThat(response.getBody()).containsKeys("client_id", "client_secret");
		RegisteredClient client = clients.findByClientId((String) response.getBody().get("client_id"));
		assertThat(client.getScopes()).containsExactly("mcp");
		assertThat(client.getClientSettings().isRequireProofKey()).isTrue();
		assertThat(client.getAuthorizationGrantTypes()).contains(AuthorizationGrantType.REFRESH_TOKEN);
	}

	@Test
	void endToEndPublicClientRefreshAndMcpTools() {
		User user = users.save(new User("jane@example.com", "google-sub-" + UUID.randomUUID(),
				encryptor.encrypt("google-refresh"), "root-folder", "tracker-sheet"));
		String clientId = registerPublicClient(CLAUDE_CALLBACK);
		String refreshToken = seedAuthorization(clientId, user.getGoogleSub());

		// Public client (no secret) refreshes its token: Spring would normally refuse this.
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "refresh_token");
		form.add("refresh_token", refreshToken);
		form.add("client_id", clientId);
		ResponseEntity<Map<String, Object>> tokenResponse = http.post()
			.uri("/oauth2/token")
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.body(form)
			.retrieve()
			.toEntity(JSON_MAP);
		assertThat(tokenResponse.getStatusCode().value()).as(String.valueOf(tokenResponse.getBody())).isEqualTo(200);
		assertThat(tokenResponse.getBody().get("refresh_token")).isNotNull().isNotEqualTo(refreshToken);
		String accessToken = (String) tokenResponse.getBody().get("access_token");
		Jwt jwt = jwtDecoder.decode(accessToken);
		assertThat(jwt.getClaimAsString("user_id")).isEqualTo(user.getId().toString());
		assertThat(jwt.getAudience()).contains("http://localhost:8080/mcp");

		// MCP session over Streamable HTTP.
		McpSession mcp = new McpSession(accessToken);
		String init = mcp.call("initialize", """
				{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""");
		assertThat(init).contains("applyd");
		mcp.notify("notifications/initialized");

		String tools = mcp.call("tools/list", "{}");
		assertThat(tools).contains("log_application", "search_applications", "get_application_resume",
				"update_application_status");

		// log_application
		when(drive.createFolder(anyString(), anyString(), eq("root-folder")))
			.thenReturn(new DriveFile("folder-1", "Acme", GoogleDriveService.FOLDER_MIME_TYPE, "https://drive/folder-1"));
		when(drive.uploadMarkdownAsGoogleDoc(anyString(), anyString(), anyString(), eq("folder-1")))
			.thenReturn(new DriveFile("doc-1", "Resume_Acme_2026-11-01", GoogleDriveService.DOCUMENT_MIME_TYPE,
					"https://docs/doc-1"));
		String logged = mcp.call("tools/call", """
				{"name":"log_application","arguments":{"company":"Acme","position":"Staff Engineer",
				 "resumeMarkdown":"# Jane Doe","dateApplied":"2026-11-01"}}""");
		assertThat(logged).contains("Logged application").contains("https://drive/folder-1");
		verify(drive).createFolder("google-access-token", "Acme - Staff Engineer (2026-11-01)", "root-folder");
		verify(drive).uploadMarkdownAsGoogleDoc("google-access-token", "Resume_Acme_2026-11-01", "# Jane Doe",
				"folder-1");
		ArgumentCaptor<ApplicationRow> row = ArgumentCaptor.forClass(ApplicationRow.class);
		verify(sheets).appendRow(eq("google-access-token"), eq("tracker-sheet"), row.capture());
		assertThat(row.getValue().company()).isEqualTo("Acme");
		assertThat(row.getValue().status()).isEqualTo("APPLIED");
		assertThat(row.getValue().applicationId()).hasSize(8);

		// search_applications
		when(sheets.readRows("google-access-token", "tracker-sheet")).thenReturn(List.of(
				new ApplicationRow(2, "aaaa1111", "Acme", "Staff Engineer", "2026-11-01", "APPLIED", "folder-1",
						"https://drive/folder-1"),
				new ApplicationRow(3, "bbbb2222", "Globex", "Manager", "2026-11-02", "INTERVIEWING", "folder-2",
						"https://drive/folder-2")));
		String search = mcp.call("tools/call", """
				{"name":"search_applications","arguments":{"status":"interviewing"}}""");
		assertThat(search).contains("bbbb2222").doesNotContain("aaaa1111");

		// get_application_resume
		when(drive.listChildren("google-access-token", "folder-1")).thenReturn(List.of(
				new DriveFile("doc-1", "Resume_Acme_2026-11-01", GoogleDriveService.DOCUMENT_MIME_TYPE, "https://docs/doc-1")));
		when(drive.exportAsPlainText("google-access-token", "doc-1")).thenReturn("Jane Doe - resume text");
		String resume = mcp.call("tools/call", """
				{"name":"get_application_resume","arguments":{"company":"acme"}}""");
		assertThat(resume).contains("Jane Doe - resume text");

		// update_application_status
		String updated = mcp.call("tools/call", """
				{"name":"update_application_status","arguments":{"applicationId":"bbbb2222","newStatus":"offer"}}""");
		assertThat(updated).contains("from INTERVIEWING to OFFER");
		verify(sheets).updateStatus("google-access-token", "tracker-sheet", 3, ApplicationStatus.OFFER);

		// Errors are reported back to the model rather than failing the request.
		String invalid = mcp.call("tools/call", """
				{"name":"update_application_status","arguments":{"company":"Initech","newStatus":"OFFER"}}""");
		assertThat(invalid).contains("isError").contains("No application found");
	}

	private String registerPublicClient(String redirectUri) {
		ResponseEntity<Map<String, Object>> response = register(Map.of("redirect_uris", List.of(redirectUri),
				"token_endpoint_auth_method", "none", "grant_types", List.of("authorization_code", "refresh_token"),
				"response_types", List.of("code"), "client_name", "Claude"));
		assertThat(response.getStatusCode().value()).as(String.valueOf(response.getBody())).isEqualTo(201);
		return (String) response.getBody().get("client_id");
	}

	private ResponseEntity<Map<String, Object>> register(Map<String, Object> metadata) {
		String endpoint = (String) http.get()
			.uri("/.well-known/oauth-authorization-server")
			.retrieve()
			.body(JSON_MAP)
			.get("registration_endpoint");
		return http.post()
			.uri(endpoint.replace("http://localhost:8080", ""))
			.contentType(MediaType.APPLICATION_JSON)
			.body(metadata)
			.retrieve()
			.toEntity(JSON_MAP);
	}

	/** Simulates a completed authorization-code flow by storing an authorization with a refresh token. */
	private String seedAuthorization(String clientId, String googleSub) {
		RegisteredClient client = clients.findByClientId(clientId);
		Instant now = Instant.now();
		OidcIdToken idToken = OidcIdToken.withTokenValue("id-token")
			.subject(googleSub)
			.claim("email", "jane@example.com")
			.issuedAt(now)
			.expiresAt(now.plus(1, ChronoUnit.HOURS))
			.build();
		OAuth2AuthenticationToken principal = new OAuth2AuthenticationToken(new DefaultOidcUser(List.of(), idToken),
				List.of(), "google");
		String refreshValue = "refresh-" + UUID.randomUUID();
		authorizations.save(OAuth2Authorization.withRegisteredClient(client)
			.principalName(googleSub)
			.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
			.authorizedScopes(Set.of("mcp"))
			.refreshToken(new OAuth2RefreshToken(refreshValue, now, now.plus(1, ChronoUnit.DAYS)))
			.attribute(Principal.class.getName(), principal)
			.build());
		return refreshValue;
	}

	/** Minimal Streamable HTTP MCP client. */
	private final class McpSession {

		private final String accessToken;

		private String sessionId;

		private int nextId = 1;

		McpSession(String accessToken) {
			this.accessToken = accessToken;
		}

		String call(String method, String paramsJson) {
			String body = "{\"jsonrpc\":\"2.0\",\"id\":" + nextId++ + ",\"method\":\"" + method + "\",\"params\":"
					+ paramsJson + "}";
			ResponseEntity<String> response = post(body);
			assertThat(response.getStatusCode().is2xxSuccessful()).as(method + ": " + response).isTrue();
			if (sessionId == null) {
				sessionId = response.getHeaders().getFirst("Mcp-Session-Id");
			}
			return response.getBody();
		}

		void notify(String method) {
			ResponseEntity<String> response = post("{\"jsonrpc\":\"2.0\",\"method\":\"" + method + "\"}");
			assertThat(response.getStatusCode().is2xxSuccessful()).as(method + ": " + response).isTrue();
		}

		private ResponseEntity<String> post(String body) {
			return http.post()
				.uri("/mcp")
				.headers(h -> {
					h.setBearerAuth(accessToken);
					h.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
					if (sessionId != null) {
						h.set("Mcp-Session-Id", sessionId);
					}
				})
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.retrieve()
				.toEntity(String.class);
		}

	}

}
