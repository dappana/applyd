package com.example.demo.auth;

import java.util.UUID;
import java.util.function.Function;

import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Runs a single Google API call with the user's access token. If Google rejects the token (401), the cached
 * token is dropped and the call is retried once with a freshly refreshed token. Other failures are translated
 * into {@link GoogleApiException}s with messages suitable for the end user.
 */
@Component
public class GoogleApiExecutor {

	private final GoogleAccessTokenService tokens;

	public GoogleApiExecutor(GoogleAccessTokenService tokens) {
		this.tokens = tokens;
	}

	public <T> T call(UUID userId, Function<String, T> apiCall) {
		try {
			try {
				return apiCall.apply(tokens.getAccessToken(userId));
			}
			catch (HttpClientErrorException.Unauthorized ex) {
				tokens.invalidate(userId);
				return apiCall.apply(tokens.getAccessToken(userId));
			}
		}
		catch (HttpClientErrorException.Unauthorized ex) {
			tokens.invalidate(userId);
			throw new GoogleAuthorizationException(ex);
		}
		catch (RestClientResponseException ex) {
			throw translate(ex);
		}
		catch (RestClientException ex) {
			throw new GoogleApiException("Could not reach Google APIs. Please try again in a moment.", ex);
		}
	}

	public void run(UUID userId, java.util.function.Consumer<String> apiCall) {
		call(userId, token -> {
			apiCall.accept(token);
			return null;
		});
	}

	static GoogleApiException translate(RestClientResponseException ex) {
		int status = ex.getStatusCode().value();
		String message = switch (status) {
			case 403 -> "Google denied access to this file. This app can only use files it created in your "
					+ "\"Job Tracker\" folder (drive.file scope); if you moved or re-created them, reconnect the connector.";
			case 404 -> "The Google Drive file was not found. Your \"Job Tracker\" folder or "
					+ "\"Job Applications Tracker\" sheet may have been deleted or trashed.";
			case 429 -> "Google API rate limit reached. Please wait a minute and try again.";
			default -> "Google API error (HTTP " + status + "): " + abbreviate(ex.getResponseBodyAsString());
		};
		return new GoogleApiException(message, ex);
	}

	private static String abbreviate(String body) {
		if (body == null || body.isBlank()) {
			return "no details";
		}
		String flat = body.replaceAll("\\s+", " ").trim();
		return flat.length() > 300 ? flat.substring(0, 300) + "…" : flat;
	}

}
