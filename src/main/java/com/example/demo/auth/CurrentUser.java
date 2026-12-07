package com.example.demo.auth;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Resolves the internal user id from the validated access token on the current /mcp request.
 */
@Component
public class CurrentUser {

	public static final String USER_ID_CLAIM = "user_id";

	public UUID id() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication instanceof JwtAuthenticationToken jwt) {
			String userId = jwt.getToken().getClaimAsString(USER_ID_CLAIM);
			if (userId != null) {
				return UUID.fromString(userId);
			}
		}
		throw new GoogleAuthorizationException(
				"This request is not linked to a Job Tracker account. Please reconnect the connector.");
	}

}
