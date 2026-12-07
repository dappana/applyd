package dev.dappana.applyd.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import dev.dappana.applyd.user.User;
import dev.dappana.applyd.user.UserRepository;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Resolves a short-lived Google access token for a user by exchanging their stored (encrypted) refresh token.
 * Tokens are cached in memory for at most ~50 minutes.
 */
@Service
public class GoogleAccessTokenService {

	static final String GOOGLE_REGISTRATION_ID = "google";

	private static final String TOKEN_URI = "https://oauth2.googleapis.com/token";

	private static final Duration MAX_CACHE_TTL = Duration.ofMinutes(50);

	private static final Duration EXPIRY_SAFETY_MARGIN = Duration.ofMinutes(1);

	private static final ParameterizedTypeReference<Map<String, Object>> JSON_MAP = new ParameterizedTypeReference<>() {
	};

	private final Map<UUID, CachedToken> cache = new ConcurrentHashMap<>();

	private final UserRepository userRepository;

	private final AesTokenEncryptor encryptor;

	private final ClientRegistrationRepository clientRegistrations;

	private final RestClient restClient = RestClient.create();

	public GoogleAccessTokenService(UserRepository userRepository, AesTokenEncryptor encryptor,
			ClientRegistrationRepository clientRegistrations) {
		this.userRepository = userRepository;
		this.encryptor = encryptor;
		this.clientRegistrations = clientRegistrations;
	}

	public String getAccessToken(UUID userId) {
		CachedToken cached = cache.get(userId);
		if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
			return cached.token();
		}
		User user = userRepository.findById(userId)
			.orElseThrow(() -> new GoogleAuthorizationException(
					"No Applyd account was found for this connection. Please reconnect the connector."));
		CachedToken fresh = refresh(encryptor.decrypt(user.getEncryptedRefreshToken()));
		cache.put(userId, fresh);
		return fresh.token();
	}

	/** Seeds the cache with the access token obtained during Google sign-in. */
	public void cache(UUID userId, String accessToken, Instant expiresAt) {
		Instant cap = Instant.now().plus(MAX_CACHE_TTL);
		Instant effective = expiresAt == null ? cap : min(expiresAt.minus(EXPIRY_SAFETY_MARGIN), cap);
		cache.put(userId, new CachedToken(accessToken, effective));
	}

	public void invalidate(UUID userId) {
		cache.remove(userId);
	}

	private CachedToken refresh(String refreshToken) {
		ClientRegistration google = clientRegistrations.findByRegistrationId(GOOGLE_REGISTRATION_ID);
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "refresh_token");
		form.add("refresh_token", refreshToken);
		form.add("client_id", google.getClientId());
		form.add("client_secret", google.getClientSecret());

		Map<String, Object> response;
		try {
			response = restClient.post()
				.uri(TOKEN_URI)
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form)
				.retrieve()
				.body(JSON_MAP);
		}
		catch (HttpClientErrorException ex) {
			// 400 invalid_grant => refresh token revoked/expired; 401 => client credentials rejected.
			throw new GoogleAuthorizationException(ex);
		}
		catch (RestClientException ex) {
			throw new GoogleApiException("Could not reach Google to refresh your access token. Please try again.", ex);
		}

		Object token = response == null ? null : response.get("access_token");
		if (!(token instanceof String accessToken)) {
			throw new GoogleApiException("Google returned no access token. Please try again.");
		}
		long expiresIn = response.get("expires_in") instanceof Number n ? n.longValue() : 3600;
		Instant expiresAt = min(Instant.now().plusSeconds(expiresIn).minus(EXPIRY_SAFETY_MARGIN),
				Instant.now().plus(MAX_CACHE_TTL));
		return new CachedToken(accessToken, expiresAt);
	}

	private static Instant min(Instant a, Instant b) {
		return a.isBefore(b) ? a : b;
	}

	private record CachedToken(String token, Instant expiresAt) {
	}

}
