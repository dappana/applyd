package dev.dappana.applyd.config;

import java.util.List;
import java.util.UUID;

import dev.dappana.applyd.auth.CurrentUser;
import dev.dappana.applyd.auth.PublicClientRefreshTokenSupport;
import dev.dappana.applyd.auth.SigningKeys;
import dev.dappana.applyd.user.UserRepository;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.JwtGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2AccessTokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;

/**
 * Beans for the OAuth 2.1 authorization server that ChatGPT and Claude authenticate against.
 */
@Configuration(proxyBeanMethods = false)
public class AuthorizationServerConfig {

	/** The single scope this server grants; it covers all MCP tools. */
	public static final String MCP_SCOPE = "mcp";

	private final AppProperties properties;

	private final RSAKey signingKey;

	public AuthorizationServerConfig(AppProperties properties) {
		this.properties = properties;
		this.signingKey = SigningKeys.load(properties.jwtSigningKey());
	}

	@Bean
	AuthorizationServerSettings authorizationServerSettings() {
		return AuthorizationServerSettings.builder().issuer(properties.baseUrl()).build();
	}

	@Bean
	RegisteredClientRepository registeredClientRepository(JdbcOperations jdbc) {
		JdbcRegisteredClientRepository repository = new JdbcRegisteredClientRepository(jdbc);
		PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
		for (AppProperties.StaticClient client : properties.oauth().clients()) {
			// Keep the same row (and id) across restarts so existing authorizations stay valid.
			RegisteredClient existing = repository.findByClientId(client.clientId());
			RegisteredClient.Builder builder = RegisteredClient
				.withId(existing != null ? existing.getId() : UUID.randomUUID().toString())
				.clientId(client.clientId())
				.clientName(client.clientId())
				.redirectUris(uris -> uris.addAll(client.redirectUris()));
			if (client.clientSecret() != null && !client.clientSecret().isBlank()) {
				builder.clientSecret(encoder.encode(client.clientSecret()))
					.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
					.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST);
			}
			else {
				builder.clientAuthenticationMethod(ClientAuthenticationMethod.NONE);
			}
			repository.save(applyPolicy(builder).build());
		}
		return repository;
	}

	/**
	 * Applies this server's grant types, scope, PKCE and token lifetimes to a client, whether pre-registered or
	 * dynamically registered.
	 */
	public RegisteredClient.Builder applyPolicy(RegisteredClient.Builder builder) {
		return builder
			.authorizationGrantTypes(grants -> {
				grants.clear();
				grants.add(AuthorizationGrantType.AUTHORIZATION_CODE);
				grants.add(AuthorizationGrantType.REFRESH_TOKEN);
			})
			.scopes(scopes -> {
				scopes.clear();
				scopes.add(MCP_SCOPE);
			})
			.clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(false).build())
			.tokenSettings(TokenSettings.builder()
				.accessTokenTimeToLive(properties.oauth().accessTokenTtl())
				.refreshTokenTimeToLive(properties.oauth().refreshTokenTtl())
				.reuseRefreshTokens(false)
				.build());
	}

	@Bean
	OAuth2AuthorizationService authorizationService(JdbcOperations jdbc, RegisteredClientRepository clients) {
		return new JdbcOAuth2AuthorizationService(jdbc, clients);
	}

	@Bean
	JWKSource<SecurityContext> jwkSource() {
		return new ImmutableJWKSet<>(new JWKSet(signingKey));
	}

	@Bean
	JwtDecoder jwtDecoder() throws JOSEException {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build();
		decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.baseUrl()));
		return decoder;
	}

	/** Adds the internal {@code user_id} claim (and the MCP resource as audience) to issued access tokens. */
	@Bean
	OAuth2TokenCustomizer<JwtEncodingContext> accessTokenCustomizer(UserRepository users) {
		return context -> {
			if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
				return;
			}
			if (context.getPrincipal() instanceof OAuth2AuthenticationToken login
					&& login.getPrincipal() instanceof OidcUser oidcUser) {
				users.findByGoogleSub(oidcUser.getSubject())
					.ifPresent(user -> context.getClaims().claim(CurrentUser.USER_ID_CLAIM, user.getId().toString()));
			}
			context.getClaims().audience(List.of(properties.mcpResourceUrl()));
		};
	}

	@Bean
	OAuth2TokenGenerator<?> tokenGenerator(JWKSource<SecurityContext> jwkSource,
			OAuth2TokenCustomizer<JwtEncodingContext> accessTokenCustomizer) {
		JwtGenerator jwtGenerator = new JwtGenerator(new NimbusJwtEncoder(jwkSource));
		jwtGenerator.setJwtCustomizer(accessTokenCustomizer);
		return new DelegatingOAuth2TokenGenerator(jwtGenerator, new OAuth2AccessTokenGenerator(),
				new PublicClientRefreshTokenSupport.TokenGenerator());
	}

}
