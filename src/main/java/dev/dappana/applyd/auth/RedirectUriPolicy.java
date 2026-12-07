package dev.dappana.applyd.auth;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

import dev.dappana.applyd.config.AppProperties;

/**
 * Decides which redirect URIs dynamically registered clients may use, so open registration cannot be abused
 * to send authorization codes to arbitrary sites.
 */
public class RedirectUriPolicy {

	private final Set<String> allowed;

	private final boolean allowLoopback;

	public RedirectUriPolicy(AppProperties.OAuth settings) {
		this.allowed = Set.copyOf(settings.allowedRedirectUris());
		this.allowLoopback = settings.allowLoopbackRedirectUris();
	}

	public boolean isAllowed(String redirectUri) {
		if (redirectUri == null) {
			return false;
		}
		if (allowed.contains(redirectUri)) {
			return true;
		}
		if (!allowLoopback) {
			return false;
		}
		try {
			URI uri = URI.create(redirectUri);
			String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
			return "http".equalsIgnoreCase(uri.getScheme())
					&& (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]"));
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
	}

}
