package dev.dappana.applyd.auth;

import java.io.IOException;

import dev.dappana.applyd.user.UserProvisioningService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;

/**
 * After Google sign-in: encrypt and store the refresh token, provision Drive/Sheet on first login, then resume
 * the original request (normally the pending {@code /oauth2/authorize} call from ChatGPT or Claude).
 */
public class GoogleLoginSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

	private final OAuth2AuthorizedClientService authorizedClients;

	private final UserProvisioningService provisioning;

	public GoogleLoginSuccessHandler(OAuth2AuthorizedClientService authorizedClients,
			UserProvisioningService provisioning) {
		this.authorizedClients = authorizedClients;
		this.provisioning = provisioning;
		setDefaultTargetUrl("/");
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
			Authentication authentication) throws ServletException, IOException {
		OAuth2AuthenticationToken token = (OAuth2AuthenticationToken) authentication;
		OidcUser oidcUser = (OidcUser) token.getPrincipal();
		String registrationId = token.getAuthorizedClientRegistrationId();
		OAuth2AuthorizedClient client = authorizedClients.loadAuthorizedClient(registrationId, token.getName());
		if (client == null) {
			throw new IllegalStateException("Google authorized client not found after login");
		}
		try {
			provisioning.provision(oidcUser.getSubject(), oidcUser.getEmail(), client.getAccessToken().getTokenValue(),
					client.getAccessToken().getExpiresAt(),
					client.getRefreshToken() != null ? client.getRefreshToken().getTokenValue() : null);
		}
		finally {
			// The refresh token is now stored encrypted in PostgreSQL; don't keep plaintext tokens in memory.
			authorizedClients.removeAuthorizedClient(registrationId, token.getName());
		}
		super.onAuthenticationSuccess(request, response, authentication);
	}

}
