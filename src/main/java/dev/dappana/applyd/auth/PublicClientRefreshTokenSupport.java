package dev.dappana.applyd.auth;

import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.crypto.keygen.StringKeyGenerator;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.web.authentication.AuthenticationConverter;

/**
 * Lets public clients (token_endpoint_auth_method = none, e.g. Claude via dynamic client registration) use
 * rotating refresh tokens, as permitted by OAuth 2.1. Spring Authorization Server does not issue refresh tokens
 * to public clients out of the box, which would force users through Google sign-in every time the access token
 * expires.
 */
public final class PublicClientRefreshTokenSupport {

	/** Marker method so this converter's tokens are only handled by {@link Provider}. */
	static final ClientAuthenticationMethod PUBLIC_REFRESH = new ClientAuthenticationMethod("public_refresh_token");

	private PublicClientRefreshTokenSupport() {
	}

	/** Recognises refresh_token grant requests carrying only a client_id (no secret, no Authorization header). */
	public static final class Converter implements AuthenticationConverter {

		@Override
		public Authentication convert(HttpServletRequest request) {
			if (!AuthorizationGrantType.REFRESH_TOKEN.getValue()
				.equals(request.getParameter(OAuth2ParameterNames.GRANT_TYPE))) {
				return null;
			}
			if (request.getHeader(HttpHeaders.AUTHORIZATION) != null
					|| request.getParameter(OAuth2ParameterNames.CLIENT_SECRET) != null
					|| request.getParameter(OAuth2ParameterNames.CLIENT_ASSERTION) != null) {
				return null;
			}
			String[] clientIds = request.getParameterValues(OAuth2ParameterNames.CLIENT_ID);
			if (clientIds == null || clientIds.length != 1 || clientIds[0].isBlank()) {
				return null;
			}
			Map<String, Object> parameters = new HashMap<>();
			request.getParameterMap().forEach((key, values) -> {
				if (!key.equals(OAuth2ParameterNames.CLIENT_ID)) {
					parameters.put(key, values.length == 1 ? values[0] : values);
				}
			});
			return new OAuth2ClientAuthenticationToken(clientIds[0], PUBLIC_REFRESH, null, parameters);
		}

	}

	/** Authenticates the converter's token if the client really is registered as a public client. */
	public static final class Provider implements AuthenticationProvider {

		private final RegisteredClientRepository clients;

		public Provider(RegisteredClientRepository clients) {
			this.clients = clients;
		}

		@Override
		public Authentication authenticate(Authentication authentication) {
			OAuth2ClientAuthenticationToken token = (OAuth2ClientAuthenticationToken) authentication;
			if (!PUBLIC_REFRESH.equals(token.getClientAuthenticationMethod())) {
				return null;
			}
			RegisteredClient client = clients.findByClientId(token.getPrincipal().toString());
			if (client == null
					|| !client.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)
					|| !client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN)) {
				throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
			}
			return new OAuth2ClientAuthenticationToken(client, ClientAuthenticationMethod.NONE, null);
		}

		@Override
		public boolean supports(Class<?> authentication) {
			return OAuth2ClientAuthenticationToken.class.isAssignableFrom(authentication);
		}

	}

	/**
	 * Issues opaque refresh tokens to any client allowed the refresh_token grant, public clients included.
	 * Rotation is enforced through {@code TokenSettings.reuseRefreshTokens(false)}.
	 */
	public static final class TokenGenerator implements OAuth2TokenGenerator<OAuth2RefreshToken> {

		private final StringKeyGenerator keyGenerator = new Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(),
				96);

		@Override
		public OAuth2RefreshToken generate(OAuth2TokenContext context) {
			if (!OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())
					|| !context.getRegisteredClient().getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN)) {
				return null;
			}
			Instant issuedAt = Instant.now();
			Instant expiresAt = issuedAt.plus(context.getRegisteredClient().getTokenSettings().getRefreshTokenTimeToLive());
			return new OAuth2RefreshToken(keyGenerator.generateKey(), issuedAt, expiresAt);
		}

	}

}
